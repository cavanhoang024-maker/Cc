package com.example.browser

enum class AuthStep {
    IDLE,
    FILLING_EMAIL,
    SUBMITTING_LOGIN,
    CHECKING_CAPTCHA,
    WAITING_USER_CAPTCHA,
    RETRYING_SEND_CODE,
    WAITING_OTP_MAIL,
    FILLING_OTP,
    COMPLETED,
    FAILED,
}

enum class StepBadgeStatus {
    PENDING,
    ACTIVE,
    WAITING_USER,
    RETRYING,
    DONE,
    ERROR,
}

enum class FlowMilestone {
    EMAIL_FILLED,
    LOGIN_CLICKED,
    CAPTCHA_CHECKED,
    COUNTDOWN_ACTIVE,
    OTP_RECEIVED,
    OTP_FILLED,
}

enum class CaptchaPhase {
    NONE,
    LOADING,
    OPEN_CHALLENGE,
    PASSED,
    FAILED_SIGNATURE,
    EXPIRED,
    RATE_LIMITED,
}

enum class CaptchaSignal(val shortLabel: String) {
    VENDOR("Vendor"),
    IFRAME("Iframe"),
    SLIDER_CANVAS("Slider"),
    NEW_OVERLAY("Overlay Δ"),
    KEYWORD("Text"),
    LOADING_SPINNER("Loading"),
    COUNTDOWN_DECREASING("Countdown"),
    ERROR_TOAST("Toast lỗi"),
    EXPIRED_TEXT("Hết hạn"),
    RATE_LIMIT("Quá tải/Mạng"),
}

enum class CaptchaKind {
    NONE,
    SLIDER,
    IMAGE_GRID,
    CHECKBOX,
    ROTATE,
    TEXT_INPUT,
    UNKNOWN,
}

data class CaptchaSignalReport(
    val phase: CaptchaPhase = CaptchaPhase.NONE,
    val confidenceScore: Int = 0,
    val signals: List<CaptchaSignal> = emptyList(),
    val summary: String = "",
    val kind: CaptchaKind = CaptchaKind.NONE,
    val provider: String = "",
)

data class DomBaseline(
    val overlayCount: Int = 0,
    val errorKey: String = "",
    val countdownSeconds: Int? = null,
    val capturedAtMs: Long = 0L,
)

data class FlowLogEntry(
    val timeText: String,
    val message: String,
    val isError: Boolean = false,
)

data class AuthDomSnapshot(
    val isVmosOrigin: Boolean = false,
    val hasEmailInput: Boolean = false,
    val emailValue: String = "",
    val hasPrimaryBtn: Boolean = false,
    val primaryBtnDisabled: Boolean = false,
    val hasSendCodeLink: Boolean = false,
    val sendCodeDisabled: Boolean = false,
    val countdownSeconds: Int? = null,
    val countdownSentDetected: Boolean = false,
    val captchaVisible: Boolean = false,
    // Advanced multi-signal evidence
    val vendorCaptchaMatched: Boolean = false,
    val captchaIframeMatched: Boolean = false,
    val sliderCanvasMatched: Boolean = false,
    val highZOverlayCount: Int = 0,
    val captchaKeywordMatched: Boolean = false,
    val captchaExpiredText: String = "",
    val loadingSpinnerVisible: Boolean = false,
    val shadowRootsScanned: Int = 0,
    val captchaKind: CaptchaKind = CaptchaKind.NONE,
    val captchaProvider: String = "",
    // Error toast & OTP cells
    val visibleErrorText: String = "",
    val visibleErrorKey: String = "",
    val hasCodeCells: Boolean = false,
    val codeCellsCount: Int = 0,
    val codeCellsText: String = "",
)

data class AuthFlowState(
    val tabId: String = "",
    val isRunning: Boolean = false,
    val isExpanded: Boolean = false,
    val currentStep: AuthStep = AuthStep.IDLE,
    val milestones: Map<FlowMilestone, StepBadgeStatus> = defaultMilestones(),
    val retryCount: Int = 0,
    val maxRetries: Int = MAX_RETRIES,
    val countdownSeconds: Int? = null,
    val previousCountdownSeconds: Int? = null,
    val captchaVisible: Boolean = false,
    val captchaReport: CaptchaSignalReport = CaptchaSignalReport(),
    val baseline: DomBaseline? = null,
    val challengeOpenedAtMs: Long = 0L,
    val captchaLostAtMs: Long = 0L,
    val queuedAtMs: Long = 0L,
    val isPriorityReopen: Boolean = false,
    val pendingPassTransitionAtMs: Long = 0L,
    val consecutiveOpenTicks: Int = 0,
    val reopenCount: Int = 0,
    val maxReopens: Int = MAX_REOPENS,
    val lastSendCodeClickedAtMs: Long = 0L,
    val recentLogs: List<FlowLogEntry> = emptyList(),
    val lastErrorText: String? = null,
    val lastSeenErrorKey: String? = null,
    val flowStartedAtMs: Long = 0L,
    val didClickLoginOnce: Boolean = false,
    val didClickSendCodeOnce: Boolean = false,
    val didTriggerRetryAtMs: Long = 0L,
    val detectedOtp: String? = null,
    val filledOtpText: String? = null,
    val statusDetail: String = "",
    val showHud: Boolean = false,
    val cooldownUntilMs: Long = 0L,
) {
    companion object {
        const val MAX_RETRIES = 3
        const val MAX_REOPENS = 3

        fun defaultMilestones(): Map<FlowMilestone, StepBadgeStatus> = mapOf(
            FlowMilestone.EMAIL_FILLED to StepBadgeStatus.PENDING,
            FlowMilestone.LOGIN_CLICKED to StepBadgeStatus.PENDING,
            FlowMilestone.CAPTCHA_CHECKED to StepBadgeStatus.PENDING,
            FlowMilestone.COUNTDOWN_ACTIVE to StepBadgeStatus.PENDING,
            FlowMilestone.OTP_RECEIVED to StepBadgeStatus.PENDING,
            FlowMilestone.OTP_FILLED to StepBadgeStatus.PENDING,
        )
    }
}

/**
 * Multi-language matcher for CAPTCHA / signature verification failure alert messages
 * and expiry notices emitted by Element Plus (.el-message--error) or captcha widgets.
 */
object VerificationErrorMatcher {
    private val failureKeywords = listOf(
        // Vietnamese
        "kiểm tra chữ ký thất bại",
        "chữ ký thất bại",
        "xác minh thất bại",
        "xác thực thất bại",
        "lỗi xác minh",
        "lỗi chữ ký",
        "mã xác minh thất bại",
        "xác minh lại",
        "captcha",
        // English
        "signature verification failed",
        "signature check failed",
        "signature failed",
        "invalid signature",
        "verification failed",
        "verify failed",
        "human verification",
        "security check failed",
        "please verify again",
        "try again",
        // Chinese
        "签名校验失败",
        "签名验证失败",
        "验证失败",
        "校验失败",
        "人机验证失败",
        "请重新验证",
        "滑块",
    )

    private val expiredKeywords = listOf(
        "hết hạn",
        "quá thời gian",
        "quá hạn",
        "expired",
        "timeout",
        "timed out",
        "refresh captcha",
        "已过期",
        "验证超时",
        "请刷新",
    )

    private val networkRateLimitKeywords = listOf(
        // Vietnamese
        "mạng bất thường",
        "mang bat thuong",
        "lỗi mạng",
        "kết nối bất thường",
        "thao tác quá thường xuyên",
        "thao tác quá nhanh",
        "quá nhiều yêu cầu",
        "gửi quá nhiều",
        "hệ thống bận",
        "vui lòng thử lại sau",
        "thử lại sau ít phút",
        "giới hạn tần suất",
        // English
        "abnormal network",
        "network error",
        "network异常",
        "too many requests",
        "too frequent",
        "rate limit",
        "system busy",
        "server busy",
        "please try again later",
        "frequently",
        // Chinese
        "网络异常",
        "操作过于频繁",
        "请求过于频繁",
        "系统繁忙",
        "请稍后再试",
        "发送过于频繁",
    )

    fun isNetworkOrRateLimitError(errorText: String): Boolean {
        val normalized = errorText.trim().lowercase()
        if (normalized.isEmpty()) return false
        return networkRateLimitKeywords.any { normalized.contains(it) }
    }

    fun isVerificationFailure(errorText: String): Boolean {
        val normalized = errorText.trim().lowercase()
        if (normalized.isEmpty()) return false
        return failureKeywords.any { normalized.contains(it) }
    }

    fun isExpiredNotice(text: String): Boolean {
        val normalized = text.trim().lowercase()
        if (normalized.isEmpty()) return false
        return expiredKeywords.any { normalized.contains(it) }
    }
}
