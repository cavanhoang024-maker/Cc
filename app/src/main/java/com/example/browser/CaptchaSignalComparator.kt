package com.example.browser

/**
 * Multi-signal, baseline-diffing CAPTCHA state comparator.
 * Compares live DOM snapshots (including Shadow DOM, iframes, slider/canvas layers,
 * high-z-index overlays, countdown trends, and visible alert toasts) against a pre-action
 * baseline to distinguish real challenges from loading spinners or unrelated site popups.
 */
object CaptchaSignalComparator {

    private const val CHALLENGE_TIMEOUT_MS = 120_000L

    fun evaluate(
        snapshot: AuthDomSnapshot,
        baseline: DomBaseline?,
        previousCountdownSeconds: Int?,
        lastSeenErrorKey: String?,
        challengeOpenedAtMs: Long,
        nowMs: Long,
    ): CaptchaSignalReport {
        val signals = mutableListOf<CaptchaSignal>()
        val secs = snapshot.countdownSeconds
        val countdownIsDecreasing = secs != null &&
            (previousCountdownSeconds == null || secs <= previousCountdownSeconds)

        // 1. Highest priority: Countdown active (1..60s) proves CAPTCHA passed & code was sent
        if ((secs != null && secs in 1..60 && countdownIsDecreasing) ||
            (snapshot.countdownSentDetected && snapshot.sendCodeDisabled)
        ) {
            signals.add(CaptchaSignal.COUNTDOWN_DECREASING)
            val summary = if (secs != null) {
                "Đếm ngược hợp lệ ${secs}s — xác minh đã thông qua"
            } else {
                "Đã gửi mã xác minh — xác minh đã thông qua"
            }
            return CaptchaSignalReport(
                phase = CaptchaPhase.PASSED,
                confidenceScore = 100,
                signals = signals,
                summary = summary,
                kind = CaptchaKind.NONE,
                provider = snapshot.captchaProvider,
            )
        }

        // 2. New visible network / rate-limit error toast (e.g. "mạng bất thường, vui lòng thử lại")
        val isNewError = snapshot.visibleErrorText.isNotBlank() &&
            snapshot.visibleErrorKey != lastSeenErrorKey &&
            snapshot.visibleErrorKey != baseline?.errorKey
        if (isNewError && VerificationErrorMatcher.isNetworkOrRateLimitError(snapshot.visibleErrorText)) {
            signals.add(CaptchaSignal.RATE_LIMIT)
            return CaptchaSignalReport(
                phase = CaptchaPhase.RATE_LIMITED,
                confidenceScore = 98,
                signals = signals,
                summary = "Mạng bất thường / giới hạn: ${snapshot.visibleErrorText.take(40)}",
                kind = snapshot.captchaKind,
                provider = snapshot.captchaProvider,
            )
        }
        if (isNewError && VerificationErrorMatcher.isVerificationFailure(snapshot.visibleErrorText)) {
            signals.add(CaptchaSignal.ERROR_TOAST)
            return CaptchaSignalReport(
                phase = CaptchaPhase.FAILED_SIGNATURE,
                confidenceScore = 96,
                signals = signals,
                summary = "Lỗi xác minh: ${snapshot.visibleErrorText.take(44)}",
                kind = snapshot.captchaKind,
                provider = snapshot.captchaProvider,
            )
        }

        // 3. Explicit expired notice or challenge open beyond safe timeout
        val hasExpiredText = snapshot.captchaExpiredText.isNotBlank() &&
            VerificationErrorMatcher.isExpiredNotice(snapshot.captchaExpiredText)
        val openTimedOut = challengeOpenedAtMs > 0L && (nowMs - challengeOpenedAtMs) > CHALLENGE_TIMEOUT_MS
        if (hasExpiredText || openTimedOut) {
            signals.add(CaptchaSignal.EXPIRED_TEXT)
            return CaptchaSignalReport(
                phase = CaptchaPhase.EXPIRED,
                confidenceScore = if (hasExpiredText) 90 else 80,
                signals = signals,
                summary = if (hasExpiredText) {
                    "CAPTCHA đã hết hạn — cần gửi lại"
                } else {
                    "Khung CAPTCHA quá 120s chưa hoàn tất"
                },
                kind = snapshot.captchaKind,
                provider = snapshot.captchaProvider,
            )
        }

        // 4. Weighted multi-signal evidence score for active interactive challenge
        var score = 0
        if (snapshot.vendorCaptchaMatched) {
            score += 45
            signals.add(CaptchaSignal.VENDOR)
        }
        if (snapshot.captchaIframeMatched) {
            score += 35
            signals.add(CaptchaSignal.IFRAME)
        }
        if (snapshot.sliderCanvasMatched) {
            score += 30
            signals.add(CaptchaSignal.SLIDER_CANVAS)
        }
        val overlayDelta = if (baseline != null) {
            (snapshot.highZOverlayCount - baseline.overlayCount).coerceAtLeast(0)
        } else {
            if (snapshot.highZOverlayCount > 0) 1 else 0
        }
        if (overlayDelta > 0) {
            score += 25
            signals.add(CaptchaSignal.NEW_OVERLAY)
        }
        if (snapshot.captchaKeywordMatched) {
            score += 20
            signals.add(CaptchaSignal.KEYWORD)
        }

        val clamped = score.coerceIn(0, 100)

        // Confirmed open challenge threshold: >=55 overall, OR >=40 when backed by a new overlay delta
        if (clamped >= 55 || (clamped >= 40 && overlayDelta > 0)) {
            val resolvedKind = if (snapshot.captchaKind != CaptchaKind.NONE) {
                snapshot.captchaKind
            } else if (snapshot.sliderCanvasMatched) {
                CaptchaKind.SLIDER
            } else {
                CaptchaKind.UNKNOWN
            }
            val providerSuffix = if (snapshot.captchaProvider.isNotBlank()) {
                " (${snapshot.captchaProvider})"
            } else {
                ""
            }
            return CaptchaSignalReport(
                phase = CaptchaPhase.OPEN_CHALLENGE,
                confidenceScore = clamped,
                signals = signals,
                summary = "Phát hiện CAPTCHA$providerSuffix · $clamped%",
                kind = resolvedKind,
                provider = snapshot.captchaProvider,
            )
        }

        // 5. Loading / transitional state (spinner or weak early overlay delta)
        if (snapshot.loadingSpinnerVisible || overlayDelta > 0 || clamped in 20..54) {
            if (snapshot.loadingSpinnerVisible) {
                signals.add(CaptchaSignal.LOADING_SPINNER)
            }
            return CaptchaSignalReport(
                phase = CaptchaPhase.LOADING,
                confidenceScore = clamped.coerceAtLeast(25),
                signals = signals,
                summary = "Đang tải khung xác minh… ($clamped%)",
                kind = snapshot.captchaKind,
                provider = snapshot.captchaProvider,
            )
        }

        return CaptchaSignalReport(
            phase = CaptchaPhase.NONE,
            confidenceScore = 0,
            signals = emptyList(),
            summary = "Chưa có CAPTCHA trên trang",
            kind = CaptchaKind.NONE,
            provider = "",
        )
    }

    /**
     * Progressive retry backoff: 1.5s -> 3.0s -> 4.5s
     */
    fun retryBackoffMs(retryCount: Int): Long {
        return when (retryCount.coerceAtLeast(1)) {
            1 -> 1_500L
            2 -> 3_000L
            else -> 4_500L
        }
    }

    /**
     * Smart cooldown backoff when VMOS returns transient network/rate-limit alerts:
     * 8s -> 16s -> 28s
     */
    fun rateLimitBackoffMs(retryCount: Int): Long {
        return when (retryCount.coerceAtLeast(1)) {
            1 -> 8_000L
            2 -> 16_000L
            else -> 28_000L
        }
    }
}
