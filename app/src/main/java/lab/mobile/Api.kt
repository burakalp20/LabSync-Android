package lab.mobile

import lab.*
import java.net.HttpURLConnection
import java.net.URL

class Api(private val base: String) {
    // Başlangıç verisini GET ile alır. İşlem paketi varsa JSON gövdesini POST ile gönderir.
    private fun request(path: String, body: String? = null): String {
        val connection = URL(base.trimEnd('/') + path).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 5000
            connection.readTimeout = 8000
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally { connection.disconnect() }
    }
    // İlk kurulumda cihaz listesini ve uygulama kurallarını sunucudan alır.
    fun initial() = Config(parse(request("/baslangic")))
    // Sunucunun döndürdüğü işlem geçmişini ve kararları Reply nesnesine çevirir.
    fun sync(ops: List<Op>): Reply = json.fromJson(request("/senkron", json.toJson(ops)), Reply::class.java)
}
