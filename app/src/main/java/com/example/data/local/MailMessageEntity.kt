package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "mail_messages",
    foreignKeys = [
        ForeignKey(
            entity = BrowserTabEntity::class,
            parentColumns = ["id"],
            childColumns = ["tabId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index(value = ["tabId"])],
)
data class MailMessageEntity(
    @PrimaryKey val id: String,
    val tabId: String,
    val fromName: String,
    val fromAddress: String,
    val subject: String,
    val intro: String,
    val textBody: String,
    val htmlBody: String,
    val extractedOtp: String?,
    val isRead: Boolean,
    val hasFullBody: Boolean,
    val receivedAt: Long,
)
