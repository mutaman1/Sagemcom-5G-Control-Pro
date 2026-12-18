package com.sagemcom.controlpro.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.FormBody
import org.apache.commons.codec.digest.Sha2Crypt
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

data class RouterReadResult(
    val endpoint: String,
    val httpCode: Int?,
    val body: String?,
    val error: String? = null
)

class RouterReadApi(
    private val baseUrl: String = "http://192.168.1.1"
) {
    private val cookieStore = mutableMapOf<String, List<Cookie>>()
    private val client = OkHttpClient.Builder()
        .cookieJar(object : CookieJar {
            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                synchronized(cookieStore) {
                    val current = cookieStore[url.host].orEmpty().toMutableList()
                    for (cookie in cookies) {
                        current.removeAll { it.name == cookie.name && it.matches(url) }
                        if (cookie.expiresAt > System.currentTimeMillis()) current.add(cookie)
                    }
                    cookieStore[url.host] = current.filter { it.expiresAt > System.currentTimeMillis() }
                }
            }

            override fun loadForRequest(url: HttpUrl): List<Cookie> =
                synchronized(cookieStore) { cookieStore[url.host].orEmpty() }
        })
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(7, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    suspend fun read(endpoint: String): RouterReadResult = withContext(Dispatchers.IO) {
        require(endpoint.startsWith("/") && !endpoint.startsWith("//")) {
            "Invalid router endpoint"
        }
        val request = Request.Builder()
            .url(baseUrl.trimEnd('/') + endpoint)
            .get()
            .header("Accept", "application/json")
            .build()
        try {
            client.newCall(request).execute().use { response ->
                RouterReadResult(
                    endpoint = endpoint,
                    httpCode = response.code,
                    body = response.body?.string()?.take(12000)
                )
            }
        } catch (e: Exception) {
            RouterReadResult(endpoint, null, null, e.message ?: "Network error")
        }
    }


    private fun cookieValue(name: String): String? =
        synchronized(cookieStore) {
            cookieStore.values.flatten().firstOrNull { it.name.equals(name, true) }?.value
        }

    private fun sha512(value: String): String =
        MessageDigest.getInstance("SHA-512").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun makeCnonce(): String {
        val random = SecureRandom()
        return buildString(19) { repeat(19) { append(random.nextInt(10)) } }
    }

    suspend fun login(username: String, password: String): RouterReadResult =
        withContext(Dispatchers.IO) {
            if (username.isBlank() || password.isEmpty()) {
                return@withContext RouterReadResult("/api/v1/login", null, null, "أدخل اسم المستخدم وكلمة المرور")
            }
            try {
                val paramsBody = FormBody.Builder().add("login", username).build()
                val paramsRequest = Request.Builder()
                    .url(baseUrl.trimEnd('/') + "/api/v1/login-params")
                    .post(paramsBody)
                    .header("Accept", "application/json, text/plain, */*")
                    .build()
                val paramsResponse = client.newCall(paramsRequest).execute()
                val paramsCode = paramsResponse.code
                val paramsText = paramsResponse.body?.string().orEmpty()
                paramsResponse.close()
                if (paramsCode !in 200..299) {
                    return@withContext RouterReadResult("/api/v1/login-params", paramsCode, paramsText.take(2000),
                        if (paramsCode == 429) "الراوتر قيّد محاولات الدخول. انتظر قبل المحاولة التالية." else "تعذر جلب معاملات تسجيل الدخول")
                }
                val salt = cookieValue("salt")
                    ?: return@withContext RouterReadResult("/api/v1/login-params", paramsCode, paramsText.take(2000), "لم تصل cookie باسم salt")
                val nonce = cookieValue("nonce")
                    ?: return@withContext RouterReadResult("/api/v1/login-params", paramsCode, paramsText.take(2000), "لم تصل cookie باسم nonce")
                // The router sends the SHA-512 crypt salt as a raw cookie value.
                // Apache Commons Codec expects the modular-crypt form: $6$<salt>$.
                val normalizedSalt = if (salt.startsWith("$" + "6$")) salt else "$" + "6$" + salt + "$"
                require(salt.matches(Regex("[./0-9A-Za-z]{1,16}"))) {
                    "Invalid raw SHA-512 salt received from router"
                }
                val crypt = Sha2Crypt.sha512Crypt(password.toByteArray(Charsets.UTF_8), normalizedSalt)
                // The web UI hashes everything after the "$6$" prefix (salt$digest).
                val passwordPart = crypt.removePrefix("$" + "6$")
                val first = sha512(username + ":" + nonce + ":" + passwordPart)
                val cnonce = makeCnonce()
                val authKey = sha512(first + ":0:" + cnonce)
                val loginBody = FormBody.Builder()
                    .add("login", username)
                    .add("auth_key", authKey)
                    .add("cnonce", cnonce)
                    .build()
                val loginRequest = Request.Builder()
                    .url(baseUrl.trimEnd('/') + "/api/v1/login")
                    .post(loginBody)
                    .header("Accept", "application/json, text/plain, */*")
                    .build()
                val calculatedResponse = client.newCall(loginRequest).execute()
                val calculatedCode = calculatedResponse.code
                val calculatedBody = calculatedResponse.body?.string().orEmpty()
                calculatedResponse.close()

                if (calculatedCode in 200..299) {
                    RouterReadResult("/api/v1/login", calculatedCode, calculatedBody.take(3000))
                } else if (calculatedCode == 429) {
                    RouterReadResult("/api/v1/login", calculatedCode, calculatedBody.take(3000),
                        "الراوتر قيّد محاولات الدخول. لا تعاود المحاولة الآن.")
                } else {
                    // Match the router UI fallback after a rejected challenge login.
                    val directBody = FormBody.Builder()
                        .add("login", username)
                        .add("password", password)
                        .build()
                    val directRequest = Request.Builder()
                        .url(baseUrl.trimEnd('/') + "/api/v1/login")
                        .post(directBody)
                        .header("Accept", "text/plain, */*")
                        .build()
                    client.newCall(directRequest).execute().use { directResponse ->
                        val directText = directResponse.body?.string().orEmpty()
                        RouterReadResult("/api/v1/login", directResponse.code, directText.take(3000),
                            if (directResponse.code == 429) "الراوتر قيّد محاولات الدخول. انتظر قبل المحاولة التالية."
                            else if (directResponse.code !in 200..299) "فشل تسجيل الدخول بالطريقة المحسوبة والاحتياطية."
                            else null)
                    }
                }
            } catch (e: Exception) {
                RouterReadResult("/api/v1/login", null, null, e.message ?: "Login error")
            }
        }

    suspend fun checkAuthentication(): List<RouterReadResult> {
        return listOf(read("/api/v1/authenticated"), read("/api/v1/get_user"))
    }

    suspend fun readDns(): List<RouterReadResult> = listOf(
        read("/api/v1/dns"),
        read("/api/v1/dns/ipv4"),
        read("/api/v1/dns/ipv6")
    )

    suspend fun readDashboard(): List<RouterReadResult> {
        val endpoints = listOf(
            "/api/v1/cellular/network_type",
            "/api/v1/cellular/interface",
            "/api/v1/cellular/interface_5g",
            "/api/v1/cellular/access_point",
            "/api/v1/cellular/interface/network_mode",
            "/api/v1/cellular/interface/network_search_mode",
            "/api/v1/cellular/interface/rssi",
            "/api/v1/cellular/interface_5g/rssi",
            "/api/v1/cellular/session",
            "/api/v1/cellular/provider",
            "/api/v1/cellular/interface/usim/status",
            "/api/v1/cellular/roaming",
            "/api/v1/wireless",
            "/api/v1/wireless/24",
            "/api/v1/wireless/5",
            "/api/v1/wireless/24/stats",
            "/api/v1/wireless/5/stats",
            "/api/v1/wireless/assoclist24",
            "/api/v1/wireless/assoclist5",
            "/api/v1/wan/status",
            "/api/v1/wan/ipv4",
            "/api/v1/wan/ipv6",
            "/api/v1/lan/bridge_ip",
            "/api/v1/lan/stats",
            "/api/v1/network_parameters",
            "/api/v1/hosts",
            "/api/v1/hosts/arp_table",
            "/api/v1/dhcp/leases",
            "/api/v1/dhcp/clients"
        )
        return endpoints.map { read(it) }
    }

    fun clearSession() {
        synchronized(cookieStore) { cookieStore.clear() }
    }

    fun hasSessionCookies(): Boolean =
        synchronized(cookieStore) {
            cookieStore.values.flatten().any {
                (it.name.equals("session", true) || it.name.equals("auth", true) ||
                    it.name.equals("sid", true) || it.name.equals("sessionid", true)) &&
                    it.expiresAt > System.currentTimeMillis()
            }
        }
}
