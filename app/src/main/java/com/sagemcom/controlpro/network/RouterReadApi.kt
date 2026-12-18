package com.sagemcom.controlpro.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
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

    suspend fun checkAuthentication(): List<RouterReadResult> {
        return listOf(read("/api/v1/authenticated"), read("/api/v1/get_user"))
    }

    suspend fun readDashboard(): List<RouterReadResult> {
        val endpoints = listOf(
            "/api/v1/cellular/network_type",
            "/api/v1/cellular/interface/rssi",
            "/api/v1/cellular/interface_5g/rssi",
            "/api/v1/cellular/session",
            "/api/v1/cellular/provider",
            "/api/v1/cellular/interface/usim/status",
            "/api/v1/hosts"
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
