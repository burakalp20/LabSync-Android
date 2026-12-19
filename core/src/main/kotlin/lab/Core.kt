package lab

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser

val json = GsonBuilder().serializeNulls().disableHtmlEscaping().create()!!
fun parse(text: String): JsonObject = JsonParser.parseString(text).asJsonObject
fun JsonObject.str(key: String): String = get(key).asString

// Kural ihlali aynı hata koduyla hem Android ekranına hem komut satırına iletilir.
class Rule(val code: String) : RuntimeException(code)
fun reject(code: String): Nothing = throw Rule(code)

// Pil eşiğini, rol sınırlarını ve stokları başlangıç dosyasından okur.
class Config(val raw: JsonObject) {
    val settings = raw.getAsJsonObject("ayarlar")
    fun setting(key: String) = settings.get(key).asInt
    fun rows(key: String) = raw.getAsJsonArray(key).map { it.asJsonObject }
    val devices = rows("cihazlar").associate { it.str("id") to it.get("no").asInt }
    val limits = rows("kullanicilar").associate {
        it.str("id") to raw.getAsJsonObject("roller").getAsJsonObject(it.str("rol")).get("en_fazla_ekipman").asInt
    }
    val equipment = rows("ekipmanlar").map { it.str("id") }
    val stocks = rows("malzemeler").associate { it.str("id") to it.get("stok").asLong }
    // Önce mantıksal saate bakılır. Saatler eşitse cihaz numarası küçük olan önce işlem görür.
    fun order() = compareBy<Op> { it.saat }.thenBy { devices.getValue(it.cihaz) }
}

data class Op(val islem_id: String, val cihaz: String, val saat: Long, val tur: String,
              val ekipman: String?, val kullanici: String?, val malzeme: String?, val adet: Long)
data class Result(val islem_id: String, val durum: String, val kod: String?) {
    fun fields(): Map<String,String> = buildMap {
        put("islem_id", islem_id)
        put("durum", durum)
        kod?.let { put("kod", it) }
    }
}
// Her ekipmanın kimde olduğunu ve her malzemeden kaç adet kaldığını tutar.
class View(private val config: Config) {
    val owners = config.equipment.associateWith<String,String?> { null }.toMutableMap()
    val stock = config.stocks.toMutableMap()
    // İşlem geçerliyse sahipliği veya stoğu günceller. İlk ihlalde veriyi değiştirmeden ret kodu döndürür.
    fun apply(op: Op): Result {
        val item = op.ekipman.orEmpty()
        val material = op.malzeme.orEmpty()
        val user = op.kullanici.orEmpty()
        val error = when (op.tur) {
            "ODUNC" -> when {
                item !in owners || user !in config.limits -> "BULUNAMADI"
                owners[item] != null -> "ZATEN_ODUNCTE"
                owners.values.count { it == user } >= config.limits.getValue(user) -> "LIMIT_ASIMI"
                else -> { owners[item] = user; null }
            }
            "IADE" -> when {
                item !in owners -> "BULUNAMADI"
                owners[item] == null -> "ODUNCTE_DEGIL"
                else -> { owners[item] = null; null }
            }
            "TUKET", "STOK_EKLE" -> when {
                material !in stock -> "BULUNAMADI"
                op.tur == "TUKET" && stock.getValue(material) < op.adet -> "STOK_YETERSIZ"
                else -> {
                    val change = if (op.tur == "TUKET") -op.adet else op.adet
                    stock[material] = stock.getValue(material) + change
                    null
                }
            }
            else -> error("Bilinmeyen işlem")
        }
        return Result(op.islem_id, if (error == null) "KABUL" else "RED", error)
    }
}

// Geç gelen bir kayıt sıralamayı değiştirebilir. Bu yüzden işlemler başlangıçtan itibaren tekrar uygulanır.
class Replay(config: Config, ops: List<Op>) {
    val view = View(config)
    val sorted = ops.sortedWith(config.order())
    val results = sorted.associate { it.islem_id to view.apply(it) }
}

data class Reply(val log: List<Op>, val added: Int, val duplicates: Int,
                 val results: List<Result>, val changed: List<Result>, val reverted: List<Result>)
class Server(private val config: Config) {
    private val entries = linkedMapOf<String, Op>()
    // Sunucunun o andaki stoklarını, ekipman sahiplerini ve sıralı işlem sonuçlarını döndürür.
    @Synchronized fun query(): Map<String,Any> {
        val r = Replay(config, entries.values.toList())
        return mapOf("ekipmanlar" to r.view.owners, "stok" to r.view.stock, "islemler" to
            r.sorted.map { r.results.getValue(it.islem_id).fields() + ("saat" to it.saat) })
    }
    // Paketleri tek tek işler. Aynı işlem kimliği tekrar gelirse stok ikinci kez değişmez.
    @Synchronized fun sync(batch: List<Op>): Reply {
        val additions = linkedMapOf<String, Op>()
        for (op in batch) {
            require(op.cihaz in config.devices && op.saat > 0 && op.islem_id.isNotBlank())
            require(op.tur in setOf("ODUNC", "IADE", "TUKET", "STOK_EKLE"))
            if (op.tur == "TUKET" || op.tur == "STOK_EKLE") require(op.adet > 0)
            if (op.islem_id !in entries && op.islem_id !in additions) additions[op.islem_id] = op
        }
        val old = Replay(config, entries.values.toList()).results
        // Yeni kayıtlar eklendikten sonra hangi eski kararların değiştiğini bulmak için iki sonucu karşılaştırır.
        val replay = Replay(config, entries.values + additions.values)
        val changed = replay.results.values.filter { it.islem_id in old && it != old[it.islem_id] }
        val reverted = changed.filter { old[it.islem_id]?.durum == "KABUL" && it.durum == "RED" }
        entries.putAll(additions)
        return Reply(replay.sorted, additions.size, batch.size - additions.size,
            batch.map { replay.results.getValue(it.islem_id) }, changed, reverted)
    }
}

// Saat işlemlerin sırasını, sayaç bu cihazın ürettiği işlem kimliğini belirler.
data class Saved(val clock: Long = 0, val counter: Long = 0, val known: List<Op> = emptyList(),
                 val pending: List<Op> = emptyList())

private val qrFormat = Regex("EKP-([A-Za-z0-9]+)-([0-9]{2})")
// Örneğin E1 için karakter kodları toplamı 69 + 49 = 118 olur. Son iki hane 18 olmalıdır.
fun equipmentFromQr(qr: String): String {
    val match = qrFormat.matchEntire(qr) ?: reject("QR_GECERSIZ")
    val item = match.groupValues[1]
    if (item.sumOf { it.code } % 100 != match.groupValues[2].toInt()) reject("QR_GECERSIZ")
    return item
}

class Device(val id: String, private var config: Config, initial: Saved = Saved(),
             private val persist: (Saved, Boolean) -> Unit = { _, _ -> }) {
    var saved = initial
        private set
    var open = true
        private set
    var network = "WIFI"
    var battery = 100
    private var failures = 0
    var next = 0L
        private set
    // Kapanışta bekleme süresi sıfırlanır. Gönderilmeyi bekleyen işlemler korunur.
    fun close() { open = false; resetRetry() }
    fun start() { open = true }
    private fun resetRetry() { failures = 0; next = 0 }
    // Bağlantı veya yanıt kaybında bekleme süresini üst sınıra kadar ikiye katlar.
    fun networkError(now: Long, code: String): Nothing {
        var delay = config.setting("ilk_bekleme_sn").toLong()
        val cap = config.setting("en_fazla_bekleme_sn").toLong()
        repeat(failures.coerceAtMost(31)) { delay = minOf(delay * 2, cap) }
        failures++
        next = now + minOf(delay, cap)
        reject(code)
    }
    // Cihaz sorgusunda sunucunun henüz görmediği yerel işlemler de hesaba katılır.
    fun query(): Map<String, Any> {
        val view = localView()
        return mapOf("acik" to open, "saat" to saved.clock, "ekipmanlar" to view.owners,
            "stok" to view.stock, "bekleyen" to saved.pending.map { it.islem_id }, "sonraki_deneme" to next)
    }
    // Bilinen kayıtları bekleyenlerle birleştirerek çevrimdışı ekranda gösterilecek durumu hesaplar.
    // Wi-Fi yanıtı kaybolup mobil paket küçülürse aynı kimlik iki listede de bulunabilir.
    // Onay bekleyen kaydı kuyrukta tutar, stok ve sahiplik hesabında yalnızca bir kez uygularız.
    fun localView() = Replay(config, (saved.known + saved.pending).distinctBy { it.islem_id }).view

    // Ayarlar yenilenirken saat, kuyruk ve devam eden bekleme süresi aynı cihazda kalır.
    fun refreshConfig(nextConfig: Config, store: () -> Boolean) {
        val records = saved.known + saved.pending
        require(id in nextConfig.devices && records.all {
            it.cihaz in nextConfig.devices &&
                (it.ekipman == null || it.ekipman in nextConfig.equipment) &&
                (it.malzeme == null || it.malzeme in nextConfig.stocks) &&
                (it.kullanici == null || it.kullanici in nextConfig.limits)
        })
        require(nextConfig.setting("pil_esigi") in 0..100 && nextConfig.setting("mobil_paket") > 0)
        require(nextConfig.setting("ilk_bekleme_sn") > 0 && nextConfig.setting("en_fazla_bekleme_sn") > 0)
        check(store())
        config = nextConfig
    }

    // Cihaz çevrimdışıyken kabulden redde dönen işlemleri de bulur. Aynı uyarıyı iki kez göstermez.
    fun reversals(reply: Reply): List<Result> {
        val known = Replay(config, saved.known).results
        val newlyRejected = Replay(config, reply.log).results.values.filter {
            known[it.islem_id]?.durum == "KABUL" && it.durum == "RED"
        }
        return (reply.reverted + newlyRejected).distinctBy { it.islem_id }
    }
    // Yeni işlemi önce yerel kurallara göre sınar. Reddedilen işlem sayaçtan numara tüketmez.
    fun record(c: JsonObject): Op {
        if (!open) reject("CIHAZ_KAPALI")
        val type = c.str("tur")
        val usesStock = type in setOf("TUKET", "STOK_EKLE")
        val amount = if (usesStock) {
            val value = c.get("adet")
            if (value == null || !value.isJsonPrimitive || !value.asJsonPrimitive.isNumber) reject("GECERSIZ_DEGER")
            val n = value.asString.toLongOrNull() ?: reject("GECERSIZ_DEGER")
            if (n < 1) reject("GECERSIZ_DEGER")
            n
        } else 0L
        val op = Op(id + "-" + (saved.counter + 1), id, saved.clock + 1, type,
            if (usesStock) null else equipmentFromQr(c.str("qr")), c.get("kullanici")?.asString,
            c.get("malzeme")?.asString, amount)
        localView().apply(op).kod?.let { reject(it) }
        val updated = saved.copy(clock = op.saat, counter = saved.counter + 1, pending = saved.pending + op)
        val crash = c.get("kapanma")?.asBoolean == true
        persist(updated, crash)
        if (crash) { close(); reject("UYGULAMA_KAPANDI") }
        saved = updated
        return op
    }
    // Önce cihazı, süreyi, ağı ve pili kontrol eder. Mobil ağda paketi sınırlar, Wi-Fi ağında tüm kuyruğu alır.
    fun batch(now: Long): List<Op> {
        if (!open) reject("CIHAZ_KAPALI")
        if (now < next) reject("ERKEN_DENEME")
        if (network == "YOK") networkError(now, "BAGLANTI_YOK")
        if (battery < config.setting("pil_esigi")) reject("PIL_DUSUK")
        return if (network == "MOBIL") saved.pending.take(config.setting("mobil_paket")) else saved.pending
    }
    // Yanıt gelince yalnızca bu paketteki kayıtları kuyruktan çıkarır ve saati gördüğü en büyük değere taşır.
    fun accept(batch: List<Op>, reply: Reply): Map<String,Any> {
        val previous = saved.known.map { it.islem_id }.toHashSet()
        val received = reply.log.count { it.cihaz != id && it.islem_id !in previous }
        val sent = batch.map { it.islem_id }.toHashSet()
        val updated = saved.copy(clock = maxOf(saved.clock, reply.log.maxOfOrNull { it.saat } ?: 0L),
            known = reply.log, pending = saved.pending.filter { it.islem_id !in sent })
        persist(updated, false)
        saved = updated
        resetRetry()
        return mapOf("gonderilen" to reply.added, "tekrar" to reply.duplicates, "alinan" to received,
            "saat" to saved.clock, "kalan" to saved.pending.size, "sonuclar" to reply.results.map { it.fields() },
            "degisenler" to reply.changed.map { it.fields() })
    }
}
