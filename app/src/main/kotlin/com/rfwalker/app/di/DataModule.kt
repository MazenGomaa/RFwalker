package com.rfwalker.app.di

import android.content.Context
import androidx.room.Room
import com.rfwalker.app.capability.AndroidCapabilityEnv
import com.rfwalker.app.capability.AndroidCapabilityProbe
import com.rfwalker.app.capability.CapabilityEnv
import com.rfwalker.app.capability.CapabilityProbe
import com.rfwalker.app.capability.CapabilityStore
import com.rfwalker.app.capability.DataStoreCapabilityStore
import com.rfwalker.app.data.ExportDao
import com.rfwalker.app.data.RfWalkerDatabase
import com.rfwalker.app.data.SessionDetailLoader
import com.rfwalker.app.data.SessionRepository
import com.rfwalker.app.ui.CompareSource
import com.rfwalker.app.ui.SessionActions
import com.rfwalker.app.ui.SessionDetailSource
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DataModule {
    /** No destructive-migration fallback, ever: a missing migration must fail loudly instead of wiping recordings. */
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): RfWalkerDatabase =
        Room.databaseBuilder(context, RfWalkerDatabase::class.java, RfWalkerDatabase.FILE_NAME).build()

    @Provides
    fun provideExportDao(db: RfWalkerDatabase): ExportDao = db.exportDao()

    @Provides
    fun provideDetailSource(loader: SessionDetailLoader): SessionDetailSource = loader

    @Provides
    fun provideCompareSource(loader: SessionDetailLoader): CompareSource = loader

    @Provides
    fun provideSessionActions(repo: SessionRepository): SessionActions = repo

    @Provides
    fun provideCapabilityStore(store: DataStoreCapabilityStore): CapabilityStore = store

    @Provides
    fun provideCapabilityProbe(probe: AndroidCapabilityProbe): CapabilityProbe = probe

    @Provides
    fun provideCapabilityEnv(env: AndroidCapabilityEnv): CapabilityEnv = env
}
