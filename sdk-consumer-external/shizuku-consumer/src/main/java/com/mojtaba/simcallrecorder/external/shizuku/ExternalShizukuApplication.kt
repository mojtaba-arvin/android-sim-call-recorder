package com.mojtaba.simcallrecorder.external.shizuku

import android.app.Application
import android.os.Bundle
import android.widget.TextView
import androidx.activity.ComponentActivity
import com.mojtaba.simcallrecorder.sdk.CaptureProviderRegistry
import com.mojtaba.simcallrecorder.sdk.SimCallRecorderSdk
import com.mojtaba.simcallrecorder.sdk.shizuku.ShizukuProviderControl
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class ExternalShizukuApplication : Application()

@AndroidEntryPoint
class ExternalShizukuActivity : ComponentActivity() {
    @Inject lateinit var sdk: SimCallRecorderSdk
    @Inject lateinit var shizukuControl: ShizukuProviderControl
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val providers: CaptureProviderRegistry = sdk.captureProviderRegistry
        val controlType = shizukuControl.javaClass.name
        setContentView(TextView(this).apply {
            text = "Core + Shizuku AAR: providers=${providers.providerIds().size}; control=$controlType"
        })
    }
}
