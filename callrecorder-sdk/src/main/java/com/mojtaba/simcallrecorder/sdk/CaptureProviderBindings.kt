package com.mojtaba.simcallrecorder.sdk

import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.Multibinds

/**
 * Empty-by-default multibinding for host applications. A third-party provider contributes itself
 * with a public Hilt @Binds @IntoSet module; no SDK implementation package is required.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class CaptureProviderBindings {
    @Multibinds
    abstract fun captureProviders(): Set<CaptureProvider>
}
