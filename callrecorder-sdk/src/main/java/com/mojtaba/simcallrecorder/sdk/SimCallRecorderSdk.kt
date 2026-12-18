package com.mojtaba.simcallrecorder.sdk

import android.content.Context
import android.content.Intent
import com.mojtaba.simcallrecorder.core.permissions.CallPermissionManager
import com.mojtaba.simcallrecorder.domain.model.AudioRoute
import com.mojtaba.simcallrecorder.domain.model.CallRecord
import com.mojtaba.simcallrecorder.domain.model.CallRecordFilter
import com.mojtaba.simcallrecorder.domain.model.CallState
import com.mojtaba.simcallrecorder.domain.model.CallStateEvent
import com.mojtaba.simcallrecorder.domain.model.RecorderSettings
import com.mojtaba.simcallrecorder.domain.model.SimSlot
import com.mojtaba.simcallrecorder.domain.repository.CallRecordRepository
import com.mojtaba.simcallrecorder.domain.repository.DeviceDiagnosticsRepository
import com.mojtaba.simcallrecorder.domain.repository.RecorderSettingsRepository
import com.mojtaba.simcallrecorder.recording.AudioRecordingDiagnostics
import com.mojtaba.simcallrecorder.recording.CallRecordingForegroundService
import com.mojtaba.simcallrecorder.recording.CaptureDeviceProfileProvider
import com.mojtaba.simcallrecorder.recording.RecordingCoordinator
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.stateIn
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Immutable public snapshot for the sample UI and SDK consumers. No capture backend or Android
 * service implementation types cross the SDK boundary.
 */
data class CaptureStrategyOption(
    val mode: SdkRecordingMode,
    val displayName: String,
    val available: Boolean,
    val recommended: Boolean,
    val capability: String,
    val reason: String,
)

data class CaptureStrategySnapshot(
    val options: List<CaptureStrategyOption> = emptyList(),
    val microphonePermissionGranted: Boolean = false,
    val notificationListenerEnabled: Boolean = false,
    val voipCallNotificationPresent: Boolean = false,
)

/**
 * Supported integration facade for the call-recorder engine.
 *
 * Obtain this singleton from the host application's Hilt graph. Engine services, telephony
 * observation, capture strategies, Shizuku bindings, Room persistence and storage remain owned
 * by the SDK. All exposed streams are read-only.
 */
@Singleton
class SimCallRecorderSdk @Inject internal constructor(
    @ApplicationContext private val context: Context,
    private val callRecords: CallRecordRepository,
    private val diagnostics: DeviceDiagnosticsRepository,
    private val settingsRepository: RecorderSettingsRepository,
    private val permissions: CallPermissionManager,
    private val profileProvider: CaptureDeviceProfileProvider,
    private val coordinator: RecordingCoordinator,
    private val providerRegistry: CaptureProviderRegistry,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Public registry for third-party providers contributed through Hilt multibindings. */
    val captureProviderRegistry: CaptureProviderRegistry get() = providerRegistry

    /** Read provider readiness without implying physical-device or two-sided-audio compatibility. */
    suspend fun inspectCaptureProviders(): List<CaptureProviderStatus> = providerRegistry.inspect()

    /**
     * Low-level provider session for hosts that deliberately own output persistence/finalization.
     * Prefer [createStartProviderRecordingIntent] for SDK-owned service, WAV, Room and recovery.
     */
    @Deprecated("Use createStartProviderRecordingIntent for SDK-owned recording lifecycle.")
    suspend fun startCapture(providerId: String, request: CaptureRequest): CaptureSession =
        providerRegistry.start(providerId, request)

    val recordingStatus: StateFlow<String> = CallRecordingForegroundService.serviceStatus
    val automaticRecordingArmed: StateFlow<Boolean> = CallRecordingForegroundService.automaticMonitoringState
    val audioInputDiagnostics: StateFlow<String> = AudioRecordingDiagnostics.status

    /** Privacy-safe recording summaries; identifiers and implementation details are not exposed. */
    val recordingSummaries: StateFlow<List<SdkRecordingSummary>> = callRecords.observeRecords()
        .map { records -> records.map { it.toSdkRecordingSummary() } }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Recent telephony events, retained as a bounded, read-only state stream. */
    @Deprecated("Use observeCallEvents(); it omits SIM-slot identifiers.")
    val callStates: StateFlow<List<CallStateEvent>> = diagnostics.observeCallStateEvents()
        .scan(emptyList<CallStateEvent>()) { events, event -> (events + event).takeLast(100) }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Legacy model stream. Use [recordingSummaries] for the privacy-safe consumer contract. */
    @Deprecated("Use recordingSummaries; CallRecord exposes phone numbers, SIM slots and private paths.")
    val recordedItems: StateFlow<List<CallRecord>> = callRecords.observeRecords()
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** SDK-owned settings contract; no app-domain enums or DTOs cross this surface. */
    val sdkSettings: StateFlow<SdkRecorderSettings> = settingsRepository.settings
        .map { it.toSdkRecorderSettings() }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), settingsRepository.settings.value.toSdkRecorderSettings())

    @Deprecated("Use sdkSettings; RecorderSettings is an app-domain model.")
    val settings: StateFlow<RecorderSettings> = settingsRepository.settings
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), RecorderSettings())

    /** Filtered privacy-safe recording stream. SIM-slot filtering is intentionally not public. */
    fun observeLibraryRecordings(filter: SdkRecordingFilter = SdkRecordingFilter()): Flow<List<SdkRecordingSummary>> =
        callRecords.observeRecords(
            CallRecordFilter(
                fromEpochMillis = filter.fromEpochMillis,
                toEpochMillisExclusive = filter.toEpochMillisExclusive,
                query = filter.query,
            ),
        ).map { records -> records.map { it.toSdkRecordingSummary() } }

    /** Telephony state stream without SIM-slot or subscription identifiers. */
    fun observeCallEvents(): Flow<SdkCallEvent> =
        diagnostics.observeCallStateEvents().map { it.toSdkCallEvent() }

    @Deprecated("Use observeLibraryRecordings(); CallRecord exposes phone numbers, SIM slots and private paths.")
    fun observeRecordings(filter: CallRecordFilter = CallRecordFilter()): Flow<List<CallRecord>> =
        callRecords.observeRecords(filter)

    @Deprecated("Use observeCallEvents(); CallStateEvent exposes a SIM-slot identifier.")
    fun observeCallStateEvents(): Flow<CallStateEvent> = diagnostics.observeCallStateEvents()

    @Deprecated("Use provider-neutral diagnostics; SimSlot exposes a device-specific slot identifier.")
    suspend fun activeSimSlots(): List<SimSlot> = diagnostics.getActiveSimSlots()

    @Deprecated("Use provider-neutral diagnostics; AudioRoute is an app-domain model.")
    fun audioRoutes(): List<AudioRoute> = diagnostics.getAudioRoutes()
    suspend fun deleteRecording(handle: SdkRecordingHandle): Boolean =
        callRecords.deleteRecording(handle.internalRecordingId())

    /**
     * Opens a finalized WAV only after its persisted SHA-256 and WAV structure are verified.
     * The returned stream is caller-owned and must be closed. Active, failed, missing or legacy
     * recordings without a persisted digest are not exposed.
     */
    suspend fun openRecording(handle: SdkRecordingHandle): InputStream? =
        callRecords.openVerifiedRecording(handle.internalRecordingId())

    @Deprecated("Use deleteRecording(SdkRecordingHandle) from SdkRecordingSummary.")
    suspend fun deleteRecording(recordId: Long): Boolean = callRecords.deleteRecording(recordId)
    suspend fun updateStorageLimit(megabytes: Int) = settingsRepository.updateStorageLimit(megabytes)
    suspend fun updateRecordingMode(mode: SdkRecordingMode) =
        settingsRepository.updateRecordingMode(mode.toInternalRecordingMode().name)

    @Deprecated("Use updateRecordingMode(SdkRecordingMode).")
    suspend fun updateRecordingMode(modeName: String) = settingsRepository.updateRecordingMode(modeName)

    fun missingPermissions(purpose: SdkPermissionPurpose): List<String> =
        permissions.missingPermissions(purpose.toInternal())
    fun permissionsFor(purpose: SdkPermissionPurpose): List<String> =
        permissions.permissionsFor(purpose.toInternal())
    fun hasCallStatePermission(): Boolean = permissions.hasCallStatePermission()
    fun hasMicrophonePermission(): Boolean = permissions.hasMicrophonePermission()


    fun captureStrategySnapshot(): CaptureStrategySnapshot {
        val profile = profileProvider.snapshot()
        return CaptureStrategySnapshot(
            options = coordinator.availability(profile).map { option ->
                CaptureStrategyOption(
                    mode = option.mode.toSdkRecordingMode(),
                    displayName = option.displayName,
                    available = option.available,
                    recommended = option.recommended,
                    capability = option.capability,
                    reason = option.reason,
                )
            },
            microphonePermissionGranted = profile.recordAudioGranted,
            notificationListenerEnabled = profile.notificationListenerEnabled,
            voipCallNotificationPresent = profile.voipCallNotificationPresent,
        )
    }

    fun selectBestRecordingMode(): SdkRecordingMode? =
        coordinator.selectBest(profileProvider.snapshot())?.mode?.toSdkRecordingMode()

    fun isRecordingModeAvailable(mode: SdkRecordingMode): Boolean =
        coordinator.isAvailable(mode.toInternalRecordingMode(), profileProvider.snapshot())
    fun audioSourceLabel(mode: SdkRecordingMode): String = coordinator.audioSourceLabel(mode.toInternalRecordingMode())

    @Deprecated("Legacy sample integration only; the stable provider SPI does not expose SIM-slot identifiers.")
    fun createStartRecordingIntent(
        mode: SdkRecordingMode,
        simSlotIndex: Int,
        callState: CallState,
        participantConsentConfirmed: Boolean,
    ): Intent = Intent(context, CallRecordingForegroundService::class.java)
        .setAction(CallRecordingForegroundService.ACTION_START)
        .putExtra(CallRecordingForegroundService.EXTRA_RECORDING_MODE, mode.toInternalRecordingMode().name)
        .putExtra(CallRecordingForegroundService.EXTRA_CALL_STATE, callState.name)
        .putExtra(CallRecordingForegroundService.EXTRA_SIM_SLOT_INDEX, simSlotIndex)
        .putExtra(CallRecordingForegroundService.EXTRA_PARTICIPANT_CONSENT, participantConsentConfirmed)

    /**
     * Starts a registered third-party provider through the SDK-owned foreground recording service.
     * Stop or cancel it with the corresponding service lifecycle action; output is validated,
     * finalized and persisted by the SDK rather than exposed as a provider-owned file path.
     */
    fun createStartProviderRecordingIntent(providerId: String, request: CaptureRequest): Intent {
        require(providerId.isNotBlank()) { "Provider ID must not be blank." }
        return Intent(context, CallRecordingForegroundService::class.java)
            .setAction(CallRecordingForegroundService.ACTION_START_PROVIDER)
            .putExtra(CallRecordingForegroundService.EXTRA_PROVIDER_ID, providerId)
            .putExtra(CallRecordingForegroundService.EXTRA_PROVIDER_SAMPLE_RATE, request.audioFormat.sampleRateHz)
            .putExtra(CallRecordingForegroundService.EXTRA_PROVIDER_CHANNEL_COUNT, request.audioFormat.channelCount)
            .putExtra(CallRecordingForegroundService.EXTRA_PROVIDER_RECORDING_AUTHORIZATION, request.authorization.recordingAuthorizationConfirmed)
            .putExtra(CallRecordingForegroundService.EXTRA_PARTICIPANT_CONSENT, request.authorization.participantConsentConfirmed)
    }

    fun createArmAutomaticRecordingIntent(mode: SdkRecordingMode, participantConsentConfirmed: Boolean): Intent =
        Intent(context, CallRecordingForegroundService::class.java)
            .setAction(CallRecordingForegroundService.ACTION_ARM_AUTOMATIC)
            .putExtra(CallRecordingForegroundService.EXTRA_RECORDING_MODE, mode.toInternalRecordingMode().name)
            .putExtra(CallRecordingForegroundService.EXTRA_PARTICIPANT_CONSENT, participantConsentConfirmed)

    /** Cancels an active external-provider recording and discards its uncommitted output. */
    fun createCancelProviderRecordingIntent(): Intent =
        Intent(context, CallRecordingForegroundService::class.java)
            .setAction(CallRecordingForegroundService.ACTION_CANCEL_PROVIDER)

    fun createStopRecordingIntent(): Intent =
        Intent(context, CallRecordingForegroundService::class.java)
            .setAction(CallRecordingForegroundService.ACTION_STOP)
}

/** Permission groups exposed by the SDK without exposing its permission-manager implementation. */
enum class SdkPermissionPurpose {
    CALL_STATE,
    MICROPHONE_CAPTURE,
    FOREGROUND_NOTIFICATIONS,
}

private fun SdkPermissionPurpose.toInternal(): com.mojtaba.simcallrecorder.core.permissions.PermissionPurpose =
    when (this) {
        SdkPermissionPurpose.CALL_STATE -> com.mojtaba.simcallrecorder.core.permissions.PermissionPurpose.CALL_STATE
        SdkPermissionPurpose.MICROPHONE_CAPTURE -> com.mojtaba.simcallrecorder.core.permissions.PermissionPurpose.MICROPHONE_CAPTURE
        SdkPermissionPurpose.FOREGROUND_NOTIFICATIONS -> com.mojtaba.simcallrecorder.core.permissions.PermissionPurpose.FOREGROUND_NOTIFICATIONS
    }

/**
 * Hilt entry point for host applications that integrate the SDK without depending on its
 * implementation graph. The application must install its own @HiltAndroidApp Application.
 */
@dagger.hilt.EntryPoint
@dagger.hilt.InstallIn(dagger.hilt.components.SingletonComponent::class)
interface SimCallRecorderSdkEntryPoint {
    fun simCallRecorderSdk(): SimCallRecorderSdk
}
