package com.apgs.core

import org.junit.Assert.assertEquals
import org.junit.Test

class CapabilityTest {
    @Test
    fun `the MVP governs exactly the camera and the microphone`() {
        assertEquals(listOf("CAMERA", "MICROPHONE"), Capability.entries.map { it.name })
    }
}
