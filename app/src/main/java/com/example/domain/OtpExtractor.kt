package com.example.domain

/**
 * High-precision OTP extractor backed by [SmartMailComparator].
 * Evaluates all numeric candidates in context (VN/EN/CN keywords, HTML highlight tags,
 * exact 6-digit preference, recipient-email/year/CSS-hex/expiry-phrase penalties).
 */
object OtpExtractor {

    fun extractOtp(
        subject: String,
        textBody: String = "",
        htmlBody: String = "",
        recipientEmail: String = "",
    ): String? = SmartMailComparator.extractBestOtp(
        subject = subject,
        textBody = textBody,
        htmlBody = htmlBody,
        recipientEmail = recipientEmail,
    )?.code

    fun extractWithConfidence(
        subject: String,
        textBody: String = "",
        htmlBody: String = "",
        recipientEmail: String = "",
    ): OtpCandidate? = SmartMailComparator.extractBestOtp(
        subject = subject,
        textBody = textBody,
        htmlBody = htmlBody,
        recipientEmail = recipientEmail,
    )
}
