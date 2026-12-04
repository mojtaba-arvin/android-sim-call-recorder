package com.mojtaba.simcallrecorder.di

import com.mojtaba.simcallrecorder.recording.shizuku.ShizukuCaptureTransport
import com.mojtaba.simcallrecorder.sdk.CaptureProvider
import com.mojtaba.simcallrecorder.sdk.privileged.PrivilegedCaptureTransport
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

@Module
@InstallIn(SingletonComponent::class)
internal abstract class ShizukuCaptureBindings {
    @Binds
    @IntoSet
    abstract fun bindPrivilegedCaptureTransport(
        implementation: ShizukuCaptureTransport,
    ): PrivilegedCaptureTransport

    @Binds
    @IntoSet
    abstract fun bindCaptureProvider(
        implementation: ShizukuCaptureTransport,
    ): CaptureProvider
}
