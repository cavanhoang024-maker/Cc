package com.example.domain

import android.net.Uri
import java.util.Locale

/**
 * Enforces the locked browsing policy:
 * - Only HTTPS navigation is permitted.
 * - Primary locked destination: https://cloud.vmoscloud.com/new-user-benefits
 * - Same-domain *.vmoscloud.com pages and essential OAuth login endpoints are allowed.
 * - All arbitrary external websites and dangerous schemes are blocked.
 */
object DomainLockPolicy {
    const val HOME_URL = "https://cloud.vmoscloud.com/new-user-benefits"
    const val LOCKED_HOST = "cloud.vmoscloud.com"

    private val exactAuthHosts = setOf(
        "accounts.google.com",
        "accounts.youtube.com",
        "oauth2.googleapis.com",
        "www.facebook.com",
        "m.facebook.com",
        "web.facebook.com",
        "appleid.apple.com",
        "challenges.cloudflare.com",
    )

    private val allowedHostSuffixes = listOf(
        ".vmoscloud.com",
        ".googleusercontent.com",
        ".gstatic.com",
    )

    fun isAllowedNavigation(rawUrl: String?): Boolean {
        if (rawUrl.isNullOrBlank()) return false
        val uri = runCatching { Uri.parse(rawUrl) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false

        // Strictly allow HTTPS only (block http, javascript, file, intent, data, content, etc.)
        if (scheme != "https") return false

        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        return isAllowedHost(host)
    }

    fun isVmosOrigin(rawUrl: String?): Boolean {
        if (rawUrl.isNullOrBlank()) return false
        val uri = runCatching { Uri.parse(rawUrl) }.getOrNull() ?: return false
        if (uri.scheme?.lowercase(Locale.ROOT) != "https") return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        return host == "vmoscloud.com" || host.endsWith(".vmoscloud.com")
    }

    fun extractDisplayHost(rawUrl: String?): String {
        if (rawUrl.isNullOrBlank()) return LOCKED_HOST
        val uri = runCatching { Uri.parse(rawUrl) }.getOrNull() ?: return LOCKED_HOST
        return uri.host?.lowercase(Locale.ROOT)?.ifBlank { LOCKED_HOST } ?: LOCKED_HOST
    }

    private fun isAllowedHost(host: String): Boolean {
        if (host == "vmoscloud.com" || host == LOCKED_HOST) return true
        if (host in exactAuthHosts) return true
        return allowedHostSuffixes.any { suffix -> host.endsWith(suffix) }
    }
}
