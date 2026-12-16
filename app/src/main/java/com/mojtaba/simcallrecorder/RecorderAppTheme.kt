package com.mojtaba.simcallrecorder

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource

/**
 * Uses the owner-supplied Ghif palette when the Ghif flavor provides it.
 * The standalone flavor deliberately falls back to Material 3 defaults.
 */
@Composable
internal fun RecorderAppTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val brandColorIds = remember(context) {
        listOf(
            context.resources.getIdentifier("brand_primary", "color", context.packageName),
            context.resources.getIdentifier("brand_on_primary", "color", context.packageName),
            context.resources.getIdentifier("brand_secondary", "color", context.packageName),
        )
    }

    val primaryId = brandColorIds[0]
    if (primaryId == 0) {
        MaterialTheme(content = content)
        return
    }

    check(brandColorIds.all { it != 0 }) {
        "Ghif brand palette is incomplete; provide primary, on-primary and secondary colors."
    }

    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = colorResource(brandColorIds[0]),
            onPrimary = colorResource(brandColorIds[1]),
            secondary = colorResource(brandColorIds[2]),
        ),
        content = content,
    )
}
