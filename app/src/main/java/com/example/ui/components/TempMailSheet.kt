package com.example.ui.components

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import com.example.ui.theme.VaultIcons
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.data.local.BrowserTabEntity
import com.example.data.local.MailMessageEntity
import com.example.data.remote.MailDomainDto
import com.example.data.remote.ProviderHealthSnapshot
import com.example.domain.SmartMailComparator
import com.example.ui.theme.JetBrainsMono
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TempMailDrawerContent(
    activeTab: BrowserTabEntity?,
    tabs: List<BrowserTabEntity> = emptyList(),
    tabMessages: Map<String, List<MailMessageEntity>> = emptyMap(),
    messages: List<MailMessageEntity>,
    selectedMessage: MailMessageEntity?,
    availableDomains: List<MailDomainDto>,
    providerHealth: List<ProviderHealthSnapshot> = emptyList(),
    isProvisioning: Boolean,
    isSyncing: Boolean,
    errorMessage: String?,
    autoCopyOtp: Boolean,
    showCloseButton: Boolean,
    onClose: () -> Unit,
    onSelectTab: (String) -> Unit = {},
    onCopyEmail: (String) -> Unit,
    onFillEmail: (String) -> Unit,
    onFillOtp: (String) -> Unit = {},
    onCreateNewMail: (preferredDomain: String?) -> Unit,
    onRefresh: () -> Unit,
    onClearAllMessages: () -> Unit = {},
    onToggleAutoCopyOtp: (Boolean) -> Unit,
    onOpenMessage: (MailMessageEntity) -> Unit,
    onCloseMessageDetail: () -> Unit,
    onDeleteMessage: (String) -> Unit,
    onCopyOtp: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface),
    ) {
        AnimatedContent(
            targetState = selectedMessage,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "mail_pane_transition",
        ) { detail ->
            if (detail != null) {
                MessageDetailView(
                    message = detail,
                    onBack = onCloseMessageDetail,
                    onDelete = { onDeleteMessage(detail.id) },
                    onCopyOtp = onCopyOtp,
                    onFillOtp = onFillOtp,
                )
            } else {
                InboxListView(
                    activeTab = activeTab,
                    tabs = tabs,
                    tabMessages = tabMessages,
                    messages = messages,
                    availableDomains = availableDomains,
                    providerHealth = providerHealth,
                    isProvisioning = isProvisioning,
                    isSyncing = isSyncing,
                    errorMessage = errorMessage,
                    autoCopyOtp = autoCopyOtp,
                    showCloseButton = showCloseButton,
                    onClose = onClose,
                    onSelectTab = onSelectTab,
                    onCopyEmail = onCopyEmail,
                    onFillEmail = onFillEmail,
                    onFillOtp = onFillOtp,
                    onCreateNewMail = onCreateNewMail,
                    onRefresh = onRefresh,
                    onClearAllMessages = onClearAllMessages,
                    onToggleAutoCopyOtp = onToggleAutoCopyOtp,
                    onOpenMessage = onOpenMessage,
                    onCopyOtp = onCopyOtp,
                )
            }
        }
    }
}

@Composable
private fun InboxListView(
    activeTab: BrowserTabEntity?,
    tabs: List<BrowserTabEntity>,
    tabMessages: Map<String, List<MailMessageEntity>>,
    messages: List<MailMessageEntity>,
    availableDomains: List<MailDomainDto>,
    providerHealth: List<ProviderHealthSnapshot>,
    isProvisioning: Boolean,
    isSyncing: Boolean,
    errorMessage: String?,
    autoCopyOtp: Boolean,
    showCloseButton: Boolean,
    onClose: () -> Unit,
    onSelectTab: (String) -> Unit,
    onCopyEmail: (String) -> Unit,
    onFillEmail: (String) -> Unit,
    onFillOtp: (String) -> Unit,
    onCreateNewMail: (String?) -> Unit,
    onRefresh: () -> Unit,
    onClearAllMessages: () -> Unit,
    onToggleAutoCopyOtp: (Boolean) -> Unit,
    onOpenMessage: (MailMessageEntity) -> Unit,
    onCopyOtp: (String) -> Unit,
) {
    var selectedDomain by remember { mutableStateOf<String?>(null) }
    var showHealthPanel by remember { mutableStateOf(false) }
    var onlyOtpFilter by remember { mutableStateOf(false) }
    val email = activeTab?.emailAddress
    val rankedMessages = remember(messages) {
        SmartMailComparator.rankMessages(messages).map { it.message }
    }
    val otpMessages = remember(rankedMessages) {
        rankedMessages.filter { !it.extractedOtp.isNullOrBlank() }
    }
    val latestOtpMsg = otpMessages.firstOrNull()
    val displayedMessages = if (onlyOtpFilter) otpMessages else rankedMessages

    Column(modifier = Modifier.fillMaxSize()) {
        // Drawer Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.action_inbox),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = buildString {
                        append(activeTab?.label.orEmpty())
                        val provider = activeTab?.mailProvider
                        if (!provider.isNullOrBlank()) {
                            append(" • ")
                            append(provider)
                        }
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            IconButton(
                onClick = onRefresh,
                modifier = Modifier.testTag("refresh_inbox_button"),
            ) {
                if (isSyncing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.action_refresh),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (showCloseButton) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("close_inbox_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.action_cancel),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Fast per-tab mailbox switcher strip inside Inbox
        if (tabs.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                tabs.forEach { tab ->
                    val selected = tab.id == activeTab?.id
                    val tabHasOtp = tabMessages[tab.id].orEmpty().any { !it.extractedOtp.isNullOrBlank() } || !tab.lastOtp.isNullOrBlank()
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            1.dp,
                            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        ),
                        modifier = Modifier
                            .heightIn(min = 34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelectTab(tab.id) }
                            .testTag("inbox_tab_pill_${tab.id}"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            if (tabHasOtp) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.secondary),
                                )
                            }
                            Text(
                                text = tab.label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                ),
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                            if (tab.unreadCount > 0) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.error,
                                ) {
                                    Text(
                                        text = "${tab.unreadCount}",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 8.5.sp,
                                            fontWeight = FontWeight.Bold,
                                        ),
                                        color = MaterialTheme.colorScheme.onError,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 0.5.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }

        // Temp Email Identity Card
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                if (isProvisioning) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                        Text(
                            text = stringResource(R.string.mail_creating_label),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else if (email.isNullOrBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = errorMessage ?: stringResource(R.string.mail_error_retry_label),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = onRefresh,
                            modifier = Modifier.height(48.dp),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text(stringResource(R.string.action_retry))
                        }
                    }
                } else {
                    Text(
                        text = email,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = JetBrainsMono,
                            fontSize = 13.5.sp,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onCopyEmail(email) }
                            .padding(vertical = 2.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { onCopyEmail(email) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("copy_email_button"),
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(
                                imageVector = VaultIcons.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.action_copy),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        OutlinedButton(
                            onClick = { onFillEmail(email) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("sheet_fill_email_button"),
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(
                                imageVector = VaultIcons.AlternateEmail,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.action_fill_email),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    // Domain picker + Rotate email button
                    if (availableDomains.size > 1) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            availableDomains.forEach { domain ->
                                FilterChip(
                                    selected = selectedDomain == domain.domain,
                                    onClick = {
                                        selectedDomain = if (selectedDomain == domain.domain) null else domain.domain
                                    },
                                    label = {
                                        Text(
                                            text = "@${domain.domain}",
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontFamily = JetBrainsMono,
                                            ),
                                        )
                                    },
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.polling_status_format),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(
                            onClick = { onCreateNewMail(selectedDomain) },
                            modifier = Modifier.testTag("rotate_mail_button"),
                        ) {
                            Icon(
                                imageVector = VaultIcons.Autorenew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.action_new_mail))
                        }
                    }

                    if (providerHealth.isNotEmpty()) {
                        val activeProvider = activeTab?.mailProvider.orEmpty()
                        val topHealth = providerHealth.firstOrNull { it.provider == activeProvider }
                            ?: providerHealth.first()
                        Spacer(Modifier.height(4.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { showHealthPanel = !showHealthPanel }
                                .testTag("provider_health_toggle"),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(
                                            imageVector = VaultIcons.Speed,
                                            contentDescription = null,
                                            tint = if (topHealth.isAvailable) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.error
                                            },
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Text(
                                            text = buildString {
                                                append(topHealth.displayName)
                                                append(" · ")
                                                append("${topHealth.score}đ")
                                                if (topHealth.avgLatencyMs > 0L) {
                                                    append(" · ${topHealth.avgLatencyMs}ms")
                                                }
                                                if (topHealth.cooldownRemainingSec > 0L) {
                                                    append(" · nghỉ ${topHealth.cooldownRemainingSec}s")
                                                }
                                            },
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = JetBrainsMono,
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                            color = if (topHealth.isAvailable) {
                                                MaterialTheme.colorScheme.onSurface
                                            } else {
                                                MaterialTheme.colorScheme.error
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Icon(
                                        imageVector = if (showHealthPanel) VaultIcons.ExpandLess else VaultIcons.ExpandMore,
                                        contentDescription = "So sánh máy chủ mail",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }

                                if (showHealthPanel) {
                                    Spacer(Modifier.height(6.dp))
                                    providerHealth.forEach { snap ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(
                                                text = if (snap.provider == activeProvider) "● ${snap.displayName}" else snap.displayName,
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontFamily = JetBrainsMono,
                                                    fontWeight = if (snap.provider == activeProvider) FontWeight.Bold else FontWeight.Normal,
                                                ),
                                                color = if (snap.isAvailable) {
                                                    MaterialTheme.colorScheme.onSurface
                                                } else {
                                                    MaterialTheme.colorScheme.error
                                                },
                                                modifier = Modifier.weight(1f),
                                                maxLines = 1,
                                            )
                                            Text(
                                                text = buildString {
                                                    append("${snap.score}đ")
                                                    if (snap.avgLatencyMs > 0L) append(" · ${snap.avgLatencyMs}ms")
                                                    if (snap.otpDeliveredCount > 0) append(" · ${snap.otpDeliveredCount} OTP")
                                                    if (snap.cooldownRemainingSec > 0L) append(" · ${snap.cooldownRemainingSec}s")
                                                },
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontFamily = JetBrainsMono,
                                                    fontSize = 10.sp,
                                                ),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Auto-copy OTP toggle row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = VaultIcons.Password,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(R.string.auto_copy_otp_label),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Switch(
                checked = autoCopyOtp,
                onCheckedChange = onToggleAutoCopyOtp,
                modifier = Modifier.testTag("auto_copy_otp_switch"),
            )
        }

        if (!errorMessage.isNullOrBlank()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = VaultIcons.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onRefresh) {
                        Text(
                            text = stringResource(R.string.action_retry),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }
        }

        // Pinned Latest OTP Hero Banner for instant copy or 1-tap fill
        val heroOtp = latestOtpMsg?.extractedOtp
        if (!heroOtp.isNullOrBlank()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${stringResource(R.string.inbox_latest_otp_title)} · ${formatRelativeTime(latestOtpMsg.receivedAt)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 1,
                        )
                        Text(
                            text = heroOtp,
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 2.5.sp,
                                fontSize = 22.sp,
                            ),
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = { onCopyOtp(heroOtp) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .height(38.dp)
                                .testTag("hero_copy_otp_button"),
                        ) {
                            Icon(VaultIcons.ContentCopy, null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.action_copy), style = MaterialTheme.typography.labelMedium)
                        }
                        Button(
                            onClick = { onFillOtp(heroOtp) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                                contentColor = MaterialTheme.colorScheme.onSecondary,
                            ),
                            modifier = Modifier
                                .height(38.dp)
                                .testTag("hero_fill_otp_button"),
                        ) {
                            Text(stringResource(R.string.action_fill_otp_now), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }

        // Compact Filter + Clear All bar
        if (messages.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = !onlyOtpFilter,
                        onClick = { onlyOtpFilter = false },
                        label = {
                            Text(
                                text = stringResource(R.string.inbox_filter_all, messages.size),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        },
                    )
                    FilterChip(
                        selected = onlyOtpFilter,
                        onClick = { onlyOtpFilter = true },
                        label = {
                            Text(
                                text = stringResource(R.string.inbox_filter_otp, otpMessages.size),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        },
                    )
                }
                TextButton(
                    onClick = onClearAllMessages,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.testTag("clear_tab_mail_button"),
                ) {
                    Icon(
                        imageVector = VaultIcons.DeleteSweep,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.action_clear_tab_mail),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

        HorizontalDivider(
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant,
            modifier = Modifier.padding(top = 2.dp),
        )

        if (displayedMessages.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = VaultIcons.Inbox,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = if (onlyOtpFilter) "Chưa có thư nào chứa mã OTP" else stringResource(R.string.inbox_empty_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.inbox_empty_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(displayedMessages, key = { it.id }) { msg ->
                    MailMessageCard(
                        message = msg,
                        onClick = { onOpenMessage(msg) },
                        onCopyOtp = onCopyOtp,
                    )
                }
            }
        }
    }
}

@Composable
private fun MailMessageCard(
    message: MailMessageEntity,
    onClick: () -> Unit,
    onCopyOtp: (String) -> Unit,
) {
    val timeText = remember(message.receivedAt) { formatRelativeTime(message.receivedAt) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("mail_item_card"),
        shape = RoundedCornerShape(14.dp),
        color = if (!message.isRead) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (!message.isRead) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        ),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!message.isRead) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = message.fromName,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMono),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(4.dp))
            Text(
                text = message.subject,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = if (!message.isRead) FontWeight.Bold else FontWeight.Medium,
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (message.intro.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = message.intro,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (!message.extractedOtp.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onCopyOtp(message.extractedOtp) },
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.otp_badge_label),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Text(
                            text = message.extractedOtp,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.4.sp,
                            ),
                            color = MaterialTheme.colorScheme.secondary,
                        )
                        Icon(
                            imageVector = VaultIcons.ContentCopy,
                            contentDescription = stringResource(R.string.action_copy),
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MessageDetailView(
    message: MailMessageEntity,
    onBack: () -> Unit,
    onDelete: () -> Unit,
    onCopyOtp: (String) -> Unit,
    onFillOtp: (String) -> Unit = {},
) {
    var showHtml by remember(message.id) { mutableStateOf(false) }
    val hasHtml = message.htmlBody.isNotBlank()

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("message_back_button"),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.action_back),
                )
            }
            Text(
                text = message.fromName,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = onDelete,
                modifier = Modifier.testTag("delete_message_button"),
            ) {
                Icon(
                    imageVector = VaultIcons.DeleteOutline,
                    contentDescription = stringResource(R.string.action_delete_message),
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }

        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(16.dp),
        ) {
            Text(
                text = message.subject,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = VaultIcons.MarkEmailRead,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = message.fromAddress,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (!message.extractedOtp.isNullOrBlank()) {
                Spacer(Modifier.height(14.dp))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column {
                            Text(
                                text = stringResource(R.string.otp_badge_label),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            Text(
                                text = message.extractedOtp,
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontFamily = JetBrainsMono,
                                    fontSize = 26.sp,
                                    letterSpacing = 3.sp,
                                ),
                                color = MaterialTheme.colorScheme.secondary,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = { onCopyOtp(message.extractedOtp) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                modifier = Modifier.height(42.dp),
                            ) {
                                Icon(
                                    imageVector = VaultIcons.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.action_copy))
                            }
                            Button(
                                onClick = { onFillOtp(message.extractedOtp) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.secondary,
                                    contentColor = MaterialTheme.colorScheme.onSecondary,
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier.height(42.dp),
                            ) {
                                Text(stringResource(R.string.action_fill_otp_now))
                            }
                        }
                    }
                }
            }

            if (hasHtml) {
                Spacer(Modifier.height(14.dp))
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = !showHtml,
                        onClick = { showHtml = false },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    ) {
                        Text(stringResource(R.string.mail_mode_safe_text))
                    }
                    SegmentedButton(
                        selected = showHtml,
                        onClick = { showHtml = true },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    ) {
                        Text(stringResource(R.string.mail_mode_html))
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            if (showHtml && hasHtml) {
                SandboxedEmailHtmlView(
                    html = message.htmlBody,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp)),
                )
            } else {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Text(
                        text = message.textBody.ifBlank { message.intro },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp),
                    )
                }
            }
        }
    }
}

/**
 * Strictly sandboxed WebView for reading untrusted email HTML:
 * JavaScript disabled, file/content access disabled, external navigation blocked.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun SandboxedEmailHtmlView(
    html: String,
    modifier: Modifier = Modifier,
) {
    val wrappedHtml = remember(html) {
        """
        <!DOCTYPE html>
        <html>
          <head>
            <meta name="viewport" content="width=device-width, initial-scale=1.0">
            <style>
              body { font-family: -apple-system, sans-serif; padding: 12px; margin: 0; line-height: 1.5; word-break: break-word; }
              img { max-width: 100%; height: auto; }
            </style>
          </head>
          <body>$html</body>
        </html>
        """.trimIndent()
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                settings.apply {
                    javaScriptEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    domStorageEnabled = false
                    blockNetworkLoads = true
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    useWideViewPort = true
                    loadWithOverviewMode = true
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean = true
                }
            }
        },
        update = { webView ->
            webView.loadDataWithBaseURL(null, wrappedHtml, "text/html", "UTF-8", null)
        },
    )
}

private fun formatMessageTime(timestampMs: Long): String {
    val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
    return sdf.format(Date(timestampMs))
}

private fun formatRelativeTime(timestampMs: Long): String {
    val diffSec = ((System.currentTimeMillis() - timestampMs) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 45L -> "vừa xong"
        diffSec < 3600L -> "${diffSec / 60L}p trước"
        else -> formatMessageTime(timestampMs)
    }
}
