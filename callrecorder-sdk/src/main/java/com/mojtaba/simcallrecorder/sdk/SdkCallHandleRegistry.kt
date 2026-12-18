package com.mojtaba.simcallrecorder.sdk

import com.mojtaba.simcallrecorder.domain.model.CallState
import java.util.concurrent.ConcurrentHashMap

/**
 * Keeps telephony routing details inside the SDK. A handle is an opaque in-process capability;
 * only the SDK can resolve it to the internal slot required by the foreground service.
 */
internal class SdkCallHandleRegistry {
    private val handlesByInternalSlot = ConcurrentHashMap<Int, SdkCallHandle>()
    private val activeSlotsByHandle = ConcurrentHashMap<SdkCallHandle, Int>()

    fun record(internalSlotIndex: Int, state: CallState): SdkCallHandle {
        // Retire the handle on IDLE. A later call on the same slot receives a fresh capability,
        // so an old handle can never become valid again for a different call.
        val handle = if (state == CallState.IDLE) {
            handlesByInternalSlot.remove(internalSlotIndex) ?: SdkCallHandle()
        } else {
            handlesByInternalSlot.computeIfAbsent(internalSlotIndex) { SdkCallHandle() }
        }
        if (state == CallState.OFFHOOK && internalSlotIndex >= 0) {
            activeSlotsByHandle[handle] = internalSlotIndex
        } else {
            activeSlotsByHandle.remove(handle)
        }
        return handle
    }

    fun activeInternalSlot(handle: SdkCallHandle): Int? = activeSlotsByHandle[handle]

    fun clear() {
        activeSlotsByHandle.clear()
        handlesByInternalSlot.clear()
    }
}
