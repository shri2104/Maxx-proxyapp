package com.example.maxx.DI

import android.content.Context
import androidx.room.Room
import com.example.maxx.Repository.ProxyRepository
import com.example.maxx.Screens.Roomdatabase.ProxyDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideProxyRepository(
        @ApplicationContext context: Context
    ): ProxyRepository {
        return ProxyRepository(context)
    }

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): ProxyDatabase {
        return Room.databaseBuilder(
            context,
            ProxyDatabase::class.java,
            "proxy_db"
        ).fallbackToDestructiveMigration().build()
    }

    @Provides
    fun provideProxyDao(db: ProxyDatabase) = db.proxyDao()
}
