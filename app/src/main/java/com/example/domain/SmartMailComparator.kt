package com.example.domain

import com.example.data.local.MailMessageEntity
import java.security.MessageDigest
import kotlin.math.max
import kotlin.math.min

data class OtpCandidate(
    val code: String,
    val confidence: Int,
    val fromSubject: Boolean,
)

data class ScoredMailMessage(
    val message: MailMessageEntity,
    val relevanceScore: Int,
    val otpConfidence: Int,
    val isFresh: Boolean,
)

/**
 * High-precision email & OTP comparison engine:
 *  - Scores EVERY 4–8 digit candidate inside context windows (VN / EN / CN keywords, HTML bolding,
 *    exact 6-digit preference, recipient-email/year/CSS-hex/expiry-phrase penalties)
 *  - Scores message relevance (VMOS sender domain, verification intent, freshness vs flow start,
 *    promo/noise suppression)
 *  - Computes canonical SHA-256 fingerprints for cross-sync duplicate suppression
 *  - Ranks multiple incoming emails to strictly choose the freshest, most trustworthy OTP
 */
object SmartMailComparator {

    private val rawNumberRegex = Regex("""(?<!\d)(\d{4,8})(?!\d)""")
    private val spacedSixRegex = Regex("""(?<!\d)(\d{3})[\s-](\d{3})(?!\d)""")
    private val htmlTagRegex = Regex("""<[^>]*>""")
    private val htmlEntityRegex = Regex("""&[a-zA-Z#0-9]+;""")
    private val hexColorRegex = Regex("""#[0-9a-fA-F]{3,8}\b""")

    private val otpKeywords = listOf(
        // Vietnamese
        "mã xác minh", "mã xác thực", "mã otp", "mã bảo mật", "mã đăng nhập", "mã code", "mã của bạn",
        // English
        "verification code", "verify code", "security code", "login code", "one-time", "passcode",
        "otp", "verify", "verification", "code is", "code:", "pin", "vmos",
        // Chinese
        "验证码", "登录验证码", "注册验证码", "安全码", "校验码",
    )

    private val trustedSenderKeywords = listOf(
        "vmoscloud", "vmos", "noreply", "no-reply", "verify", "auth", "security", "account", "service",
    )

    private val promoNoiseKeywords = listOf(
        "unsubscribe", "newsletter", "promotion", "discount", "special offer", "khuyến mãi", "hủy đăng ký",
    )

    private val expiryNoiseRegex = Regex(
        """\b(\d{1,3})\s*(?:s|sec|second|seconds|min|mins|minute|minutes|phút|giây|分钟|秒|小时|hours?)\b""",
        RegexOption.IGNORE_CASE,
    )

    fun extractBestOtp(
        subject: String,
        textBody: String = "",
        htmlBody: String = "",
        recipientEmail: String = "",
    ): OtpCandidate? {
        val strippedHtml = if (htmlBody.isNotBlank()) {
            htmlBody
                .replace(Regex("<style[^>]*>[\\s\\S]*?</style>", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("<script[^>]*>[\\s\\S]*?</script>", RegexOption.IGNORE_CASE), " ")
                .replace(htmlTagRegex, " ")
                .replace(htmlEntityRegex, " ")
                .replace(Regex("\\s+"), " ")
        } else {
            ""
        }
        val bodyText = textBody.ifBlank { strippedHtml }
        val recipientDigits = recipientEmail.filter(Char::isDigit).takeIf { it.length >= 4 }.orEmpty()

        val candidates = mutableListOf<OtpCandidate>()
        collectCandidates(
            source = subject,
            htmlBody = "",
            recipientDigits = recipientDigits,
            isSubject = true,
            out = candidates,
        )
        collectCandidates(
            source = bodyText,
            htmlBody = htmlBody,
            recipientDigits = recipientDigits,
            isSubject = false,
            out = candidates,
        )

        if (candidates.isEmpty()) return null

        // Deduplicate by code, keeping highest confidence instance
        val bestByCode = candidates
            .groupBy { it.code }
            .map { (_, list) -> list.maxByOrNull { it.confidence }!! }
            .sortedWith(
                compareByDescending<OtpCandidate> { it.confidence }
                    .thenByDescending { it.code.length == 6 }
                    .thenByDescending { it.fromSubject }
            )

        val winner = bestByCode.first()
        return winner.takeIf { it.confidence >= MIN_OTP_CONFIDENCE }
    }

    private fun collectCandidates(
        source: String,
        htmlBody: String,
        recipientDigits: String,
        isSubject: Boolean,
        out: MutableList<OtpCandidate>,
    ) {
        if (source.isBlank()) return
        val lower = source.lowercase()

        // 1. Standard 4–8 digit tokens
        for (match in rawNumberRegex.findAll(source)) {
            val code = match.groupValues[1]
            val start = match.range.first
            val end = match.range.last + 1
            val score = scoreCandidate(code, source, lower, start, end, htmlBody, recipientDigits, isSubject)
            if (score > 0) {
                out.add(OtpCandidate(code = code, confidence = score.coerceIn(0, 100), fromSubject = isSubject))
            }
        }

        // 2. Spaced / hyphenated 6-digit codes ("123 456" / "123-456")
        for (match in spacedSixRegex.findAll(source)) {
            val combined = match.groupValues[1] + match.groupValues[2]
            val start = match.range.first
            val end = match.range.last + 1
            val score = scoreCandidate(combined, source, lower, start, end, htmlBody, recipientDigits, isSubject) + 4
            if (score > 0) {
                out.add(OtpCandidate(code = combined, confidence = score.coerceIn(0, 100), fromSubject = isSubject))
            }
        }
    }

    private fun scoreCandidate(
        code: String,
        source: String,
        lowerSource: String,
        start: Int,
        end: Int,
        htmlBody: String,
        recipientDigits: String,
        isSubject: Boolean,
    ): Int {
        var score = 10

        // Exact 6-digit codes strongly favored (VMOS Cloud OTP format)
        score += when (code.length) {
            6 -> 26
            5, 4 -> 6
            else -> 2
        }

        if (isSubject) score += 16

        // Context window around the candidate (±52 chars)
        val ctxStart = max(0, start - 52)
        val ctxEnd = min(source.length, end + 52)
        val ctxLower = lowerSource.substring(ctxStart, ctxEnd)

        val keywordHits = otpKeywords.count { ctxLower.contains(it) }
        if (keywordHits > 0) {
            score += (34 + (keywordHits - 1) * 8).coerceAtMost(48)
        } else if (otpKeywords.any { lowerSource.contains(it) }) {
            score += 12
        }

        // HTML highlight / heading / bold tag check
        if (htmlBody.isNotBlank() && code.length in 4..8) {
            val escaped = Regex.escape(code)
            val looksHighlighted = runCatching {
                Regex(
                    """<(?:b|strong|h[1-3]|code|mark)[^>]*>[^<]{0,24}$escaped[^<]{0,24}</(?:b|strong|h[1-3]|code|mark)>|font-size[^<]{0,80}$escaped""",
                    RegexOption.IGNORE_CASE,
                ).containsMatchIn(htmlBody)
            }.getOrDefault(false)
            if (looksHighlighted) score += 14
        }

        // Penalties to reject noise / false positives
        if (code.length == 4) {
            val year = code.toIntOrNull()
            if (year != null && year in 1990..2035) score -= 60
        }
        if (code.all { it == code[0] }) {
            score -= 55 // e.g. 000000, 111111
        }
        if (recipientDigits.isNotEmpty() && (recipientDigits.contains(code) || code.contains(recipientDigits))) {
            score -= 65 // digits embedded in temp email address itself
        }

        // Preceded by '#' -> likely CSS hex color
        val prevChar = if (start > 0) source[start - 1] else ' '
        val nextChar = if (end < source.length) source[end] else ' '
        if (prevChar == '#' || hexColorRegex.containsMatchIn(source.substring(max(0, start - 2), min(source.length, end + 2)))) {
            score -= 70
        }
        // Embedded inside URL/port/path
        if (prevChar == '/' || prevChar == ':' || nextChar == '/' || ctxLower.contains("http://") && prevChar == '.') {
            score -= 40
        }
        // Expiry duration like "5 minutes" or "60s"
        val tightCtx = lowerSource.substring(max(0, start - 8), min(source.length, end + 12))
        if (expiryNoiseRegex.containsMatchIn(tightCtx)) {
            score -= 45
        }
        // Invoice / order / copyright noise
        if (ctxLower.contains("order #") || ctxLower.contains("invoice") || ctxLower.contains("©")) {
            score -= 35
        }

        return score
    }

    /**
     * Scores how likely an inbox message is a legitimate verification / OTP email vs noise.
     */
    fun scoreMessageRelevance(
        message: MailMessageEntity,
        referenceTimeMs: Long = 0L,
        freshGraceMs: Long = 15_000L,
    ): ScoredMailMessage {
        var score = 0
        val sender = "${message.fromName} ${message.fromAddress}".lowercase()
        val subjectLower = message.subject.lowercase()
        val combinedLower = "$subjectLower ${message.intro.lowercase()} ${message.textBody.lowercase()}"

        // Sender trust signal
        if (sender.contains("vmoscloud") || sender.contains("vmos")) {
            score += 36
        } else if (trustedSenderKeywords.any { sender.contains(it) }) {
            score += 18
        }

        // Subject / body verification intent
        if (otpKeywords.any { subjectLower.contains(it) }) {
            score += 24
        } else if (otpKeywords.any { combinedLower.contains(it) }) {
            score += 14
        }

        // OTP confidence contribution
        val otpCand = extractBestOtp(
            subject = message.subject,
            textBody = message.textBody.ifBlank { message.intro },
            htmlBody = message.htmlBody,
        )
        val otpConfidence = otpCand?.confidence ?: if (!message.extractedOtp.isNullOrBlank()) 55 else 0
        if (otpConfidence >= MIN_OTP_CONFIDENCE) {
            score += (otpConfidence * 0.35).toInt()
        }

        // Freshness check relative to Smart Auth Flow start
        val isFresh = referenceTimeMs <= 0L || message.receivedAt >= (referenceTimeMs - freshGraceMs)
        if (referenceTimeMs > 0L) {
            score += if (isFresh) 14 else -25
        }

        // Promo/noise penalty
        if (promoNoiseKeywords.any { combinedLower.contains(it) }) {
            score -= 22
        }

        return ScoredMailMessage(
            message = message,
            relevanceScore = score.coerceIn(0, 100),
            otpConfidence = otpConfidence,
            isFresh = isFresh,
        )
    }

    /**
     * Ranks inbox messages for displaying the smartest top OTP chip.
     */
    fun rankMessages(messages: List<MailMessageEntity>): List<ScoredMailMessage> {
        return messages
            .map { scoreMessageRelevance(it) }
            .sortedWith(
                compareByDescending<ScoredMailMessage> { !it.message.extractedOtp.isNullOrBlank() }
                    .thenByDescending { it.message.extractedOtp?.filter(Char::isDigit)?.length == 6 }
                    .thenByDescending { it.relevanceScore }
                    .thenByDescending { it.message.receivedAt }
            )
    }

    /**
     * High-precision selector used by Smart Auth Flow when waiting for a new VMOS 6-digit OTP.
     * Strictly rejects stale pre-flow messages and already-consumed codes.
     */
    fun selectBestOtpMessage(
        messages: List<MailMessageEntity>,
        flowStartedAtMs: Long,
        previousOtp: String?,
        graceMs: Long = 15_000L,
    ): ScoredMailMessage? {
        return messages
            .filter { msg ->
                val cleanOtp = msg.extractedOtp?.filter(Char::isDigit).orEmpty()
                cleanOtp.length == 6 &&
                    msg.receivedAt >= (flowStartedAtMs - graceMs) &&
                    cleanOtp != previousOtp
            }
            .map { scoreMessageRelevance(it, referenceTimeMs = flowStartedAtMs, freshGraceMs = graceMs) }
            .filter { it.relevanceScore >= 25 || it.otpConfidence >= MIN_OTP_CONFIDENCE }
            .sortedWith(
                compareByDescending<ScoredMailMessage> { it.isFresh }
                    .thenByDescending { it.relevanceScore }
                    .thenByDescending { it.otpConfidence }
                    .thenByDescending { it.message.receivedAt }
            )
            .firstOrNull()
    }

    /**
     * Canonical SHA-256 fingerprint for deduplicating incoming messages across retries,
     * provider differences, or synthetic message IDs (minute-bucketed timestamp).
     */
    fun messageFingerprint(
        fromAddress: String,
        subject: String,
        bodyPreview: String,
        receivedAtMs: Long,
    ): String {
        val normFrom = fromAddress.trim().lowercase()
        val normSubject = subject.trim().lowercase().replace(Regex("\\s+"), " ")
        val normBody = bodyPreview
            .replace(htmlTagRegex, " ")
            .trim()
            .lowercase()
            .replace(Regex("\\s+"), " ")
            .take(160)
        val minuteBucket = (receivedAtMs / 120_000L) // 2-minute bucket absorbs clock drift
        val raw = "$normFrom|$normSubject|$normBody|$minuteBucket"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.take(16).joinToString("") { "%02x".format(it) }
    }

    const val MIN_OTP_CONFIDENCE = 40
}
