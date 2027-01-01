package com.apgs.core

fun anyOf(signals: List<Presence>): Presence = when {
    Presence.INSIDE in signals -> Presence.INSIDE
    Presence.UNKNOWN in signals || signals.isEmpty() -> Presence.UNKNOWN
    else -> Presence.OUTSIDE
}

fun allOf(signals: List<Presence>): Presence = when {
    Presence.OUTSIDE in signals -> Presence.OUTSIDE
    Presence.UNKNOWN in signals || signals.isEmpty() -> Presence.UNKNOWN
    else -> Presence.INSIDE
}
