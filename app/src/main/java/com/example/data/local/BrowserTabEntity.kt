package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "browser_tabs")
data class BrowserTabEntity(
    @PrimaryKey val id: String,
    val label: String,
    val profileName: String,
    val emailAddress: String? = null,
    val emailPassword: String? = null,
    val mailToken: String? = null,
    val mailAccountId: String? = null,
    val mailProvider: String = "mail.tm",
    val unreadCount: Int = 0,
    val lastKnownUrl: String = HOME_URL,
    val isDesktopMode: Boolean = false,
    val isCompleted: Boolean = false,
    val completedAt: Long? = null,
    val isHidden: Boolean = false,
    val isPinned: Boolean = false,
    val groupTag: String = "",
    val lastWipedAt: Long? = null,
    val viewportPreset: String = VIEWPORT_MOBILE,
    val lastOtp: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val lastActiveAt: Long = System.currentTimeMillis(),
) {
    companion object {
        const val HOME_URL = "https://cloud.vmoscloud.com/new-user-benefits"
        const val VIEWPORT_MOBILE = "MOBILE"
        const val VIEWPORT_TABLET = "TABLET"
        const val VIEWPORT_DESKTOP = "DESKTOP"
    }
}
