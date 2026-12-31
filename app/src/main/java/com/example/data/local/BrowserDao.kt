package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BrowserDao {

    @Query("SELECT * FROM browser_tabs ORDER BY isPinned DESC, createdAt ASC")
    fun observeAllTabs(): Flow<List<BrowserTabEntity>>

    @Query("SELECT * FROM browser_tabs ORDER BY isPinned DESC, createdAt ASC")
    suspend fun getAllTabsOnce(): List<BrowserTabEntity>

    @Query("SELECT * FROM browser_tabs WHERE id = :tabId LIMIT 1")
    suspend fun getTabById(tabId: String): BrowserTabEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTab(tab: BrowserTabEntity)

    @Update
    suspend fun updateTab(tab: BrowserTabEntity)

    @Query("UPDATE browser_tabs SET label = :label WHERE id = :tabId")
    suspend fun renameTab(tabId: String, label: String)

    @Query("UPDATE browser_tabs SET lastKnownUrl = :url, lastActiveAt = :timestamp WHERE id = :tabId")
    suspend fun updateTabUrl(tabId: String, url: String, timestamp: Long = System.currentTimeMillis())

    @Query("UPDATE browser_tabs SET isDesktopMode = :desktopMode, viewportPreset = :preset WHERE id = :tabId")
    suspend fun updateDesktopMode(tabId: String, desktopMode: Boolean, preset: String = if (desktopMode) BrowserTabEntity.VIEWPORT_DESKTOP else BrowserTabEntity.VIEWPORT_MOBILE)

    @Query("UPDATE browser_tabs SET viewportPreset = :preset, isDesktopMode = :isDesktop WHERE id = :tabId")
    suspend fun updateViewportPreset(tabId: String, preset: String, isDesktop: Boolean)

    @Query("UPDATE browser_tabs SET isPinned = :isPinned WHERE id = :tabId")
    suspend fun setTabPinned(tabId: String, isPinned: Boolean)

    @Query("UPDATE browser_tabs SET groupTag = :groupTag WHERE id = :tabId")
    suspend fun setTabGroup(tabId: String, groupTag: String)

    @Query("UPDATE browser_tabs SET lastWipedAt = :timestamp WHERE id = :tabId")
    suspend fun markTabWiped(tabId: String, timestamp: Long)

    @Query("UPDATE browser_tabs SET isCompleted = :isCompleted, completedAt = :completedAt WHERE id = :tabId")
    suspend fun setTabCompleted(tabId: String, isCompleted: Boolean, completedAt: Long?)

    @Query("UPDATE browser_tabs SET isCompleted = 1, completedAt = :completedAt, lastOtp = :otp WHERE id = :tabId")
    suspend fun markTabOtpCompleted(tabId: String, completedAt: Long, otp: String)

    @Query("UPDATE browser_tabs SET isHidden = :isHidden WHERE id = :tabId")
    suspend fun setTabHidden(tabId: String, isHidden: Boolean)

    @Query("UPDATE browser_tabs SET isHidden = 1 WHERE isCompleted = 1")
    suspend fun hideCompletedTabs(): Int

    @Query("UPDATE browser_tabs SET isHidden = 0 WHERE isHidden = 1")
    suspend fun unhideAllTabs()

    @Query("UPDATE browser_tabs SET lastKnownUrl = :url, isCompleted = 0, completedAt = NULL, lastOtp = NULL, lastWipedAt = :timestamp, lastActiveAt = :timestamp WHERE id = :tabId")
    suspend fun resetTabWebMetadata(tabId: String, url: String, timestamp: Long = System.currentTimeMillis())

    @Query("UPDATE browser_tabs SET lastActiveAt = :timestamp WHERE id = :tabId")
    suspend fun touchTab(tabId: String, timestamp: Long = System.currentTimeMillis())

    @Query("UPDATE browser_tabs SET unreadCount = (SELECT COUNT(*) FROM mail_messages WHERE tabId = :tabId AND isRead = 0) WHERE id = :tabId")
    suspend fun recalculateUnreadCount(tabId: String)

    @Query("DELETE FROM browser_tabs WHERE id = :tabId")
    suspend fun deleteTabById(tabId: String)

    @Query("SELECT * FROM mail_messages WHERE tabId = :tabId ORDER BY receivedAt DESC")
    fun observeMessagesForTab(tabId: String): Flow<List<MailMessageEntity>>

    @Query("SELECT * FROM mail_messages ORDER BY receivedAt DESC")
    fun observeAllMessages(): Flow<List<MailMessageEntity>>

    @Query("SELECT * FROM mail_messages WHERE tabId = :tabId ORDER BY receivedAt DESC")
    suspend fun getMessagesForTabOnce(tabId: String): List<MailMessageEntity>

    @Query("SELECT * FROM mail_messages WHERE id = :messageId LIMIT 1")
    suspend fun getMessageById(messageId: String): MailMessageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessages(messages: List<MailMessageEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessage(message: MailMessageEntity)

    @Query("UPDATE mail_messages SET isRead = 1 WHERE id = :messageId")
    suspend fun markMessageRead(messageId: String)

    @Query("DELETE FROM mail_messages WHERE id = :messageId")
    suspend fun deleteMessageById(messageId: String)

    @Query("DELETE FROM mail_messages WHERE tabId = :tabId")
    suspend fun deleteMessagesForTab(tabId: String)
}
