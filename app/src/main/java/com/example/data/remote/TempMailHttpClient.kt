package com.example.data.remote

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Shared hardened HTTPS client for keyless temp mail providers (mail.tm, mail.gw,
 * tempfastmail.com, tempmail.lol, maildrop.cc):
 *  - In-memory CookieJar so Cloudflare/session cookies persist across requests per host
 *  - IPv4-first DNS resolution to avoid broken mobile/ISP IPv6 connect timeouts
 *  - Browser-like User-Agent + Origin/Referer headers for mail.tm and mail.gw
 */
object TempMailHttpClient {
    private const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    private val hostCookies = ConcurrentHashMap<String, MutableList<Cookie>>()

    private val inMemoryCookieJar = object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            if (cookies.isEmpty()) return
            val host = url.host.lowercase()
            val bucket = hostCookies.computeIfAbsent(host) { mutableListOf() }
            synchronized(bucket) {
                val now = System.currentTimeMillis()
                cookies.forEach { incoming ->
                    bucket.removeAll { it.name == incoming.name && it.domain == incoming.domain && it.path == incoming.path }
                    if (incoming.expiresAt > now) {
                        bucket.add(incoming)
                    }
                }
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val host = url.host.lowercase()
            val bucket = hostCookies[host] ?: return emptyList()
            val now = System.currentTimeMillis()
            synchronized(bucket) {
                bucket.removeAll { it.expiresAt <= now }
                return bucket.filter { it.matches(url) }
            }
        }
    }

    private val ipv4FirstDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val all = Dns.SYSTEM.lookup(hostname)
            if (all.size <= 1) return all
            val v4 = all.filterIsInstance<Inet4Address>()
            val others = all.filterNot { it is Inet4Address }
            return if (v4.isNotEmpty()) v4 + others else all
        }
    }

    val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(ipv4FirstDns)
            .cookieJar(inMemoryCookieJar)
            .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(18, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(24, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .addInterceptor { chain ->
                val original = chain.request()
                val host = original.url.host.lowercase()
                val builder = original.newBuilder()
                    .header("User-Agent", BROWSER_USER_AGENT)
                    .header("Accept-Language", "vi-VN,vi;q=0.9,en-US;q=0.8,en;q=0.7")
                if (original.header("Accept").isNullOrBlank()) {
                    builder.header("Accept", "application/json, text/plain, */*")
                }
                when {
                    host.endsWith("mail.tm") -> {
                        builder.header("Origin", "https://mail.tm")
                        builder.header("Referer", "https://mail.tm/")
                    }
                    host.endsWith("mail.gw") -> {
                        builder.header("Origin", "https://mail.gw")
                        builder.header("Referer", "https://mail.gw/")
                    }
                }
                chain.proceed(builder.build())
            }
            .build()
    }
}
