package io.github.ksvxydv.bunkmath.platform.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.ksvxydv.bunkmath.data.repository.AlarmSyncTrigger
import io.github.ksvxydv.bunkmath.data.repository.WidgetSyncTrigger
import io.github.ksvxydv.bunkmath.platform.alarm.AlarmScheduler
import io.github.ksvxydv.bunkmath.platform.widget.GlanceWidgetSyncTrigger

/** Binds production platform implementations for Glance widget updates and alarm chaining. */
@Module
@InstallIn(SingletonComponent::class)
abstract class PlatformModule {

    @Binds
    abstract fun bindWidgetSyncTrigger(impl: GlanceWidgetSyncTrigger): WidgetSyncTrigger

    @Binds
    abstract fun bindAlarmSyncTrigger(impl: AlarmScheduler): AlarmSyncTrigger
}
