package com.example.data.remote

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/**
 * Immutable live snapshot of a temporary email provider's health & comparison metrics.
 */
data class ProviderHealthSnapshot(
    val provider: String,
    val displayName: String,
    val score: Int,
    val avgLatencyMs: Long,
    val successCount: Int,
    val failureCount: Int,
    val otpDeliveredCount: Int,
    val cooldownRemainingSec: Long,
    val lastError: String = "",
) {
    val isAvailable: Boolean get() = cooldownRemainingSec <= 0L
}

/**
 * Tracks real-time per-provider performance (EMA latency, success ratio, consecutive errors,
 * escalating 429/403 cooldowns, and actual OTP delivery affinity) to dynamically rank temp mail
 * providers and route new mailboxes to the healthiest, fastest backend.
 */
class TempMailHealthTracker {

    private class MutableMetrics(
        val provider: String,
        val displayName: String,
        val baseScore: Int,
    ) {
        @Volatile var successCount: Int = 0
        @Volatile var failureCount: Int = 0
        @Volatile var consecutiveFailures: Int = 0
        @Volatile var rateLimitHits: Int = 0
        @Volatile var emaLatencyMs: Double = 0.0
        @Volatile var cooldownUntilMs: Long = 0L
        @Volatile var otpDeliveredCount: Int = 0
        @Volatile var lastOtpAtMs: Long = 0L
        @Volatile var lastError: String = ""
    }

    private val metricsMap = ConcurrentHashMap<String, MutableMetrics>()

    init {
        register(TempMailService.PROVIDER_MAIL_TM, "mail.tm", baseScore = 74)
        register(TempMailService.PROVIDER_MAIL_GW, "mail.gw", baseScore = 72)
        register(TempMailService.PROVIDER_TEMP_FAST_MAIL, "tempfastmail", baseScore = 70)
        register(TempMailService.PROVIDER_MAILDROP, "maildrop.cc", baseScore = 66)
        register(TempMailService.PROVIDER_TEMP_MAIL_LOL, "tempmail.lol", baseScore = 60)
    }

    private fun register(provider: String, displayName: String, baseScore: Int) {
        metricsMap[provider] = MutableMetrics(provider, displayName, baseScore)
    }

    private fun metricsFor(provider: String): MutableMetrics =
        metricsMap.computeIfAbsent(provider) { MutableMetrics(it, it, baseScore = 60) }

    fun recordSuccess(provider: String, latencyMs: Long) {
        val m = metricsFor(provider)
        synchronized(m) {
            m.successCount++
            m.consecutiveFailures = 0
            m.rateLimitHits = 0
            m.lastError = ""
            m.cooldownUntilMs = 0L
            val clamped = latencyMs.coerceIn(20L, 20_000L).toDouble()
            m.emaLatencyMs = if (m.emaLatencyMs <= 0.0) clamped else (m.emaLatencyMs * 0.65) + (clamped * 0.35)
        }
    }

    fun recordFailure(provider: String, latencyMs: Long, errorLabel: String) {
        val m = metricsFor(provider)
        synchronized(m) {
            m.failureCount++
            m.consecutiveFailures++
            m.lastError = errorLabel.take(48)
            val clamped = latencyMs.coerceIn(50L, 20_000L).toDouble()
            m.emaLatencyMs = if (m.emaLatencyMs <= 0.0) clamped else (m.emaLatencyMs * 0.7) + (clamped * 0.3)
        }
    }

    fun recordRateLimit(provider: String, retryAfterMs: Long?) {
        val m = metricsFor(provider)
        synchronized(m) {
            m.rateLimitHits++
            m.failureCount++
            m.consecutiveFailures++
            m.lastError = "Giới hạn 429/403"
            val escalated = when (m.rateLimitHits) {
                1 -> 15_000L
                2 -> 30_000L
                3 -> 60_000L
                else -> 120_000L
            }
            val duration = maxOf(escalated, retryAfterMs ?: 0L).coerceIn(10_000L, 120_000L)
            m.cooldownUntilMs = System.currentTimeMillis() + duration
        }
    }

    fun recordOtpDelivered(provider: String) {
        val m = metricsFor(provider)
        synchronized(m) {
            m.otpDeliveredCount++
            m.lastOtpAtMs = System.currentTimeMillis()
        }
    }

    fun isOnCooldown(provider: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val m = metricsMap[provider] ?: return false
        return nowMs < m.cooldownUntilMs
    }

    fun cooldownRemainingSec(provider: String, nowMs: Long = System.currentTimeMillis()): Long {
        val m = metricsMap[provider] ?: return 0L
        val diff = m.cooldownUntilMs - nowMs
        return if (diff > 0L) ((diff + 999L) / 1_000L) else 0L
    }

    /**
     * Dynamically orders providers by live composite health score while keeping an explicitly
     * preferred provider at the front whenever it isn't actively rate-limited/cooled down.
     */
    fun rankedProviders(
        baseOrder: List<String>,
        explicitPreferred: String? = null,
    ): List<String> {
        val now = System.currentTimeMillis()
        val scored = baseOrder.distinct().sortedByDescending { provider ->
            val rawScore = computeScore(metricsFor(provider), now)
            if (provider == explicitPreferred && !isOnCooldown(provider, now)) {
                rawScore + 100
            } else {
                rawScore
            }
        }
        return scored
    }

    fun snapshots(): List<ProviderHealthSnapshot> {
        val now = System.currentTimeMillis()
        return metricsMap.values.map { m ->
            synchronized(m) {
                ProviderHealthSnapshot(
                    provider = m.provider,
                    displayName = m.displayName,
                    score = computeScore(m, now),
                    avgLatencyMs = m.emaLatencyMs.roundToInt().toLong(),
                    successCount = m.successCount,
                    failureCount = m.failureCount,
                    otpDeliveredCount = m.otpDeliveredCount,
                    cooldownRemainingSec = if (m.cooldownUntilMs > now) ((m.cooldownUntilMs - now + 999L) / 1_000L) else 0L,
                    lastError = m.lastError,
                )
            }
        }.sortedByDescending { it.score }
    }

    private fun computeScore(m: MutableMetrics, nowMs: Long): Int {
        var score = m.baseScore
        val total = m.successCount + m.failureCount
        if (total > 0) {
            val rate = m.successCount.toDouble() / total.toDouble()
            score += ((rate - 0.5) * 32.0).roundToInt() // -16 .. +16
        }
        if (m.emaLatencyMs > 0.0) {
            score += when {
                m.emaLatencyMs < 450.0 -> 12
                m.emaLatencyMs < 900.0 -> 6
                m.emaLatencyMs < 1_800.0 -> 0
                else -> -8
            }
        }
        // Consecutive failure penalty
        score -= (m.consecutiveFailures * 14).coerceAtMost(42)

        // Cooldown suppression
        if (nowMs < m.cooldownUntilMs) {
            score -= 45
        }

        // Real OTP delivery affinity bonus (providers proven to receive VMOS codes quickly)
        if (m.otpDeliveredCount > 0) {
            val otpBonus = (m.otpDeliveredCount * 4).coerceAtMost(12)
            score += otpBonus
        }

        return score.coerceIn(0, 100)
    }
}
