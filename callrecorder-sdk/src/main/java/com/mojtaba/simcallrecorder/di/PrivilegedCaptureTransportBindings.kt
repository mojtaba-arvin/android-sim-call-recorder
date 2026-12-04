package com.mojtaba.simcallrecorder.di

import com.mojtaba.simcallrecorder.sdk.privileged.PrivilegedCaptureTransport
import dagger.Module
import dagger.multibindings.Multibinds
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
internal abstract class PrivilegedCaptureTransportBindings {
    @Multibinds
    abstract fun privilegedCaptureTransports(): Set<@JvmSuppressWildcards PrivilegedCaptureTransport>
}
