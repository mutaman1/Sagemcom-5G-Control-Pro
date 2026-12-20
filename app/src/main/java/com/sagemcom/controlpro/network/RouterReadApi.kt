package com.sagemcom.controlpro.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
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
                return@withContext RouterReadResult(
                    "/api/v1/login", null, null, "أدخل اسم المستخدم وكلمة المرور"
                )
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
                    return@withContext RouterReadResult(
                        "/api/v1/login-params",
                        paramsCode,
                        paramsText.take(2000),
                        if (paramsCode == 429) {
                            "الراوتر قيّد محاولات الدخول. انتظر ولا تكرر المحاولة."
                        } else {
                            "تعذر جلب معاملات تسجيل الدخول."
                        }
                    )
                }

                val salt = cookieValue("salt")
                    ?: return@withContext RouterReadResult(
                        "/api/v1/login-params", paramsCode, paramsText.take(2000),
                        "لم تصل cookie باسم salt؛ أوقفنا الدخول لحماية كلمة المرور."
                    )
                val nonce = cookieValue("nonce")
                    ?: return@withContext RouterReadResult(
                        "/api/v1/login-params", paramsCode, paramsText.take(2000),
                        "لم تصل cookie باسم nonce؛ أوقفنا الدخول لحماية كلمة المرور."
                    )

                require(salt.matches(Regex("[./0-9A-Za-z]{1,16}"))) {
                    "قيمة salt المستلمة من الراوتر غير صالحة."
                }
                val normalizedSalt = "$" + "6$" + salt + "$"
                val crypt = Sha2Crypt.sha512Crypt(
                    password.toByteArray(Charsets.UTF_8),
                    normalizedSalt
                )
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

                client.newCall(loginRequest).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    RouterReadResult(
                        "/api/v1/login",
                        response.code,
                        body.take(3000),
                        when {
                            response.code in 200..299 -> null
                            response.code == 429 -> "الراوتر قيّد محاولات الدخول. لا تعاود المحاولة الآن."
                            else -> "رفض الراوتر تسجيل الدخول بالطريقة المحسوبة. لم نرسل كلمة المرور كنص مكشوف."
                        }
                    )
                }
            } catch (e: Exception) {
                RouterReadResult("/api/v1/login", null, null, e.message ?: "Login error")
            }
        }

    suspend fun checkAuthentication(): List<RouterReadResult> = listOf(
        read("/api/v1/authenticated"),
        read("/api/v1/get_user")
    )

    // DNS write/read routes have not yet been confirmed for this firmware.
    // Do not probe guessed endpoints or show a false success state.
    suspend fun readDns(): List<RouterReadResult> = listOf(
        RouterReadResult(
            "DNS",
            null,
            null,
            "قراءة DNS غير مفعّلة بعد: مسار القراءة الخاص بهذا الإصدار لم يُثبت."
        )
    )

    // Device-list routes have not yet been confirmed for this firmware.
    suspend fun readDevices(): List<RouterReadResult> = listOf(
        RouterReadResult(
            "Connected devices",
            null,
            null,
            "قائمة الأجهزة غير مفعّلة بعد: نحتاج مساراً مؤكداً من هذا الإصدار قبل عرض بيانات أو تنفيذ حظر."
        )
    )

    suspend fun readDashboard(): List<RouterReadResult> {
        val confirmedEndpoints = listOf(
            "/api/v1/authenticated",
            "/api/v1/get_user",
            "/api/v1/device/features",
            "/api/v1/cellular/network_type",
            "/api/v1/cellular/interface",
            "/api/v1/cellular/interface_5g",
            "/api/v1/cellular/access_point",
            "/api/v1/cellular/interface/network_mode",
            "/api/v1/cellular/interface/network_search_mode",
            "/api/v1/cellular/interface/rssi",
            "/api/v1/cellular/interface_5g/rssi",
            "/api/v1/cellular/provider",
            "/api/v1/cellular/interface/usim/status"
        )
        return confirmedEndpoints.map { read(it) } + listOf(
            RouterReadResult(
                "/api/v1/hosts (غير مؤكد)",
                null,
                null,
                "مسار قراءة الأجهزة غير مؤكد لهذا الإصدار؛ لم يتم إرسال أي طلب."
            )
        )
    }

    fun clearSession() {
        synchronized(cookieStore) { cookieStore.clear() }
    }

    fun hasSessionCookies(): Boolean =
        synchronized(cookieStore) {
            cookieStore.values.flatten().any {
                (it.name.equals("session", true) ||
                    it.name.equals("auth", true) ||
                    it.name.equals("sid", true) ||
                    it.name.equals("sessionid", true)) &&
                    it.expiresAt > System.currentTimeMillis()
            }
        }
}
