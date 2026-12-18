package com.sagemcom.controlpro.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

data class RouterProbe(
    val reachable: Boolean,
    val httpCode: Int? = null,
    val message: String
)

class RouterApi(
    private val baseUrl: String = "http://192.168.1.1"
) {
    suspend fun probe(): RouterProbe = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL("$baseUrl/").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 4000
                readTimeout = 4000
                instanceFollowRedirects = false
                setRequestProperty("Accept", "text/html")
            }
            val code = connection.responseCode
            RouterProbe(
                reachable = code in 200..499,
                httpCode = code,
                message = if (code in 200..499) "تم الوصول إلى واجهة الراوتر" else "استجابة غير متوقعة من الراوتر"
            )
        } catch (_: Exception) {
            RouterProbe(
                reachable = false,
                message = "تعذر الوصول. تأكد من اتصال الهاتف بشبكة الراوتر."
            )
        } finally {
            connection?.disconnect()
        }
    }
}
