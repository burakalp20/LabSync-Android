package lab

import com.google.gson.JsonObject
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress

// Her cihazın kuyruğu ayrıdır. Tüm cihazlar aynı sunucuya bağlanır.
class Simulation(val config: Config) {
    private val server = Server(config)
    private val devices = config.devices.keys.associateWith { Device(it, config) }
    private var now = 0L
    private fun device(id: String) = devices[id] ?: reject("BULUNAMADI")
    // Bir JSONL satırını işler ve aynı sıra numarasıyla tek bir sonuç üretir.
    fun run(c: JsonObject, no: Int): Map<String,Any> {
        val command = c.str("komut")
        val output = mutableMapOf<String,Any>("no" to no, "komut" to command, "durum" to "TAMAM")
        try {
            when (command) {
                // Zaman komutu simülasyon saatini verilen saniyeye ayarlar. Gerçekte beklemek gerekmez.
                "zaman" -> {
                    val t = c.get("saniye").asLong
                    if (t < now) reject("ZAMAN_GERI")
                    now = t
                }
                "sorgu" -> output.putAll(if (c.str("yer") == "SUNUCU") server.query() else device(c.str("yer")).query())
                else -> {
                    val d = device(c.str("cihaz"))
                    when (command) {
                        "cihaz_durumu" -> {
                            c.get("ag")?.let { d.network = it.asString }
                            c.get("pil")?.let { d.battery = it.asInt }
                        }
                        "ac" -> d.start()
                        "kapat" -> d.close()
                        "islem" -> {
                            val op = d.record(c)
                            output["islem_id"] = op.islem_id
                            output["saat"] = op.saat
                        }
                        "senkron" -> {
                            val batch = d.batch(now)
                            // Sunucu paketi işler. Yanıt kaybolursa cihaz onay alamadığı için kayıtlar kuyrukta kalır.
                            val reply = server.sync(batch)
                            if (c.get("yanit_kayip")?.asBoolean == true) d.networkError(now, "YANIT_KAYBI")
                            output.putAll(d.accept(batch, reply))
                        }
                    }
                }
            }
        } catch (e: Rule) { output["durum"] = "RED"; output["kod"] = e.code }
        return output
    }
}

// GET ile başlangıç verisini verir, POST ile cihazın işlem paketini ortak sunucuya iletir.
fun serve(config: Config, port: Int) {
    val server = Server(config)
    val http = HttpServer.create(InetSocketAddress(port), 0)
    http.createContext("/") { ex ->
        val (status, data) = try {
            when (ex.requestMethod to ex.requestURI.path) {
                "GET" to "/baslangic" -> 200 to config.raw
                "POST" to "/senkron" -> {
                    val payload = ex.requestBody.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val ops = json.fromJson(payload, Array<Op>::class.java).toList()
                    require(ops.all { it.cihaz in config.devices })
                    200 to server.sync(ops)
                }
                else -> 404 to mapOf("hata" to "Uç nokta bulunamadı")
            }
        } catch (e: RuntimeException) { 400 to mapOf("hata" to "Geçersiz istek") }
        val bytes = json.toJson(data).toByteArray(Charsets.UTF_8)
        ex.responseHeaders.set("Content-Type", "application/json; charset=utf-8")
        ex.sendResponseHeaders(status, bytes.size.toLong())
        ex.responseBody.use { it.write(bytes) }
    }
    http.start()
    println("Sunucu hazır (port " + http.address.port + ")")
}

// --sunucu ile HTTP hizmetini başlatır. İki dosya verildiğinde komutları sırayla çalıştırır.
fun main(args: Array<String>) {
    if (args.firstOrNull() == "--sunucu") {
        serve(Config(parse(File(args[1]).readText().removePrefix("\uFEFF"))), args.getOrNull(2)?.toInt() ?: 8080)
        return
    }
    require(args.size == 2) { "İki dosya gerekli: baslangic.json komutlar.jsonl" }
    val sim = Simulation(Config(parse(File(args[0]).readText().removePrefix("\uFEFF"))))
    val out = System.out.bufferedWriter(Charsets.UTF_8)
    File(args[1]).useLines { lines -> lines.forEachIndexed { i, line ->
        out.write(json.toJson(sim.run(parse(line.removePrefix("\uFEFF")), i + 1)))
        out.newLine()
    } }
    out.flush()
}
