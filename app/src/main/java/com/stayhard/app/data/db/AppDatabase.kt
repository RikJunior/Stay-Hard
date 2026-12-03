package com.stayhard.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.stayhard.app.data.db.dao.GoalDao
import com.stayhard.app.data.db.dao.HabitDao
import com.stayhard.app.data.db.dao.PhilosophyDao
import com.stayhard.app.data.db.dao.ReflectionDao
import com.stayhard.app.data.db.dao.SeasonDao
import com.stayhard.app.data.db.dao.SettingsDao
import com.stayhard.app.data.db.dao.TombstoneDao
import com.stayhard.app.data.db.dao.TrainingDao
import com.stayhard.app.data.db.entity.AfterActionReportEntity
import com.stayhard.app.data.db.entity.AppSettingEntity
import com.stayhard.app.data.db.entity.CommitmentCheckEntity
import com.stayhard.app.data.db.entity.CommitmentEntity
import com.stayhard.app.data.db.entity.DailyCheckinEntity
import com.stayhard.app.data.db.entity.DiscomfortEntity
import com.stayhard.app.data.db.entity.ExcuseLogEntity
import com.stayhard.app.data.db.entity.ExcuseTypeEntity
import com.stayhard.app.data.db.entity.ExerciseEntity
import com.stayhard.app.data.db.entity.ExerciseRevisionEntity
import com.stayhard.app.data.db.entity.GoalCheckinEntity
import com.stayhard.app.data.db.entity.GoalEntity
import com.stayhard.app.data.db.entity.GoalRevisionEntity
import com.stayhard.app.data.db.entity.HabitEntity
import com.stayhard.app.data.db.entity.HabitEntryEntity
import com.stayhard.app.data.db.entity.HabitRevisionEntity
import com.stayhard.app.data.db.entity.JarEntryEntity
import com.stayhard.app.data.db.entity.JournalEntryEntity
import com.stayhard.app.data.db.entity.NoteEntity
import com.stayhard.app.data.db.entity.MeasurementEntity
import com.stayhard.app.data.db.entity.MetricDefinitionEntity
import com.stayhard.app.data.db.entity.PersonalRecordEntity
import com.stayhard.app.data.db.entity.PlannedSetEntity
import com.stayhard.app.data.db.entity.PlannedWorkoutEntity
import com.stayhard.app.data.db.entity.PrincipleFavoriteEntity
import com.stayhard.app.data.db.entity.PrincipleFocusEntity
import com.stayhard.app.data.db.entity.SeasonEntity
import com.stayhard.app.data.db.entity.SeasonPhaseEntity
import com.stayhard.app.data.db.entity.StrengthSetEntity
import com.stayhard.app.data.db.entity.TombstoneEntity
import com.stayhard.app.data.db.entity.WeeklyReviewEntity
import com.stayhard.app.data.db.entity.WorkoutEntity

@Database(
    entities = [
        SeasonEntity::class, SeasonPhaseEntity::class, MetricDefinitionEntity::class, MeasurementEntity::class,
        DailyCheckinEntity::class,
        HabitEntity::class, HabitRevisionEntity::class, HabitEntryEntity::class,
        ExerciseEntity::class, ExerciseRevisionEntity::class, PlannedWorkoutEntity::class, PlannedSetEntity::class,
        WorkoutEntity::class, StrengthSetEntity::class, PersonalRecordEntity::class,
        GoalEntity::class, GoalRevisionEntity::class, GoalCheckinEntity::class,
        JournalEntryEntity::class, NoteEntity::class, JarEntryEntity::class,
        CommitmentEntity::class, CommitmentCheckEntity::class, DiscomfortEntity::class, AfterActionReportEntity::class,
        ExcuseTypeEntity::class, ExcuseLogEntity::class, WeeklyReviewEntity::class,
        PrincipleFavoriteEntity::class, PrincipleFocusEntity::class,
        AppSettingEntity::class, TombstoneEntity::class,
    ],
    version = AppDatabase.SCHEMA_VERSION,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun seasonDao(): SeasonDao
    abstract fun habitDao(): HabitDao
    abstract fun trainingDao(): TrainingDao
    abstract fun goalDao(): GoalDao
    abstract fun reflectionDao(): ReflectionDao
    abstract fun philosophyDao(): PhilosophyDao
    abstract fun settingsDao(): SettingsDao
    abstract fun tombstoneDao(): TombstoneDao

    companion object {
        const val SCHEMA_VERSION = 1
        const val NAME = "stayhard.db"

        /** Deliberately NO fallbackToDestructiveMigration: a missing migration must crash loudly, never wipe data. */
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, NAME)
                .addMigrations(*Migrations.ALL)
                .build()
    }
}
