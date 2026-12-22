package com.ilsecondodasinistra.parakeet.di

import android.content.Context
import androidx.room.Room
import com.ilsecondodasinistra.parakeet.alarm.AlarmScheduler
import com.ilsecondodasinistra.parakeet.alarm.RoutingAlarmScheduler
import com.ilsecondodasinistra.parakeet.data.AppDatabase
import com.ilsecondodasinistra.parakeet.data.MIGRATION_1_2
import com.ilsecondodasinistra.parakeet.data.MIGRATION_2_3
import com.ilsecondodasinistra.parakeet.data.MIGRATION_3_4
import com.ilsecondodasinistra.parakeet.data.MIGRATION_4_5
import com.ilsecondodasinistra.parakeet.data.MIGRATION_5_6
import com.ilsecondodasinistra.parakeet.data.MIGRATION_6_7
import com.ilsecondodasinistra.parakeet.data.MIGRATION_7_8
import com.ilsecondodasinistra.parakeet.data.MIGRATION_8_9
import com.ilsecondodasinistra.parakeet.data.MorningLogDao
import com.ilsecondodasinistra.parakeet.data.SyncDao
import com.ilsecondodasinistra.parakeet.data.PlanDao
import com.ilsecondodasinistra.parakeet.data.TaskDao
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides @Singleton
    fun database(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "parakeet.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9).build()

    @Provides fun taskDao(db: AppDatabase): TaskDao = db.taskDao()

    @Provides fun planDao(db: AppDatabase): PlanDao = db.planDao()

    @Provides fun syncDao(db: AppDatabase): SyncDao = db.syncDao()

    @Provides fun morningLogDao(db: AppDatabase): MorningLogDao = db.morningLogDao()

    @Provides fun clock(): Clock = Clock.systemDefaultZone()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class AlarmModule {
    @Binds abstract fun alarmScheduler(impl: RoutingAlarmScheduler): AlarmScheduler
}
