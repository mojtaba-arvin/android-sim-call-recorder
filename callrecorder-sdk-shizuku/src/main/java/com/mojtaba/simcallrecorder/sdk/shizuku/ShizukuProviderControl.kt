package com.mojtaba.simcallrecorder.sdk.shizuku

import kotlinx.coroutines.flow.StateFlow

/** Explicit UI control surface supplied only by the optional Shizuku artifact. */
interface ShizukuProviderControl {
    val connectionStatus: StateFlow<String>
    val authorizedHostUid: Int?
    fun refreshConnectionStatus()
    fun connectOrRequestPermission()
}
