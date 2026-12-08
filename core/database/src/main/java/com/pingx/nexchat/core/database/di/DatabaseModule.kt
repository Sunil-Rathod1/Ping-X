package com.pingx.nexchat.core.database.di

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.pingx.nexchat.core.database.NexChatDatabase
import com.pingx.nexchat.core.database.dao.ConversationDao
import com.pingx.nexchat.core.database.dao.MessageDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    private val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE conversations ADD COLUMN participantsJson TEXT NOT NULL DEFAULT '[]'")
            db.execSQL("ALTER TABLE conversations ADD COLUMN adminIds TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE conversations ADD COLUMN lastMessageSenderName TEXT")
            db.execSQL("ALTER TABLE messages ADD COLUMN senderName TEXT")
        }
    }

    @Provides
    @Singleton
    fun provideNexChatDatabase(
        @ApplicationContext context: Context
    ): NexChatDatabase {
        return Room.databaseBuilder(
            context,
            NexChatDatabase::class.java,
            "nexchat_database"
        )
        .addMigrations(MIGRATION_5_6)
        .fallbackToDestructiveMigration()
        .build()
    }

    @Provides
    fun provideConversationDao(database: NexChatDatabase): ConversationDao {
        return database.conversationDao()
    }

    @Provides
    fun provideMessageDao(database: NexChatDatabase): MessageDao {
        return database.messageDao()
    }
}
