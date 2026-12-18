package com.mojtaba.simcallrecorder.recording

import com.mojtaba.simcallrecorder.domain.model.CallState
import com.mojtaba.simcallrecorder.domain.model.CallStateEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.TimeUnit
import java.util.concurrent.Executors
import java.util.concurrent.CountDownLatch

class RecordingServiceStateMachineTest {

    @Test
    fun startRequiresOffhookKnownSimAndConsent() {
        val machine = RecordingServiceStateMachine()

        assertFalse(machine.beginStart(request(consent = false)))
        assertFalse(machine.beginStart(request(callState = CallState.IDLE)))
        assertFalse(machine.beginStart(request(slot = -1)))
        assertEquals(RecordingServiceStateMachine.State.IDLE, machine.state)
    }

    @Test
    fun manualAcousticCaptureStartsWithoutInventingAnActiveSim() {
        val machine = RecordingServiceStateMachine()
        val manual = RecordingStartRequest(
            mode = com.mojtaba.simcallrecorder.domain.model.RecordingMode.SPEAKERPHONE_MIC,
            callState = CallState.IDLE,
            simSlotIndex = -1,
            participantConsentConfirmed = true,
        )

        assertTrue(machine.beginStart(manual))
        assertEquals(null, machine.activeSimSlotIndex)
        assertTrue(machine.recordingStarted())
        assertFalse(machine.shouldStopFor(event(slot = 0, state = CallState.IDLE)))
        assertTrue(machine.beginStop())
        machine.stopCompleted()
        assertEquals(RecordingServiceStateMachine.State.IDLE, machine.state)
    }

    @Test
    fun onlyTheSelectedSimReturningToIdleStopsTheSession() {
        val machine = RecordingServiceStateMachine()
        assertTrue(machine.beginStart(request(slot = 1)))
        assertTrue(machine.recordingStarted())

        assertFalse(machine.shouldStopFor(event(slot = 0, state = CallState.IDLE)))
        assertFalse(machine.shouldStopFor(event(slot = 1, state = CallState.RINGING)))
        assertFalse(machine.shouldStopFor(event(slot = 1, state = CallState.OFFHOOK)))
        assertTrue(machine.shouldStopFor(event(slot = 1, state = CallState.IDLE)))
        assertTrue(machine.beginStop())
        assertFalse(machine.beginStop())
        machine.stopCompleted()

        assertEquals(RecordingServiceStateMachine.State.IDLE, machine.state)
        assertEquals(null, machine.activeSimSlotIndex)
    }

    @Test
    fun failureCleanupClaimsStartingAndRecordingButNeverDuplicatesStopping() {
        val starting = RecordingServiceStateMachine()
        assertTrue(starting.beginStart(request()))
        assertTrue(starting.beginFailureCleanup())
        assertEquals(RecordingServiceStateMachine.State.STARTING, starting.state)
        starting.startFailed()
        assertFalse(starting.beginFailureCleanup())

        val recording = RecordingServiceStateMachine()
        assertTrue(recording.beginStart(request()))
        assertTrue(recording.recordingStarted())
        assertTrue(recording.beginFailureCleanup())
        assertEquals(RecordingServiceStateMachine.State.STOPPING, recording.state)
        assertFalse(recording.beginFailureCleanup())
        recording.stopCompleted()
        assertEquals(RecordingServiceStateMachine.State.IDLE, recording.state)
    }

    @Test
    fun failedStartCanBeRetried() {
        val machine = RecordingServiceStateMachine()
        assertTrue(machine.beginStart(request()))
        machine.startFailed()
        assertEquals(RecordingServiceStateMachine.State.FAILED, machine.state)

        assertTrue(machine.beginStart(request()))
        assertTrue(machine.recordingStarted())
    }

    @Test
    fun rejectsConcurrentStartUntilTheCurrentSessionIsFinalized() {
        val machine = RecordingServiceStateMachine()

        assertTrue(machine.beginStart(request(slot = 0)))
        assertFalse(machine.beginStart(request(slot = 1)))
        assertTrue(machine.recordingStarted())
        assertTrue(machine.beginStop())
        assertFalse(machine.beginStart(request(slot = 1)))

        machine.stopCompleted()

        assertTrue(machine.beginStart(request(slot = 1)))
        assertEquals(1, machine.activeSimSlotIndex)
    }

    @Test
    fun callEndCannotStopARecordingWhileItIsStillStarting() {
        val machine = RecordingServiceStateMachine()
        assertTrue(machine.beginStart(request(slot = 1)))

        assertFalse(machine.shouldStopFor(event(slot = 1, state = CallState.IDLE)))
        assertEquals(RecordingServiceStateMachine.State.STARTING, machine.state)

        assertTrue(machine.recordingStarted())
        assertTrue(machine.shouldStopFor(event(slot = 1, state = CallState.IDLE)))
    }

    @Test
    fun failedStartClearsTheSelectedSimAndAllowsAnotherSimToRetry() {
        val machine = RecordingServiceStateMachine()
        assertTrue(machine.beginStart(request(slot = 0)))

        machine.startFailed()

        assertEquals(RecordingServiceStateMachine.State.FAILED, machine.state)
        assertEquals(null, machine.activeSimSlotIndex)
        assertTrue(machine.beginStart(request(slot = 1)))
        assertEquals(1, machine.activeSimSlotIndex)
    }

    @Test
    fun callEndUserStopAndServiceDestroyRaceForExactlyOneStopClaim() {
        val executor = Executors.newFixedThreadPool(3)

        try {
            repeat(25) { iteration ->
                val machine = RecordingServiceStateMachine()
                assertTrue(machine.beginStart(request()))
                assertTrue(machine.recordingStarted())

                val ready = CountDownLatch(3)
                val start = CountDownLatch(1)
                val stopClaims = AtomicInteger(0)

                val callEnd = executor.submit {
                    ready.countDown()
                    check(start.await(5, TimeUnit.SECONDS))
                    if (machine.shouldStopFor(event(slot = 0, state = CallState.IDLE)) &&
                        machine.beginStop()
                    ) {
                        stopClaims.incrementAndGet()
                    }
                }
                val userStop = executor.submit {
                    ready.countDown()
                    check(start.await(5, TimeUnit.SECONDS))
                    if (machine.beginStop()) stopClaims.incrementAndGet()
                }
                val serviceDestroy = executor.submit {
                    ready.countDown()
                    check(start.await(5, TimeUnit.SECONDS))
                    if (machine.beginFailureCleanup()) stopClaims.incrementAndGet()
                }

                assertTrue(
                    "All teardown contenders must be ready (iteration $iteration).",
                    ready.await(5, TimeUnit.SECONDS),
                )
                start.countDown()
                callEnd.get(5, TimeUnit.SECONDS)
                userStop.get(5, TimeUnit.SECONDS)
                serviceDestroy.get(5, TimeUnit.SECONDS)

                assertEquals(
                    "Exactly one lifecycle path may own finalization (iteration $iteration).",
                    1,
                    stopClaims.get(),
                )
                assertEquals(RecordingServiceStateMachine.State.STOPPING, machine.state)
                machine.stopCompleted()
                assertEquals(RecordingServiceStateMachine.State.IDLE, machine.state)
            }
        } finally {
            executor.shutdownNow()
        }
    }



    @Test
    fun duplicateOffhookNotificationsCannotCreateAnotherSessionOrChangeTheSelectedSim() {
        val machine = RecordingServiceStateMachine()
        assertTrue(machine.beginStart(request(slot = 0)))
        assertTrue(machine.recordingStarted())

        repeat(20) {
            assertFalse("A duplicate OFFHOOK must not create another session.", machine.beginStart(request(slot = 0)))
            assertFalse("A second SIM must not take over an active session.", machine.beginStart(request(slot = 1)))
            assertEquals(RecordingServiceStateMachine.State.RECORDING, machine.state)
            assertEquals(0, machine.activeSimSlotIndex)
        }

        assertTrue(machine.shouldStopFor(event(slot = 0, state = CallState.IDLE)))
        assertTrue(machine.beginStop())
        machine.stopCompleted()
        assertTrue(machine.beginStart(request(slot = 1)))
        assertEquals(1, machine.activeSimSlotIndex)
    }

    @Test
    fun simultaneousOffhookStartsHaveExactlyOneWinner() {
        val machine = RecordingServiceStateMachine()
        val contenders = 12
        val executor = Executors.newFixedThreadPool(contenders)
        val ready = CountDownLatch(contenders)
        val start = CountDownLatch(1)
        val accepted = AtomicInteger(0)

        try {
            val attempts = (0 until contenders).map { slot ->
                executor.submit {
                    ready.countDown()
                    check(start.await(5, TimeUnit.SECONDS))
                    if (machine.beginStart(request(slot = slot))) accepted.incrementAndGet()
                }
            }

            assertTrue(ready.await(5, TimeUnit.SECONDS))
            start.countDown()
            attempts.forEach { it.get(5, TimeUnit.SECONDS) }

            assertEquals("Only one concurrent start may own the service state.", 1, accepted.get())
            assertEquals(RecordingServiceStateMachine.State.STARTING, machine.state)
            assertTrue(machine.activeSimSlotIndex!! in 0 until contenders)
            assertFalse(machine.beginStart(request(slot = (machine.activeSimSlotIndex!! + 1) % contenders)))
        } finally {
            executor.shutdownNow()
        }
    }

    private fun request(
        slot: Int = 0,
        callState: CallState = CallState.OFFHOOK,
        consent: Boolean = true,
    ) = RecordingStartRequest(
        mode = RecordingMode.SHIZUKU_VOICE_CALL,
        callState = callState,
        simSlotIndex = slot,
        participantConsentConfirmed = consent,
    )

    private fun event(slot: Int, state: CallState) = CallStateEvent(
        simSlotIndex = slot,
        state = state,
        observedAtEpochMillis = 1L,
    )
    @Test
    fun externalProviderRecordingDoesNotInventASimSlotOrRequireOffhook() {
        val machine = RecordingServiceStateMachine()
        val request = RecordingStartRequest(
            mode = RecordingMode.EXTERNAL_PROVIDER,
            callState = CallState.IDLE,
            simSlotIndex = -1,
            participantConsentConfirmed = true,
            providerId = "test.external-provider",
            providerSampleRateHz = 16_000,
            providerChannelCount = 1,
            recordingAuthorizationConfirmed = true,
        )

        assertTrue(machine.beginStart(request))
        assertEquals(null, machine.activeSimSlotIndex)
        assertTrue(machine.recordingStarted())
        assertFalse(machine.shouldStopFor(event(slot = 0, state = CallState.IDLE)))
        assertTrue(machine.beginStop())
        machine.stopCompleted()
        assertEquals(RecordingServiceStateMachine.State.IDLE, machine.state)
    }

    @Test
    fun externalProviderStartRejectsMissingProviderIdentityOrAudioFormat() {
        val machine = RecordingServiceStateMachine()
        val request = RecordingStartRequest(
            mode = RecordingMode.EXTERNAL_PROVIDER,
            callState = CallState.IDLE,
            simSlotIndex = -1,
            participantConsentConfirmed = true,
            providerId = null,
            providerSampleRateHz = 16_000,
            providerChannelCount = 1,
            recordingAuthorizationConfirmed = true,
        )

        assertFalse(machine.beginStart(request))
        assertEquals(RecordingServiceStateMachine.State.IDLE, machine.state)
    }

    @Test
    fun providerRecordingAuthorizationCanBeSeparateFromParticipantConsentPolicy() {
        val machine = RecordingServiceStateMachine()
        val request = RecordingStartRequest(
            mode = RecordingMode.EXTERNAL_PROVIDER,
            callState = CallState.IDLE,
            simSlotIndex = -1,
            participantConsentConfirmed = false,
            providerId = "test.authorization-only-provider",
            providerSampleRateHz = 16_000,
            providerChannelCount = 1,
            recordingAuthorizationConfirmed = true,
        )

        assertTrue(machine.beginStart(request))
        assertTrue(machine.recordingStarted())
        assertTrue(machine.beginStop())
        machine.stopCompleted()
    }

}
