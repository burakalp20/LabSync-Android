package lab.mobile

import android.app.Activity
import android.os.Bundle
import android.os.BatteryManager
import android.os.SystemClock
import android.content.*
import android.net.*
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.text.Editable
import android.text.TextWatcher
import android.widget.*
import com.google.gson.JsonObject
import lab.*
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("kurulum", MODE_PRIVATE) }
    private val db by lazy { Store(this) }
    private val cm by lazy { getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager }
    private val io = Executors.newSingleThreadExecutor()
    private lateinit var root: LinearLayout
    private lateinit var body: LinearLayout
    private lateinit var status: TextView
    private lateinit var notice: TextView
    private var config: Config? = null
    private var tablet: Device? = null
    private var base = ""
    private var busy = false
    private var ready = false
    private var lastNet: String? = null
    private var reconnectPending = false
    private val reconnect = Runnable { attemptReconnect() }
    private var overrideNet: String? = null
    private var overrideBattery: Int? = null
    private var lose = false
    private var crash = false
    private var panel = false
    private var selectedType = 0
    private val ink = Color.rgb(21, 44, 60)
    private val teal = Color.rgb(0, 104, 96)
    private val mint = Color.rgb(222, 244, 239)
    private val border = Color.rgb(204, 218, 221)
    private var qrField: EditText? = null
    private var updateItem: (() -> Unit)? = null
    private var feedback = ""
    private var feedbackError = false
    private val types = listOf("ODUNC", "IADE", "TUKET", "STOK_EKLE")
    private val names = listOf("Ödünç ver", "İade al", "Malzeme tüket", "Stok ekle")
    private val messages = mapOf("BULUNAMADI" to "Kayıt bulunamadı.", "CIHAZ_KAPALI" to "Cihaz kapalı.",
        "GECERSIZ_DEGER" to "Adet pozitif bir tam sayı olmalı.", "QR_GECERSIZ" to "QR biçimi veya kontrol hanesi geçersiz.",
        "ZATEN_ODUNCTE" to "Ekipman zaten ödünçte.", "LIMIT_ASIMI" to "Kullanıcının ödünç sınırı dolu.",
        "ODUNCTE_DEGIL" to "Bu ekipman zaten boşta.", "STOK_YETERSIZ" to "Yeterli stok yok.",
        "BAGLANTI_YOK" to "Sunucuya bağlanılamadı.", "PIL_DUSUK" to "Pil düzeyi eşikten düşük.",
        "ERKEN_DENEME" to "Yeniden deneme süresi henüz dolmadı.", "YANIT_KAYBI" to "Yanıt alınamadı, işlemler cihazda bekliyor.")
    private val netListener = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(n: Network, caps: NetworkCapabilities) = updateLater()
        override fun onLost(n: Network) = updateLater()
    }
    private val power = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = refresh()
    }

    // Kayıtlı cihaz varsa SQLite verisini yükler. İlk açılışta cihaz seçim ekranını gösterir.
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.statusBarColor = ink
        window.navigationBarColor = ink
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(243, 247, 248))
        }
        setContentView(root)
        status = label(root, "", 14).apply {
            gravity = Gravity.CENTER
            setPadding(dp(8),dp(12),dp(8),dp(12))
            setTextColor(Color.WHITE)
            setBackgroundColor(ink)
        }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isFocusableInTouchMode = true
            addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
                if (right - left != oldRight - oldLeft) {
                    val side = maxOf(dp(16), (right - left - dp(580)) / 2)
                    setPadding(side, dp(12), side, dp(20))
                }
            }
        }
        scroll.addView(body, FrameLayout.LayoutParams(-1, -2))
        base = prefs.getString("url", "http://10.0.2.2:8080")!!
        val initial = prefs.getString("config", null)
        if (initial != null) {
            config = Config(parse(initial))
            tablet = Device(prefs.getString("id", "")!!, config!!, db.load(), db::write)
        }
        if (tablet == null) setup() else screen()
        ready = true
        refresh()
        cm.registerDefaultNetworkCallback(netListener)
        registerReceiver(power, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    }
    // Ekran kapatılırken bekleyen ağ denemesini iptal eder, dinleyicileri ve veritabanını kapatır.
    override fun onDestroy() {
        ready = false
        root.removeCallbacks(reconnect)
        cm.unregisterNetworkCallback(netListener)
        unregisterReceiver(power)
        io.shutdown()
        db.close()
        super.onDestroy()
    }
    private fun dp(n: Int) = (resources.displayMetrics.density * n + .5).toInt()
    private fun surface(fill: Int, stroke: Int = fill) = GradientDrawable().apply {
        cornerRadius = dp(12).toFloat()
        setColor(fill)
        setStroke(dp(1), stroke)
    }
    private fun Button.paintAction(fill: Int, foreground: Int, outline: Int = fill) {
        setTextColor(foreground)
        background = RippleDrawable(ColorStateList.valueOf(0x22000000), surface(fill, outline), null)
        stateListAnimator = null
    }
    private fun label(parent: LinearLayout, value: String, size: Int = 16) = TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(ink)
        if (size >= 20) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        setPadding(0,dp(8),0,dp(6))
        parent.addView(this)
    }
    private fun action(parent: LinearLayout, value: String, secondary: Boolean = false, run: () -> Unit) = Button(this).apply {
        text = value
        isAllCaps = false
        textSize = 15f
        minimumHeight = dp(48)
        setPadding(dp(12),dp(9),dp(12),dp(9))
        if (secondary) paintAction(Color.WHITE, teal, border) else paintAction(teal, Color.WHITE)
        setOnClickListener { run() }
        val width = if (parent.orientation == LinearLayout.HORIZONTAL) -2 else -1
        parent.addView(this, LinearLayout.LayoutParams(width, -2).apply { topMargin = dp(8) })
    }
    private fun EditText.styleField() {
        background = surface(Color.WHITE, border)
        minimumHeight = dp(48)
        setTextColor(ink)
        setHintTextColor(Color.rgb(85, 105, 118))
        textSize = 16f
        setPadding(dp(12),dp(8),dp(12),dp(8))
    }
    private fun input(value: String, hintText: String) = EditText(this).apply {
        setSingleLine()
        styleField()
        setText(value)
        hint = hintText
        body.addView(this)
    }
    private fun choices(parent: LinearLayout, options: List<String>) = Spinner(this).apply {
        adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, options)
        minimumHeight = dp(48)
        backgroundTintList = ColorStateList.valueOf(teal)
        parent.addView(this)
    }
    private fun select(spinner: Spinner, run: (Int) -> Unit) {
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>, v: View?, i: Int, id: Long) = run(i)
            override fun onNothingSelected(p: AdapterView<*>) = Unit
        }
    }
    // İşlemin sonucunu formdan ayrılmadan görebilmek için mesajı ekranda gösterir.
    private fun say(text: String, error: Boolean = false) {
        feedback = text
        feedbackError = error
        notice.text = text
        notice.visibility = if (text.isBlank()) View.GONE else View.VISIBLE
        val local = text.contains("· YEREL ·")
        notice.background = surface(when {
            error -> Color.rgb(255, 232, 228)
            local -> Color.rgb(255, 242, 210)
            else -> mint
        })
        notice.setPadding(dp(12),dp(10),dp(12),dp(10))
        notice.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        notice.setTextColor(when {
            error -> Color.rgb(150,46,30)
            local -> Color.rgb(123,75,0)
            else -> teal
        })
        if (text.isNotBlank()) notice.post { (body.parent as ScrollView).scrollTo(0, 0) }
    }
    private fun failure(e: Rule) = say(e.code + " · " + messages[e.code].orEmpty(), true)
    // Tekrar deneme süresini telefonun tarih ve saat ayarından bağımsız ölçer.
    private fun now() = SystemClock.elapsedRealtime() / 1000
    private fun updateLater() { runOnUiThread { refresh() } }
    // Ağ ve pil durumunu günceller. Çevrimdışından bağlantıya geçilince eşitlemeyi planlar.
    private fun refresh() {
        if (!ready) return
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        val network = overrideNet ?: when {
            caps == null -> "YOK"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "MOBIL"
            else -> "WIFI"
        }
        val battery = overrideBattery ?: (getSystemService(BATTERY_SERVICE) as BatteryManager)
            .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val previous = lastNet
        lastNet = network
        tablet?.let { it.network = network; it.battery = battery }
        val connection = when (network) {
            "YOK" -> "Çevrimdışı"
            "MOBIL" -> "Mobil veri"
            else -> "Wi-Fi"
        }
        status.text = "$connection   •   Pil %$battery   •   Bekleyen ${tablet?.saved?.pending?.size ?: 0}"
        updateItem?.invoke()
        if (network == "YOK") {
            root.removeCallbacks(reconnect)
            reconnectPending = false
        } else if (previous == "YOK" && tablet != null) {
            reconnectPending = true
            attemptReconnect()
        }
    }
    // Bağlantı erken dönerse kalan süreyi bekler. Süre dolduğunda eşitlemeyi başlatır.
    private fun attemptReconnect() {
        val device = tablet ?: return
        if (!ready || !reconnectPending || busy || device.network == "YOK") return
        root.removeCallbacks(reconnect)
        val wait = device.next - now()
        if (wait > 0) {
            root.postDelayed(reconnect, wait * 1000)
        } else {
            sync()
        }
    }

    // Sunucudan cihazları getirir ve seçilen tabletin kimliğini sonraki açılış için saklar.
    private fun setup() {
        body.removeAllViews()
        label(body, "Laboratuvar bağlantısı", 25)
        label(body, "Sunucu adresi")
        val address = input(base, "http://10.0.2.2:8080")
        notice = label(body, "")
        action(body, "Cihazları getir") {
            if (busy) return@action
            val url = address.text.toString().trim()
            busy = true
            say("Başlangıç verisi alınıyor…")
            io.execute {
                val result = runCatching { Api(url).initial() }
                runOnUiThread {
                    if (!ready) return@runOnUiThread
                    busy = false
                    result.onFailure { say("Sunucuya ulaşılamadı. Adresi ve bağlantıyı kontrol et.", true) }
                    result.onSuccess { cfg ->
                        base = url
                        body.removeAllViews()
                        label(body, "Laboratuvar cihazını seç", 24)
                        val rows = cfg.rows("cihazlar")
                        val pick = choices(body, rows.map { it.str("id") + " · " + it.str("ad") })
                        notice = label(body, "")
                        action(body, "Cihazı aç") {
                            val id = rows.getOrNull(pick.selectedItemPosition)?.str("id") ?: return@action
                            prefs.edit().putString("url",base).putString("id",id)
                                .putString("config",json.toJson(cfg.raw)).commit()
                            config = cfg
                            tablet = Device(id,cfg,db.load(),db::write)
                            feedback = ""
                            screen()
                        }
                    }
                }
            }
        }
    }
    // Seçime göre işlem formunu veya deneme panelini gösterir.
    private fun screen() {
        body.removeAllViews()
        qrField = null
        updateItem = null
        label(body, if (panel) "Deneme paneli" else "Laboratuvar · " + tablet!!.id, 25)
        notice = label(body, "")
        say(feedback, feedbackError)
        if (panel) drawPanel() else drawForm()
        refresh()
    }
    // İşlem türünü, kullanıcıyı ve ekipman ya da malzeme bilgilerini tek formda toplar.
    private fun drawForm() {
        val cfg = config!!
        val buttons = mutableListOf<Button>()
        val modes = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            body.addView(this)
        }
        val qrRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; body.addView(this) }
        val qr = EditText(this).apply {
            setSingleLine()
            styleField()
            hint = "QR metni"
            qrRow.addView(this, LinearLayout.LayoutParams(0,-2,1f).apply {
                topMargin = dp(8)
                marginEnd = dp(8)
            })
        }
        qrField = qr
        action(qrRow, "QR tara") {
            startActivityForResult(Intent(this, ScannerActivity::class.java)
                .putExtra("durum", status.text.toString()), 700)
        }
        val users = cfg.rows("kullanicilar")
        val materials = cfg.rows("malzemeler")
        val userLabel = label(body, "Kullanıcı")
        val user = choices(body, users.map { it.str("ad") + " · " + it.str("id") })
        val matLabel = label(body, "Malzeme")
        val material = choices(body, materials.map { it.str("ad") })
        val amountLabel = label(body, "Adet")
        val amount = input("1","Adet").apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER }
        val availability = label(body, "", 15).apply { setTextColor(teal) }
        updateItem = {
            val view = tablet!!.localView()
            availability.text = if (selectedType >= 2) {
                val id = materials.getOrNull(material.selectedItemPosition)?.str("id")
                "Yerel stok: " + (view.stock[id]?.toString() ?: "—")
            } else {
                val id = runCatching { equipmentFromQr(qr.text.toString().trim()) }.getOrNull()
                val equipment = cfg.rows("ekipmanlar").find { it.str("id") == id }
                equipment?.let {
                    val owner = view.owners[id]
                    it.str("ad") + " · " + (users.find { u -> u.str("id") == owner }?.str("ad") ?: "Boşta")
                }.orEmpty()
            }
            availability.visibility = if (availability.text.isBlank()) View.GONE else View.VISIBLE
        }
        qr.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) { updateItem?.invoke() }
        })
        select(material) { updateItem?.invoke() }
        // İadede kullanıcıyı, stok işlemlerinde QR alanını gizler.
        fun fields(i: Int) {
            selectedType = i
            buttons.forEachIndexed { index, button ->
                button.isSelected = index == i
                if (button.isSelected) button.paintAction(ink, Color.WHITE)
                else button.paintAction(Color.WHITE, ink, border)
            }
            qrRow.visibility = if (i < 2) View.VISIBLE else View.GONE
            listOf(matLabel,material,amountLabel,amount).forEach { it.visibility = if (i >= 2) View.VISIBLE else View.GONE }
            listOf(userLabel,user).forEach { it.visibility = if (i == 1) View.GONE else View.VISIBLE }
            updateItem?.invoke()
        }
        for (pair in names.indices.chunked(2)) {
            val row = LinearLayout(this)
            modes.addView(row)
            for (index in pair) {
                val button = action(row, names[index]) { fields(index) }
                button.layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply {
                    topMargin = dp(6)
                    if (index == pair.first()) marginEnd = dp(6)
                }
                buttons.add(button)
            }
        }
        fields(selectedType)
        action(body, "İşlemi kaydet") {
            val index = selectedType
            val command = JsonObject().apply {
                addProperty("tur", types[index])
                if (index < 2) addProperty("qr",qr.text.toString().trim())
                if (index != 1) addProperty("kullanici", users.getOrNull(user.selectedItemPosition)?.str("id").orEmpty())
                if (index >= 2) {
                    addProperty("malzeme", materials.getOrNull(material.selectedItemPosition)?.str("id").orEmpty())
                    addProperty("adet",amount.text.toString().toLongOrNull() ?: 0L)
                }
                addProperty("kapanma",crash)
            }
            try {
                val op = tablet!!.record(command)
                say(op.islem_id + " · YEREL · Cihaza kaydedildi.")
                refresh()
            } catch (e: Rule) { failure(e) }
        }
        action(body, "Senkronize et", secondary = true, run = ::sync)
        action(body, "Deneme paneli", secondary = true) { panel = true; screen() }
    }

    // Kameranın okuduğu metni forma aktarır. Kontrol hanesi ortak modülde doğrulanır.
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if (requestCode == 700 && resultCode == RESULT_OK)
            qrField?.setText(data?.getStringExtra("qr"))
    }
    // Bağlantı kaybı, düşük pil ve yazım sırasında kapanma gibi durumları denemeyi sağlar.
    private fun drawPanel() {
        label(body, "Ağ kaynağı")
        val nets = listOf("Sistem", "WIFI", "MOBIL", "YOK")
        val net = choices(body,nets)
        net.setSelection(nets.indexOf(overrideNet).coerceAtLeast(0))
        label(body, "Pil yüzdesi · sistem değerini kullanmak için boş bırak")
        val battery = input(overrideBattery?.toString().orEmpty(), "0–100")
        battery.inputType = android.text.InputType.TYPE_CLASS_NUMBER
        fun toggle(name: String, initial: Boolean) = CheckBox(this).apply {
            text = name
            isChecked = initial
            body.addView(this)
        }
        val discard = toggle("Sonraki senkronizasyonda yanıtı at", lose)
        val interrupt = toggle("İşlem yazılırken uygulamayı kapat", crash)
        action(body,"Değerleri uygula") {
            val v = battery.text.toString().trim()
            if (v.isNotEmpty() && v.toIntOrNull() !in 0..100) {
                say("Pil düzeyi 0 ile 100 arasında olmalı.",true)
            } else {
                overrideBattery = v.toIntOrNull()
                lose = discard.isChecked
                crash = interrupt.isChecked
                overrideNet = nets[net.selectedItemPosition].takeUnless { it == "Sistem" }
                panel = false
                screen()
            }
        }
        action(body,"Ayarları sunucudan yenile", secondary = true, run = ::reloadSettings)
        action(body,"İşlem ekranı", secondary = true) { panel = false; screen() }
    }

    // Kullanıcı istediğinde başlangıç dosyasını tekrar alır. Çevrimdışı açılışta sunucu gerekmez.
    private fun reloadSettings() {
        val device = tablet ?: return
        if (busy) return say("Devam eden istek tamamlanınca tekrar dene.", true)
        if (device.network == "YOK") return failure(Rule("BAGLANTI_YOK"))
        busy = true
        say("Ayarlar alınıyor…")
        io.execute {
            val result = runCatching { Api(base).initial() }
            runOnUiThread {
                if (!ready) return@runOnUiThread
                busy = false
                val cfg = result.getOrNull()
                if (cfg == null) {
                    say("Başlangıç verisi alınamadı. Mevcut ayarlar korunuyor.", true)
                } else {
                    runCatching {
                        device.refreshConfig(cfg) {
                            prefs.edit().putString("config", json.toJson(cfg.raw)).commit()
                        }
                    }.onSuccess {
                        config = cfg
                        if (!panel) screen()
                        say("Ayarlar yenilendi. Pil eşiği %${cfg.setting("pil_esigi")}, mobil paket ${cfg.setting("mobil_paket")} işlem.")
                    }.onFailure {
                        say("Yeni ayarlar kaydedilemedi. Cihaz ve kayıt kimliklerini kontrol et.", true)
                    }
                }
                attemptReconnect()
            }
        }
    }
    // Ağ isteğini arka planda çalıştırır. Yanıt geldiğinde sonuçları ve geri alınan işlemleri ekranda gösterir.
    private fun sync() {
        val d = tablet ?: return
        if (busy) return
        val batch = try { d.batch(now()) } catch (e: Rule) {
            if (e.code != "ERKEN_DENEME") reconnectPending = false
            failure(e)
            return
        }
        root.removeCallbacks(reconnect)
        reconnectPending = false
        val drop = lose
        lose = false
        busy = true
        say("Senkronizasyon sürüyor…")
        io.execute {
            val result = runCatching { Api(base).sync(batch) }
            runOnUiThread {
                if (!ready) return@runOnUiThread
                busy = false
                try {
                    val reply = result.getOrNull() ?: d.networkError(now(),"BAGLANTI_YOK")
                    if (drop) d.networkError(now(),"YANIT_KAYBI")
                    // Eski kayıtlar güncellenmeden önce hangi işlemlerin geri alındığını belirler.
                    val reverted = d.reversals(reply)
                    val stats = d.accept(batch,reply)
                    val details = reply.results.joinToString("\n") {
                        it.islem_id + " · " + it.durum + (it.kod?.let { code -> " · " + code } ?: "")
                    }
                    say("Gönderilen " + stats["gonderilen"] + " · Alınan " + stats["alinan"] +
                        " · Bekleyen " + stats["kalan"] + " · Tekrar " + stats["tekrar"] +
                        if (details.isEmpty()) "" else "\n" + details, reply.results.any { it.durum == "RED" })
                    if (reverted.isNotEmpty()) android.app.AlertDialog.Builder(this)
                        .setTitle("Geri alınan işlemler").setMessage(reverted.joinToString("\n") { it.islem_id + " · " + it.kod })
                        .setPositiveButton("Tamam",null).show()
                } catch (e: Rule) { failure(e) }
                refresh()
                attemptReconnect()
            }
        }
    }
}
