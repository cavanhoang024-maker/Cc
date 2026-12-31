package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [BrowserTabEntity::class, MailMessageEntity::class],
    version = 7,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun browserDao(): BrowserDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE browser_tabs ADD COLUMN mailProvider TEXT NOT NULL DEFAULT 'mail.tm'"
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE browser_tabs ADD COLUMN isCompleted INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE browser_tabs ADD COLUMN completedAt INTEGER"
                )
                db.execSQL(
                    "ALTER TABLE browser_tabs ADD COLUMN lastOtp TEXT"
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Force any previously stored tabs off forbidden legacy providers onto the new stack
                db.execSQL(
                    """
                    UPDATE browser_tabs
                    SET emailAddress = NULL,
                        emailPassword = NULL,
                        mailToken = NULL,
                        mailAccountId = NULL,
                        mailProvider = 'tempfastmail',
                        unreadCount = 0
                    WHERE lower(mailProvider) IN ('mail.tm', 'mail.gw', 'guerrillamail', '')
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    UPDATE browser_tabs
                    SET emailAddress = NULL,
                        emailPassword = NULL,
                        mailToken = NULL,
                        mailAccountId = NULL,
                        mailProvider = 'mail.tm',
                        unreadCount = 0
                    WHERE lower(mailProvider) = 'guerrillamail'
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE browser_tabs ADD COLUMN isHidden INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE browser_tabs ADD COLUMN isPinned INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE browser_tabs ADD COLUMN groupTag TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE browser_tabs ADD COLUMN lastWipedAt INTEGER")
                db.execSQL("ALTER TABLE browser_tabs ADD COLUMN viewportPreset TEXT NOT NULL DEFAULT 'MOBILE'")
                db.execSQL("UPDATE browser_tabs SET viewportPreset = 'DESKTOP' WHERE isDesktopMode = 1")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "vmos_vault.db",
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
