package com.downloader.adapters.impl.di

import com.downloader.adapters.api.AdapterRegistry
import com.downloader.adapters.api.MediaPlatformAdapter
import com.downloader.adapters.impl.DirectHttpAdapter
import com.downloader.adapters.impl.PodcastRssAdapter
import com.downloader.adapters.impl.WikimediaCommonsAdapter
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class AdaptersModule {

    @Binds
    @IntoSet
    abstract fun bindDirectHttpAdapter(impl: DirectHttpAdapter): MediaPlatformAdapter

    @Binds
    @IntoSet
    abstract fun bindPodcastRssAdapter(impl: PodcastRssAdapter): MediaPlatformAdapter

    @Binds
    @IntoSet
    abstract fun bindWikimediaCommonsAdapter(impl: WikimediaCommonsAdapter): MediaPlatformAdapter

    companion object {
        @Provides
        @Singleton
        fun provideAdapterRegistry(adapters: Set<@JvmSuppressWildcards MediaPlatformAdapter>): AdapterRegistry =
            AdapterRegistry(adapters)
    }
}
