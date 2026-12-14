package com.mojtaba.simcallrecorder.ghif

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

internal class GhifTelemetryConsentStore(
    context: Context,
    private val preferences: android.content.SharedPreferences = context.applicationContext
        .getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE),
) {
    fun isEnabled(): Boolean = preferences.getBoolean(ENABLED_KEY, false)

    fun setEnabled(enabled: Boolean) {
        if (!preferences.edit().putBoolean(ENABLED_KEY, enabled).commit()) {
            throw IllegalStateException("Unable to persist the Ghif telemetry preference.")
        }
    }

    private companion object {
        const val PREFERENCES_NAME = "ghif_telemetry_consent_v1"
        const val ENABLED_KEY = "optional_telemetry_enabled"
    }
}

@Composable
internal fun GhifTelemetryConsentSettings() {
    val context = LocalContext.current
    val store = remember(context) { GhifTelemetryConsentStore(context) }
    var enabled by remember(store) { mutableStateOf(store.isEnabled()) }
    var saveError by remember { mutableStateOf<String?>(null) }

    Card(Modifier.fillMaxWidth().testTag("ghif-telemetry-consent-card")) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Optional product telemetry", style = MaterialTheme.typography.titleMedium)
            Text(
                "Choose whether to allow limited product-usage events in a future Ghif telemetry release. " +
                    "The preference is off by default and can be changed here at any time.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Allow optional telemetry", style = MaterialTheme.typography.bodyMedium)
                Switch(
                    checked = enabled,
                    onCheckedChange = { requested ->
                        try {
                            store.setEnabled(requested)
                            enabled = requested
                            saveError = null
                        } catch (_: Exception) {
                            saveError = "Your telemetry preference could not be saved. The previous setting remains in effect."
                        }
                    },
                    modifier = Modifier.testTag("ghif-telemetry-consent-switch"),
                )
            }
            Text(
                "If activated in a future release, the allowlist is limited to app-open, recording-mode, " +
                    "duration-bucket, coarse failure-class and push-permission events. It excludes phone numbers, " +
                    "contacts, names, email addresses, call/audio/transcript content, raw filenames, credentials, " +
                    "hardware identifiers, raw IP addresses and user-agent values.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "Telemetry is not active in this release. The upstream telemetry contract is still a draft, " +
                    "so no events are queued or sent and this preference cannot enable network activity. " +
                    "A future activation requires a stable contract and a qualified deployment.",
                style = MaterialTheme.typography.bodySmall,
            )
            saveError?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
