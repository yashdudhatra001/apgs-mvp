package com.apgs.core

import com.apgs.core.Presence.INSIDE
import com.apgs.core.Presence.OUTSIDE
import com.apgs.core.Presence.UNKNOWN
import org.junit.Assert.assertEquals
import org.junit.Test

class PresenceTest {
    private data class Row(val wifi: Presence, val geofence: Presence, val any: Presence, val all: Presence)

    // Spec section 4.4, with both orders written out.
    private val table = listOf(
        Row(INSIDE, INSIDE, any = INSIDE, all = INSIDE),
        Row(INSIDE, OUTSIDE, any = INSIDE, all = OUTSIDE),
        Row(INSIDE, UNKNOWN, any = INSIDE, all = UNKNOWN),
        Row(OUTSIDE, INSIDE, any = INSIDE, all = OUTSIDE),
        Row(OUTSIDE, OUTSIDE, any = OUTSIDE, all = OUTSIDE),
        Row(OUTSIDE, UNKNOWN, any = UNKNOWN, all = OUTSIDE),
        Row(UNKNOWN, INSIDE, any = INSIDE, all = UNKNOWN),
        Row(UNKNOWN, OUTSIDE, any = UNKNOWN, all = OUTSIDE),
        Row(UNKNOWN, UNKNOWN, any = UNKNOWN, all = UNKNOWN),
    )

    @Test
    fun `ANY follows the truth table`() =
        table.forEach { assertEquals("$it", it.any, anyOf(listOf(it.wifi, it.geofence))) }

    @Test
    fun `ALL follows the truth table`() =
        table.forEach { assertEquals("$it", it.all, allOf(listOf(it.wifi, it.geofence))) }

    @Test
    fun `a single signal is used directly`() = Presence.entries.forEach {
        assertEquals(it, anyOf(listOf(it)))
        assertEquals(it, allOf(listOf(it)))
    }

    @Test
    fun `no signals means unknown`() {
        assertEquals(UNKNOWN, anyOf(emptyList()))
        assertEquals(UNKNOWN, allOf(emptyList()))
    }
}
