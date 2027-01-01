package com.apgs.core

enum class Capability { CAMERA, MICROPHONE }
enum class Presence { INSIDE, OUTSIDE, UNKNOWN }
enum class Match { ANY, ALL }

data class WifiTrigger(val ssid: String?, val bssids: Set<String>) {
    fun matches(w: WifiState.Connected): Boolean =
        if (bssids.isNotEmpty()) w.bssid in bssids else w.ssid == ssid
}
data class GeofenceTrigger(val lat: Double, val lng: Double, val radiusM: Double)

data class Premise(
    val id: String,
    val name: String,
    val wifi: WifiTrigger?,
    val geofence: GeofenceTrigger?,
    val match: Match,
    val blocks: Set<Capability>,
)

data class Policy(
    val premises: List<Premise>,
    val failClosed: Boolean = false,
    val enforceLocationOn: Boolean = true,
    val exitBufferM: Double = 20.0,
) {
    companion object { val EMPTY = Policy(emptyList()) }
}

data class Tuning(
    val wifiExitGraceMs: Long = 5_000,
    val startupGraceMs: Long = 30_000,
    val fixMaxAgeMs: Long = 60_000,
    val fixMaxAccuracyM: Double = 100.0,
    val outsideFixesToExit: Int = 2,
)

sealed interface WifiState {
    data class Connected(val ssid: String?, val bssid: String?) : WifiState
    data class NotConnected(val settlesAtMs: Long) : WifiState
    data object Unreadable : WifiState
}

sealed interface AgentEvent {
    data class WifiConnected(val ssid: String?, val bssid: String?) : AgentEvent
    data object WifiLost : AgentEvent
    data object WifiUnreadable : AgentEvent
    data class LocationFix(
        val lat: Double, val lng: Double, val accuracyM: Double, val mock: Boolean,
    ) : AgentEvent
    data class LocationServices(val on: Boolean) : AgentEvent
    data class PhoneCall(val active: Boolean) : AgentEvent
    data class PolicyLoaded(val policy: Policy) : AgentEvent
    data class Paused(val paused: Boolean) : AgentEvent
    data object Heartbeat : AgentEvent
}

data class GeoTrack(val presence: Presence = Presence.UNKNOWN, val outsideStreak: Int = 0)

data class AgentState(
    val policy: Policy,
    val wifi: WifiState,
    val tracks: Map<String, GeoTrack> = emptyMap(),
    val lastFixAtMs: Long? = null,
    val locationOn: Boolean = true,
    val inCall: Boolean = false,
    val paused: Boolean = false,
    val insideIds: Set<String> = emptySet(),
)

data class Decision(
    val insideIds: Set<String>,
    val block: Set<Capability>,
    val failClosed: Boolean,
    val recheckAtMs: Long?,
)
