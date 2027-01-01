package com.apgs.core

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

object Geo {
    private const val EARTH_RADIUS_M = 6_371_000.0

    fun distanceM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2).pow(2)
        return 2 * EARTH_RADIUS_M * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }
}

fun GeoTrack.next(distanceM: Double, fence: GeofenceTrigger, bufferM: Double, needed: Int): GeoTrack =
    when {
        distanceM <= fence.radiusM -> GeoTrack(Presence.INSIDE, 0)
        distanceM > fence.radiusM + bufferM -> {
            val streak = outsideStreak + 1
            if (streak >= needed) GeoTrack(Presence.OUTSIDE, streak) else copy(outsideStreak = streak)
        }
        else -> copy(outsideStreak = 0) // between radius and radius + buffer: no change
    }
