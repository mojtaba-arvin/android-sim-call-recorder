package com.mojtaba.simcallrecorder

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GhifLocalConfigurationInstrumentedTest {
    @Test
    fun localFlavorUsesOnlyTheEmulatorGatewayAndLocalIdentity() {
        assumeTrue("This configuration probe belongs to the Ghif Local flavor.", BuildConfig.FLAVOR == "ghifLocal")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val applicationInfo = context.packageManager.getApplicationInfo(
            context.packageName,
            PackageManager.GET_META_DATA,
        )

        assertEquals("ghifLocal", BuildConfig.FLAVOR)
        assertEquals("com.mojtaba.simcallrecorder.ghiflocal", context.packageName)
        assertEquals(
            "http://10.0.2.2:8080",
            applicationInfo.metaData.getString("com.mojtaba.simcallrecorder.GHIF_API_BASE_URL"),
        )
        assertEquals(
            "ghif-android-local",
            applicationInfo.metaData.getString("com.mojtaba.simcallrecorder.GHIF_CLIENT_ID"),
        )
        assertTrue(
            applicationInfo.flags and ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC != 0,
        )
        assertTrue(BuildConfig.DEBUG)
    }
}
