package com.apgs.core

interface CapabilityControl {
    val capability: Capability
    fun isBlocked(): Boolean
    fun setBlocked(blocked: Boolean)
}

fun interface EventSink {
    fun log(type: String, details: String)
}
