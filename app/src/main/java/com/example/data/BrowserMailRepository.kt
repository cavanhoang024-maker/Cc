package com.example.data

import android.content.Context
import android.content.SharedPreferences
import com.example.data.local.BrowserDao
import com.example.data.local.BrowserTabEntity
import com.example.data.local.MailMessageEntity
import com.example.data.remote.MailDomainDto
import com.example.data.remote.ProviderHealthSnapshot
import com.example.data.remote.RemoteFetchResult
import com.example.data.remote.TempMailService
import com.example.domain.OtpExtractor
import com.example.domain.SmartMailComparator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

sealed interface SyncResult {
    data class Success(val newlyFoundOtp: String?, val newMessagesCount: Int) : SyncResult
    data class Error(val message: String) : SyncResult
}

class BrowserMailRepository(
    context: Context,
    private val dao: BrowserDao,
    private val mailService: TempMailService,
) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val secureRandom = SecureRandom()
    private val provisionMutex = Mutex()

    val tabsFlow: Flow<List<BrowserTabEntity>> = dao.observeAllTabs()

    val allMessagesFlow: Flow<List<MailMessageEntity>> = dao.observeAllMessages()

    fun observeMessages(tabId: String): Flow<List<MailMessageEntity>> =
        dao.observeMessagesForTab(tabId)

    fun isAutoCopyOtpEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_COPY_OTP, true)

    fun setAutoCopyOtpEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_COPY_OTP, enabled).apply()
    }

    fun getMaxConcurrentFlows(): Int = prefs.getInt(KEY_MAX_CONCURRENT, 2).coerceIn(1, 20)

    fun setMaxConcurrentFlows(limit: Int) {
        prefs.edit().putInt(KEY_MAX_CONCURRENT, limit.coerceIn(1, 20)).apply()
    }

    fun getFlowPollIntervalMs(): Long =
        prefs.getLong(KEY_FLOW_POLL_INTERVAL_MS, 750L).coerceIn(400L, 3000L)

    fun setFlowPollIntervalMs(intervalMs: Long) {
        prefs.edit().putLong(KEY_FLOW_POLL_INTERVAL_MS, intervalMs.coerceIn(400L, 3000L)).apply()
    }

    fun isAutoStartOnHideEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_START_ON_HIDE, true)

    fun setAutoStartOnHideEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_START_ON_HIDE, enabled).apply()
    }

    fun isAutoPopupCaptchaFromHiddenEnabled(): Boolean =
        prefs.getBoolean(KEY_AUTO_POPUP_CAPTCHA_HIDDEN, true)

    fun setAutoPopupCaptchaFromHiddenEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_POPUP_CAPTCHA_HIDDEN, enabled).apply()
    }

    fun getMinSubmitGapMs(): Long =
        prefs.getLong(KEY_MIN_SUBMIT_GAP_MS, 3_500L).coerceIn(1_000L, 15_000L)

    fun setMinSubmitGapMs(gapMs: Long) {
        prefs.edit().putLong(KEY_MIN_SUBMIT_GAP_MS, gapMs.coerceIn(1_000L, 15_000L)).apply()
    }

    fun isNotificationsEnabled(): Boolean = prefs.getBoolean(KEY_NOTIFICATIONS_ENABLED, true)

    fun setNotificationsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_NOTIFICATIONS_ENABLED, enabled).apply()
    }

    fun isCompactMultiTabEnabled(): Boolean = prefs.getBoolean(KEY_COMPACT_MULTI_TAB, true)

    fun setCompactMultiTabEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_COMPACT_MULTI_TAB, enabled).apply()
    }

    suspend fun getAllTabsOnce(): List<BrowserTabEntity> = dao.getAllTabsOnce()

    suspend fun getTabById(tabId: String): BrowserTabEntity? = dao.getTabById(tabId)

    suspend fun createInitialTabIfNeeded(): BrowserTabEntity = withContext(Dispatchers.IO) {
        val existing = dao.getAllTabsOnce()
        if (existing.isNotEmpty()) return@withContext existing.first()
        createNewTab(displayIndex = 1)
    }

    suspend fun createNewTab(displayIndex: Int? = null, customLabel: String? = null): BrowserTabEntity =
        withContext(Dispatchers.IO) {
            val id = UUID.randomUUID().toString()
            val index = displayIndex ?: (dao.getAllTabsOnce().size + 1)
            val profileName = "vmos_tab_${id.replace("-", "").take(16)}"
            val now = System.currentTimeMillis()
            val label = customLabel?.trim()?.takeIf { it.isNotEmpty() } ?: "Tài khoản #$index"
            val entity = BrowserTabEntity(
                id = id,
                label = label,
                profileName = profileName,
                lastKnownUrl = BrowserTabEntity.HOME_URL,
                createdAt = now,
                lastActiveAt = now,
            )
            dao.upsertTab(entity)
            entity
        }

    suspend fun createBatchTabs(count: Int, prefix: String): List<BrowserTabEntity> =
        withContext(Dispatchers.IO) {
            val safeCount = count.coerceIn(1, 10)
            val cleanPrefix = prefix.trim().take(24).ifEmpty { "Tài khoản" }
            val startIndex = dao.getAllTabsOnce().size + 1
            val created = mutableListOf<BrowserTabEntity>()
            for (i in 0 until safeCount) {
                val num = startIndex + i
                val id = UUID.randomUUID().toString()
                val profileName = "vmos_tab_${id.replace("-", "").take(16)}"
                val now = System.currentTimeMillis() + i
                val entity = BrowserTabEntity(
                    id = id,
                    label = "$cleanPrefix #$num",
                    profileName = profileName,
                    lastKnownUrl = BrowserTabEntity.HOME_URL,
                    createdAt = now,
                    lastActiveAt = now,
                )
                dao.upsertTab(entity)
                created.add(entity)
            }
            created
        }

    suspend fun markTabOtpCompleted(tabId: String, otp: String) = withContext(Dispatchers.IO) {
        dao.markTabOtpCompleted(tabId, System.currentTimeMillis(), otp)
    }

    suspend fun toggleTabCompleted(tabId: String, isCompleted: Boolean) = withContext(Dispatchers.IO) {
        dao.setTabCompleted(
            tabId = tabId,
            isCompleted = isCompleted,
            completedAt = if (isCompleted) System.currentTimeMillis() else null,
        )
    }

    suspend fun renameTab(tabId: String, newLabel: String) = withContext(Dispatchers.IO) {
        val trimmed = newLabel.trim().take(36)
        if (trimmed.isNotEmpty()) {
            dao.renameTab(tabId, trimmed)
        }
    }

    suspend fun updateTabUrl(tabId: String, url: String) = withContext(Dispatchers.IO) {
        dao.updateTabUrl(tabId, url)
    }

    suspend fun setDesktopMode(tabId: String, enabled: Boolean) = withContext(Dispatchers.IO) {
        dao.updateDesktopMode(tabId, enabled)
    }

    suspend fun setViewportPreset(tabId: String, preset: String) = withContext(Dispatchers.IO) {
        val safePreset = when (preset) {
            BrowserTabEntity.VIEWPORT_TABLET,
            BrowserTabEntity.VIEWPORT_DESKTOP -> preset
            else -> BrowserTabEntity.VIEWPORT_MOBILE
        }
        dao.updateViewportPreset(tabId, safePreset, isDesktop = safePreset == BrowserTabEntity.VIEWPORT_DESKTOP)
    }

    suspend fun setTabPinned(tabId: String, isPinned: Boolean) = withContext(Dispatchers.IO) {
        dao.setTabPinned(tabId, isPinned)
    }

    suspend fun setTabGroup(tabId: String, groupTag: String) = withContext(Dispatchers.IO) {
        dao.setTabGroup(tabId, groupTag.trim().take(18))
    }

    suspend fun markTabWiped(tabId: String) = withContext(Dispatchers.IO) {
        dao.markTabWiped(tabId, System.currentTimeMillis())
    }

    suspend fun setTabHidden(tabId: String, isHidden: Boolean) = withContext(Dispatchers.IO) {
        dao.setTabHidden(tabId, isHidden)
    }

    suspend fun hideCompletedTabs(): Int = withContext(Dispatchers.IO) {
        dao.hideCompletedTabs()
    }

    suspend fun unhideAllTabs() = withContext(Dispatchers.IO) {
        dao.unhideAllTabs()
    }

    suspend fun resetTabWebOnly(tabId: String) = withContext(Dispatchers.IO) {
        dao.resetTabWebMetadata(tabId, BrowserTabEntity.HOME_URL)
    }

    suspend fun touchTab(tabId: String) = withContext(Dispatchers.IO) {
        dao.touchTab(tabId)
    }

    suspend fun deleteTab(tabId: String) = withContext(Dispatchers.IO) {
        val tab = dao.getTabById(tabId)
        if (tab != null && !tab.mailToken.isNullOrBlank() && !tab.mailAccountId.isNullOrBlank()) {
            mailService.deleteAccount(tab.mailProvider, tab.mailToken, tab.mailAccountId)
        }
        dao.deleteTabById(tabId)
    }

    suspend fun resetTabDataAndMail(
        tabId: String,
        preferredDomain: String? = null,
    ): Result<BrowserTabEntity> = withContext(Dispatchers.IO) {
        dao.getTabById(tabId)
            ?: return@withContext Result.failure(IllegalStateException("Không tìm thấy tab"))
        dao.deleteMessagesForTab(tabId)
        dao.resetTabWebMetadata(tabId, BrowserTabEntity.HOME_URL)
        provisionMailAccount(tabId, preferredDomain, forceRotate = true)
    }

    fun getProviderHealthSnapshots(): List<ProviderHealthSnapshot> =
        mailService.getProviderHealthSnapshots()

    suspend fun fetchActiveDomains(preferredProvider: String? = null): Result<List<MailDomainDto>> =
        withContext(Dispatchers.IO) {
            runCatching { mailService.fetchDomains(preferredProvider) }
        }

    suspend fun provisionMailAccount(
        tabId: String,
        preferredDomain: String? = null,
        forceRotate: Boolean = false,
    ): Result<BrowserTabEntity> = withContext(Dispatchers.IO) {
        provisionMutex.withLock {
            val tab = dao.getTabById(tabId)
                ?: return@withLock Result.failure(IllegalStateException("Tab không tồn tại"))

            // Skip redundant provisioning only if this tab already has an active non-legacy mailbox
            if (!forceRotate &&
                !TempMailService.isLegacyProvider(tab.mailProvider) &&
                !tab.emailAddress.isNullOrBlank() &&
                !tab.mailToken.isNullOrBlank()
            ) {
                return@withLock Result.success(tab)
            }

            val username = generateRandomUsername()
            val password = generateRandomPassword()
            val result = mailService.provisionMailbox(
                username = username,
                password = password,
                preferredDomain = preferredDomain,
            )

            result.map { provisioned ->
                dao.deleteMessagesForTab(tabId)
                val updated = tab.copy(
                    emailAddress = provisioned.address,
                    emailPassword = provisioned.password,
                    mailToken = provisioned.token,
                    mailAccountId = provisioned.accountId,
                    mailProvider = provisioned.provider,
                    unreadCount = 0,
                )
                dao.upsertTab(updated)
                updated
            }
        }
    }

    suspend fun syncMessages(tabId: String): SyncResult = withContext(Dispatchers.IO) {
        val tab = dao.getTabById(tabId) ?: return@withContext SyncResult.Error("Tab không tồn tại")
        var token = tab.mailToken
        val provider = tab.mailProvider

        // Never contact forbidden legacy providers; force reprovision immediately
        if (token.isNullOrBlank() || TempMailService.isLegacyProvider(provider)) {
            val provisioned = provisionMailAccount(tabId, forceRotate = TempMailService.isLegacyProvider(provider))
            return@withContext if (provisioned.isSuccess) {
                SyncResult.Success(newlyFoundOtp = null, newMessagesCount = 0)
            } else {
                SyncResult.Error(
                    provisioned.exceptionOrNull()?.message ?: "Không kết nối được dịch vụ email tạm"
                )
            }
        }

        val existingList = dao.getMessagesForTabOnce(tabId)
        val existingIds = existingList.associateBy { it.id }
        val existingByFingerprint = existingList.associateBy {
            SmartMailComparator.messageFingerprint(
                fromAddress = it.fromAddress,
                subject = it.subject,
                bodyPreview = it.textBody.ifBlank { it.intro },
                receivedAtMs = it.receivedAt,
            )
        }

        val firstAttempt = mailService.fetchMessages(provider, token)
        val finalResult = if (firstAttempt is RemoteFetchResult.Unauthorized) {
            if (!tab.emailAddress.isNullOrBlank() && !tab.emailPassword.isNullOrBlank() &&
                (provider == TempMailService.PROVIDER_MAIL_TM || provider == TempMailService.PROVIDER_MAIL_GW)
            ) {
                // Keep exact same mailbox & incoming OTP by silently refreshing JWT token
                val refreshed = mailService.refreshToken(provider, tab.emailAddress, tab.emailPassword)
                if (refreshed != null) {
                    token = refreshed
                    dao.upsertTab(tab.copy(mailToken = refreshed))
                    mailService.fetchMessages(provider, refreshed)
                } else {
                    firstAttempt
                }
            } else {
                val reprovisioned = provisionMailAccount(tabId, forceRotate = true)
                if (reprovisioned.isSuccess) {
                    return@withContext SyncResult.Success(newlyFoundOtp = null, newMessagesCount = 0)
                }
                firstAttempt
            }
        } else {
            firstAttempt
        }

        val remoteItems = when (finalResult) {
            is RemoteFetchResult.Ok -> finalResult.value.filter { !it.isDeleted }
            is RemoteFetchResult.Unauthorized -> {
                return@withContext SyncResult.Error("Phiên hộp thư hết hạn. Nhấn đổi mail mới.")
            }
            is RemoteFetchResult.Failure -> {
                return@withContext SyncResult.Error(finalResult.message)
            }
        }

        var newlyFoundOtp: String? = null
        var newCount = 0
        val toSave = mutableListOf<MailMessageEntity>()
        val recipientEmail = tab.emailAddress.orEmpty()

        for (summary in remoteItems) {
            val localId = toLocalMessageId(tabId, summary.id)
            val receivedMs = summary.createdAtEpochMs ?: parseIsoTimestamp(summary.createdAtRaw)
            val fingerprint = SmartMailComparator.messageFingerprint(
                fromAddress = summary.fromAddress,
                subject = summary.subject,
                bodyPreview = summary.inlineText ?: summary.intro,
                receivedAtMs = receivedMs,
            )
            val existing = existingIds[localId]
                ?: existingIds[summary.id]
                ?: existingByFingerprint[fingerprint]
            if (existing != null && existing.hasFullBody) {
                toSave.add(existing.copy(isRead = existing.isRead || summary.seen))
                continue
            }

            newCount += if (existing == null) 1 else 0

            val hasInlineBody = summary.inlineText != null || summary.inlineHtml != null
            val detail = if (hasInlineBody) {
                null
            } else {
                mailService.fetchMessageDetail(provider, token, summary.id)
            }
            val textBody = if (hasInlineBody) summary.inlineText.orEmpty() else detail?.text.orEmpty()
            val htmlBody = if (hasInlineBody) summary.inlineHtml.orEmpty() else detail?.html.orEmpty()
            val otp = OtpExtractor.extractOtp(
                subject = summary.subject,
                textBody = textBody.ifBlank { summary.intro },
                htmlBody = htmlBody,
                recipientEmail = recipientEmail,
            )

            if ((existing == null || existing.extractedOtp.isNullOrBlank()) &&
                otp != null &&
                newlyFoundOtp == null &&
                !summary.seen
            ) {
                newlyFoundOtp = otp
                mailService.recordOtpDelivered(provider)
            }

            toSave.add(
                MailMessageEntity(
                    id = existing?.id ?: localId,
                    tabId = tabId,
                    fromName = summary.fromName,
                    fromAddress = summary.fromAddress,
                    subject = summary.subject.ifBlank { "(Không có tiêu đề)" },
                    intro = summary.intro.ifBlank { textBody.take(140) },
                    textBody = textBody.ifBlank { summary.intro },
                    htmlBody = htmlBody,
                    extractedOtp = otp,
                    isRead = existing?.isRead == true || summary.seen,
                    hasFullBody = hasInlineBody || detail != null,
                    receivedAt = receivedMs,
                )
            )
        }

        if (toSave.isNotEmpty()) {
            dao.upsertMessages(toSave)
        }
        dao.recalculateUnreadCount(tabId)
        SyncResult.Success(newlyFoundOtp = newlyFoundOtp, newMessagesCount = newCount)
    }

    suspend fun loadMessageDetailAndMarkRead(tabId: String, messageId: String): MailMessageEntity? =
        withContext(Dispatchers.IO) {
            val tab = dao.getTabById(tabId) ?: return@withContext null
            val existing = dao.getMessageById(messageId) ?: return@withContext null
            val token = tab.mailToken
            val provider = tab.mailProvider

            val remoteId = toRemoteMessageId(tabId, messageId)
            var updated = existing
            if (!existing.hasFullBody && !token.isNullOrBlank() && !TempMailService.isLegacyProvider(provider)) {
                val detail = mailService.fetchMessageDetail(provider, token, remoteId)
                if (detail != null) {
                    val textBody = detail.text.ifBlank { existing.intro }
                    val htmlBody = detail.html
                    val otp = OtpExtractor.extractOtp(existing.subject, textBody, htmlBody)
                    updated = existing.copy(
                        textBody = textBody,
                        htmlBody = htmlBody,
                        extractedOtp = otp ?: existing.extractedOtp,
                        hasFullBody = true,
                    )
                }
            }

            if (!updated.isRead) {
                updated = updated.copy(isRead = true)
                if (!token.isNullOrBlank()) {
                    mailService.markMessageSeen(provider, token, remoteId)
                }
            }

            dao.upsertMessage(updated)
            dao.recalculateUnreadCount(tabId)
            updated
        }

    suspend fun deleteMessage(tabId: String, messageId: String) = withContext(Dispatchers.IO) {
        val tab = dao.getTabById(tabId)
        if (tab != null && !tab.mailToken.isNullOrBlank()) {
            val remoteId = toRemoteMessageId(tabId, messageId)
            mailService.deleteMessage(tab.mailProvider, tab.mailToken, remoteId)
        }
        dao.deleteMessageById(messageId)
        dao.recalculateUnreadCount(tabId)
    }

    suspend fun clearMessagesForTab(tabId: String) = withContext(Dispatchers.IO) {
        dao.deleteMessagesForTab(tabId)
        dao.recalculateUnreadCount(tabId)
    }

    private fun toLocalMessageId(tabId: String, remoteId: String): String = "${tabId}::$remoteId"

    private fun toRemoteMessageId(tabId: String, localId: String): String =
        localId.removePrefix("${tabId}::")

    private fun generateRandomUsername(): String {
        val chars = "abcdefghijklmnopqrstuvwxyz0123456789"
        val suffix = buildString {
            repeat(6) { append(chars[secureRandom.nextInt(chars.length)]) }
        }
        val prefixes = arrayOf("vmos", "vault", "cloud", "user", "acct", "mail")
        val prefix = prefixes[secureRandom.nextInt(prefixes.size)]
        return "$prefix$suffix${10 + secureRandom.nextInt(89)}"
    }

    private fun generateRandomPassword(): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789"
        return buildString {
            repeat(18) { append(chars[secureRandom.nextInt(chars.length)]) }
        }
    }

    private fun parseIsoTimestamp(raw: String): Long {
        if (raw.isBlank()) return System.currentTimeMillis()
        val formats = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss+00:00",
        )
        for (pattern in formats) {
            runCatching {
                val sdf = SimpleDateFormat(pattern, Locale.US)
                sdf.timeZone = TimeZone.getTimeZone("UTC")
                return sdf.parse(raw)?.time ?: System.currentTimeMillis()
            }
        }
        return System.currentTimeMillis()
    }

    companion object {
        private const val PREFS_NAME = "vmos_vault_prefs"
        private const val KEY_AUTO_COPY_OTP = "auto_copy_otp"
        private const val KEY_MAX_CONCURRENT = "max_concurrent_flows"
        private const val KEY_FLOW_POLL_INTERVAL_MS = "flow_poll_interval_ms"
        private const val KEY_AUTO_START_ON_HIDE = "auto_start_on_hide"
        private const val KEY_AUTO_POPUP_CAPTCHA_HIDDEN = "auto_popup_captcha_hidden"
        private const val KEY_MIN_SUBMIT_GAP_MS = "min_submit_gap_ms"
        private const val KEY_NOTIFICATIONS_ENABLED = "notifications_enabled"
        private const val KEY_COMPACT_MULTI_TAB = "compact_multi_tab_mode"
    }
}
