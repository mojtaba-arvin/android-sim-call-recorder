package com.mojtaba.simcallrecorder

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.runtime.Composable

interface OptionalGhifIntegration {
    @Composable
    fun Content()

    /** Called from the app foreground lifecycle on an IO dispatcher. */
    fun onForeground()
}

object OptionalGhifIntegrationFactory {
    private const val GHIF_API_METADATA = "com.mojtaba.simcallrecorder.GHIF_API_BASE_URL"
    private const val IMPLEMENTATION = "com.mojtaba.simcallrecorder.ghif.GhifIntegrationImpl"

    fun create(context: Context): OptionalGhifIntegration? {
        val metadata = context.packageManager
            .getApplicationInfo(context.packageName, PackageManager.GET_META_DATA)
            .metaData
        if (metadata?.containsKey(GHIF_API_METADATA) != true) return null

        return try {
            Class.forName(IMPLEMENTATION)
                .getConstructor(Context::class.java)
                .newInstance(context) as OptionalGhifIntegration
        } catch (failure: ReflectiveOperationException) {
            throw IllegalStateException("The Ghif app flavor is missing its account integration.", failure)
        }
    }
}
