package com.mojtaba.simcallrecorder.sdk

import com.mojtaba.simcallrecorder.domain.model.CallState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SdkCallHandleRegistryTest {
    @Test
    fun handleIsStableOpaqueAndDistinctAcrossInternalSlots() {
        val registry = SdkCallHandleRegistry()
        val first = registry.record(1, CallState.RINGING)
        val sameSlot = registry.record(1, CallState.OFFHOOK)
        val second = registry.record(0, CallState.OFFHOOK)

        assertSame(first, sameSlot)
        assertNotEquals(first, second)
        assertEquals("SdkCallHandle", first.toString())
        assertTrue(!first.toString().contains("1"))
    }

    @Test
    fun onlyOffhookCallCanResolveToAnInternalSlotAndIdleRetiresTheHandle() {
        val registry = SdkCallHandleRegistry()
        val firstCall = registry.record(0, CallState.RINGING)

        assertNull(registry.activeInternalSlot(firstCall))
        registry.record(0, CallState.OFFHOOK)
        assertEquals(0, registry.activeInternalSlot(firstCall))
        registry.record(0, CallState.IDLE)
        assertNull(registry.activeInternalSlot(firstCall))

        val secondCall = registry.record(0, CallState.OFFHOOK)
        assertNotEquals(firstCall, secondCall)
        assertNull(registry.activeInternalSlot(firstCall))
        assertEquals(0, registry.activeInternalSlot(secondCall))
    }

    @Test
    fun unknownSlotNeverBecomesAStartableCall() {
        val registry = SdkCallHandleRegistry()
        val handle = registry.record(-1, CallState.OFFHOOK)

        assertNull(registry.activeInternalSlot(handle))
    }

    @Test
    fun clearingObserverStateInvalidatesPreviouslyIssuedHandles() {
        val registry = SdkCallHandleRegistry()
        val handle = registry.record(0, CallState.OFFHOOK)

        registry.clear()

        assertNull(registry.activeInternalSlot(handle))
        assertNotEquals(handle, registry.record(0, CallState.OFFHOOK))
    }
}
