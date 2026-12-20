package com.examos.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.examos.core.database.dao.ExamAttemptDao
import com.examos.core.database.dao.ExamBlueprintDao
import com.examos.core.database.dao.ExamProfileDao
import com.examos.core.database.dao.GeneratedReportDao
import com.examos.core.database.dao.QuestionBankDao
import com.examos.core.database.dao.QuestionDao
import com.examos.core.database.dao.UserProfileDao
import com.examos.core.database.entity.ExamAttemptEntity
import com.examos.core.database.entity.ExamBlueprintEntity
import com.examos.core.database.entity.ExamProfileEntity
import com.examos.core.database.entity.GeneratedReportEntity
import com.examos.core.database.entity.QuestionBankEntity
import com.examos.core.database.entity.QuestionEntity
import com.examos.core.database.entity.UserProfileEntity
import com.examos.core.security.DatabasePassphraseManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import javax.inject.Singleton

@Database(
    entities = [
        UserProfileEntity::class,
        ExamProfileEntity::class,
        QuestionBankEntity::class,
        QuestionEntity::class,
        ExamBlueprintEntity::class,
        ExamAttemptEntity::class,
        GeneratedReportEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class ExamOsDatabase : RoomDatabase() {
    abstract fun userProfileDao(): UserProfileDao
    abstract fun examProfileDao(): ExamProfileDao
    abstract fun questionBankDao(): QuestionBankDao
    abstract fun questionDao(): QuestionDao
    abstract fun examBlueprintDao(): ExamBlueprintDao
    abstract fun examAttemptDao(): ExamAttemptDao
    abstract fun generatedReportDao(): GeneratedReportDao
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(
        @ApplicationContext context: Context,
        passphraseManager: DatabasePassphraseManager
    ): ExamOsDatabase {
        System.loadLibrary("sqlcipher")
        val passphrase = passphraseManager.getOrCreateDatabasePassphrase()
        val factory = SupportOpenHelperFactory(passphrase)
        return Room.databaseBuilder(
            context,
            ExamOsDatabase::class.java,
            "examos_encrypted.db"
        )
            .openHelperFactory(factory)
            .fallbackToDestructiveMigrationOnDowngrade()
            .build()
    }

    @Provides fun provideUserProfileDao(db: ExamOsDatabase): UserProfileDao = db.userProfileDao()
    @Provides fun provideExamProfileDao(db: ExamOsDatabase): ExamProfileDao = db.examProfileDao()
    @Provides fun provideQuestionBankDao(db: ExamOsDatabase): QuestionBankDao = db.questionBankDao()
    @Provides fun provideQuestionDao(db: ExamOsDatabase): QuestionDao = db.questionDao()
    @Provides fun provideExamBlueprintDao(db: ExamOsDatabase): ExamBlueprintDao = db.examBlueprintDao()
    @Provides fun provideExamAttemptDao(db: ExamOsDatabase): ExamAttemptDao = db.examAttemptDao()
    @Provides fun provideGeneratedReportDao(db: ExamOsDatabase): GeneratedReportDao = db.generatedReportDao()
}
