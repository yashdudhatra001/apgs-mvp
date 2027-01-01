package com.apgs.core

import com.apgs.core.Presence.INSIDE
import com.apgs.core.Presence.OUTSIDE
import com.apgs.core.Presence.UNKNOWN
import org.junit.Assert.assertEquals
import org.junit.Test

class GeoTest {
    private val fence = GeofenceTrigger(lat = 23.0225, lng = 72.5714, radiusM = 50.0)

    private fun GeoTrack.after(vararg distances: Double): GeoTrack =
        distances.fold(this) { track, d -> track.next(d, fence, bufferM = 20.0, needed = 2) }

    private val inside = GeoTrack(INSIDE)

    @Test
    fun `distance to the same point is zero`() =
        assertEquals(0.0, Geo.distanceM(fence.lat, fence.lng, fence.lat, fence.lng), 0.0)

    @Test
    fun `distance is right to 10 cm at 50 m`() {
        // On a sphere of radius 6,371,000 m, one degree of latitude is 111,194.93 m.
        val north = fence.lat + 50.0 / 111_194.93
        assertEquals(50.0, Geo.distanceM(fence.lat, fence.lng, north, fence.lng), 0.1)
    }

    @Test
    fun `a degree of longitude is half as long at 60 degrees north`() {
        val equator = Geo.distanceM(0.0, 0.0, 0.0, 0.001)
        val north = Geo.distanceM(60.0, 0.0, 60.0, 0.001)
        assertEquals(equator / 2, north, 0.01)
    }

    @Test
    fun `distance works across the date line`() =
        assertEquals(222.4, Geo.distanceM(0.0, 179.999, 0.0, -179.999), 0.1)

    @Test
    fun `one fix within the radius means inside`() {
        assertEquals(INSIDE, GeoTrack().after(30.0).presence)
        assertEquals("exactly on the radius", INSIDE, GeoTrack().after(50.0).presence)
    }

    @Test
    fun `the buffer zone keeps the previous answer`() {
        assertEquals(INSIDE, inside.after(60.0, 60.0, 60.0).presence)
        assertEquals(OUTSIDE, GeoTrack(OUTSIDE, 2).after(60.0).presence)
        assertEquals(UNKNOWN, GeoTrack().after(60.0).presence)
        assertEquals("exactly on the buffer edge", INSIDE, inside.after(70.0, 70.0).presence)
    }

    @Test
    fun `leaving needs two fixes in a row`() {
        assertEquals(INSIDE, inside.after(90.0).presence)
        assertEquals(OUTSIDE, inside.after(90.0, 90.0).presence)
    }

    @Test
    fun `a stray fix does not count towards a later exit`() {
        assertEquals("back inside", INSIDE, inside.after(500.0, 5.0, 500.0).presence)
        assertEquals("back in the buffer", INSIDE, inside.after(500.0, 60.0, 500.0).presence)
    }
}
