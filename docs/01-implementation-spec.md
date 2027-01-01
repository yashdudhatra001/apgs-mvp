# APGS PoC Agent: Implementation Specification

**Project:** AI Privacy Governance System (APGS), Phase 0 / Proof of Concept  
**Team:** Monika Katiyar, Yash Dudhatra  
**Version:** 1.0 (draft for team review), December 2026  
**Companion:** [Architecture and Decisions](02-architecture-and-decisions.md), which explains *why* each choice was made

> Confidential - AI Privacy Governance Research. © 2026 Monika Katiyar. All Rights Reserved.

---

## How to use this document

This is the build manual. It says what the app must do, how it decides, and the order to build it in. The work is cut into 17 slices (S00 to S16). Each slice is small enough to understand in one sitting, and each ends with a check that proves it works.

| If you want to… | Read |
|---|---|
| Understand the app in five minutes | Sections 1, 2 and 4 |
| Start coding | Section 10, one slice at a time |
| Fix something that is not working | Section 12 |
| Run the tests | Section 11 and the commands in Section 13 |
| Know why something is done this way | The companion document |

**The one rule:** do not start a slice until the previous slice in its track passes its "Done when" check. When something breaks, the fault is then almost always in the slice you just added.

---

## 1. What we are building

An Android app, installed as **Device Owner** on company-owned test phones. It watches two signals, the connected Wi-Fi network and the phone's location. While the phone is inside a governed premise, the app turns off the camera and microphone for every app. When the phone leaves, it turns them back on.

```mermaid
flowchart LR
  subgraph IN["Signals"]
    W["Wi-Fi<br/>BSSID / SSID"]
    L["Location<br/>GPS + network"]
    C["Phone calls"]
  end
  P["Policy<br/>(JSON)"]
  subgraph CORE["Decision core (pure Kotlin)"]
    R["Reducer<br/>remember the facts"]
    E["Evaluator<br/>inside or not?"]
    F["Enforcer<br/>make it so"]
  end
  subgraph OUT["Android"]
    CAM["Camera<br/>off / on"]
    MIC["Microphone<br/>off / on"]
    LOG["Event log +<br/>notification"]
  end
  W --> R
  L --> R
  C --> R
  P --> R
  R --> E --> F
  F --> CAM
  F --> MIC
  F --> LOG
```

**In scope:** camera and microphone, block or allow, Wi-Fi and geofence triggers, one policy file, 2 to 5 Android phones.  
**Out of scope:** everything listed as out of scope in Section 4 of the problem statement. iOS stays a written feasibility note.

---

## 2. What changed from the problem statement

Before writing this spec, the draft's technical assumptions were checked against the Android source code: mainly Android 15, plus parts of 10, 11 and 14. The companion document, Section 7, lists what was read. Most assumptions held. These did not, and the spec follows the corrected version.

| # | The draft says | What Android does | What we do |
|---|---|---|---|
| C1 | Force-stop the app while inside (TC-13) | Settings disables **Force stop** for an active device admin, and Android ignores force-stop requests for a Device Owner app. The test cannot be run. | TC-13 crashes the process instead (`adb shell am crash`) and checks that the block stays and the agent restarts. |
| C2 | Block the mic with `DISALLOW_UNMUTE_MICROPHONE` **and** `setMicrophoneMute(true)` | The restriction mutes the mic by itself. While it is active, Android also ignores requests to unmute. If the app sets both and releases them in the wrong order, the mic stays muted. | Use the restriction only. One switch, one state. |
| C3 | Recording "is blocked" | The mute is applied at the audio hardware layer. Apps can still press Record, and they should get **silence**, not an error. | TC-07 plays the file back and checks for silence. "Recording fails" is not the expected result. |
| C4 | Emergency calls must always work (open question 1) | The restriction stays in force during emergency calls. The call connects, but **the other side cannot hear the caller**. | The agent releases the mic during phone calls, including emergency calls. This is a safety requirement (FR-6), not an option. |
| C5 | Location off affects the geofence | Android also hides the Wi-Fi name and BSSID when location is off, so **both** triggers go blind. | The agent turns location on and locks the setting. Fail-closed is the backup. |
| C6 | Wi-Fi exit restores in ≤ 10 s, with `match: ANY` | With `ANY`, the geofence can still say "inside" after Wi-Fi drops, so the block correctly stays. | Wi-Fi timing is measured with a Wi-Fi-only test policy. Section 5.4 has one policy per test type. |
| C7 | Restore only when "confirmed outside" | A yes/no design cannot express "I don't know". Example: GPS lost indoors, then Wi-Fi switched off. | Every signal has three values: inside, outside, **unknown**. Unknown never changes the current state. |
| C8 | On enable, grant permissions and start the service | The `dpm` command makes the app a device admin first and Device Owner second. Code in `onEnabled` can run too early and crash. | Setup runs from an `ensureProvisioned()` step that is safe to repeat, on app open and on service start. |
| C9 | BSSID is unique and much harder to fake | A BSSID can be copied with the right equipment. What makes our check strong is the BSSID **plus** the network password. | Match on BSSID, use WPA2/WPA3 on the premise network, and list cloned access points as a known limit. |
| C10 | Two policy formats (Section 5 and Section 14.4) | n/a | Section 14.4 is the official format, with one optional addition. `on_exit` is dropped, since restoring is the only behaviour. |

> **How sure are we?** C1 to C5 and C8 come from reading Android's source, not from a phone. Vendors can change this behaviour. Slices S01 to S03 and S13 confirm each one on real devices.

---

## 3. Requirements

### 3.1 Functional

| ID | The agent must… | Proven by |
|---|---|---|
| FR-1 | Block the camera for all apps while inside a premise whose policy blocks it | TC-03, 05, 06 |
| FR-2 | Mute the microphone for all apps while inside a premise whose policy blocks it, or document exactly where this fails | TC-07, 24 |
| FR-3 | Detect the premise by connected Wi-Fi (BSSID, or SSID when no BSSID is listed) | TC-03, 04, 17 |
| FR-4 | Detect the premise by geofence with an exit buffer | TC-08, 09, 10 |
| FR-5 | Restore both capabilities automatically, and only when the evidence says "outside" | TC-04, 09, 15 |
| FR-6 | **Safety:** release the microphone during any cellular phone call, then block it again afterwards | TC-22, 23 |
| FR-7 | Keep the correct state after a reboot or an app crash | TC-11, 12, 13 |
| FR-8 | Load the policy from the app, or from an override file, and reject a bad file without losing the good one | S06 tests |
| FR-9 | Keep location services on, and optionally block everything if they are off | TC-16, 25 |
| FR-10 | Show a notification naming the premise, and a status screen | TC-03, S14 |
| FR-11 | Log every enter, exit, block and restore with a timestamp | All TCs |

### 3.2 Non-functional

| ID | Requirement | Target |
|---|---|---|
| NFR-1 | Wi-Fi reaction time, entry and exit | ≤ 10 s |
| NFR-2 | Geofence reaction time, entry and exit | ≤ 60 s |
| NFR-3 | False blocks outside the premise during test runs | 0 |
| NFR-4 | Survives 8 to 12 hours in the background | Service alive, battery use recorded |
| NFR-5 | No data leaves the device | The app does not request the `INTERNET` permission |
| NFR-6 | Decision logic can be tested without a phone | Core tests run on a laptop in seconds |

---

## 4. How the agent decides

This section is the heart of the app. Everything else delivers facts to it or carries out its answer.

### 4.1 Every signal has three answers

| Answer | Meaning |
|---|---|
| `INSIDE` | We have good evidence that the phone is in the premise |
| `OUTSIDE` | We have good evidence that it is not |
| `UNKNOWN` | We cannot tell right now |

**`UNKNOWN` never changes anything.** If the phone was inside, it stays blocked. If it was outside, it stays open. This single rule prevents both false restores and false blocks.

### 4.2 Wi-Fi signal

| Situation | Answer |
|---|---|
| Connected, and the BSSID is in the policy list | `INSIDE` |
| Connected, no BSSIDs are listed, and the SSID matches | `INSIDE` |
| Connected to any other network | `OUTSIDE` |
| Not connected, for less than 5 seconds | `UNKNOWN` (may be switching access points) |
| Not connected, for 5 seconds or more | `OUTSIDE` |
| Agent just started and Wi-Fi has not reported yet, for up to 30 seconds | `UNKNOWN` (phone may still be reconnecting after a reboot) |
| Connected, but Android hides the name and BSSID | `UNKNOWN` |

When the policy lists BSSIDs, the SSID is ignored. A fake network with the right name but the wrong BSSID therefore counts as `OUTSIDE`.

### 4.3 Geofence signal

```
        centre ───────── radius ───── radius + buffer ─────────►  distance
          │    INSIDE      │   no change    │   OUTSIDE after 2 fixes in a row
```

| Situation | Answer |
|---|---|
| Distance ≤ radius | `INSIDE` at once |
| Between radius and radius + buffer | Keep the previous answer (stops flicker at the edge) |
| Distance > radius + buffer, first fix | Keep the previous answer |
| Distance > radius + buffer, second fix in a row | `OUTSIDE` |
| No usable fix in the last 60 seconds | `UNKNOWN`, and exit counting starts again from zero |
| Fix with accuracy worse than 100 m | Ignored completely |
| Phone has just joined the premise Wi-Fi | Any earlier `OUTSIDE` answer is forgotten and becomes `UNKNOWN` |

The last rule matters. Someone who walks in, joins the Wi-Fi and switches it off a few seconds later would otherwise be unlocked by a GPS fix taken in the car park.

### 4.4 Combining the two

| Wi-Fi | Geofence | `match: ANY` | `match: ALL` |
|---|---|---|---|
| `INSIDE` | `INSIDE` | `INSIDE` | `INSIDE` |
| `INSIDE` | `OUTSIDE` | `INSIDE` | `OUTSIDE` |
| `INSIDE` | `UNKNOWN` | `INSIDE` | `UNKNOWN` |
| `OUTSIDE` | `OUTSIDE` | `OUTSIDE` | `OUTSIDE` |
| `OUTSIDE` | `UNKNOWN` | `UNKNOWN` | `OUTSIDE` |
| `UNKNOWN` | `UNKNOWN` | `UNKNOWN` | `UNKNOWN` |

The table is symmetric: swapping the two columns gives the same result. If a premise has only one trigger, that trigger's answer is used directly. `ANY` is recommended. `ALL` may never block in a building where GPS does not work.

### 4.5 Premise state

```mermaid
stateDiagram-v2
  direction LR
  Outside --> Inside: signals say INSIDE
  Inside --> Outside: signals say OUTSIDE
  Outside --> Outside: UNKNOWN
  Inside --> Inside: UNKNOWN
```

The set of premises the phone is inside is saved to storage **before** any restriction is changed. After a crash or reboot the agent starts from that saved answer.

### 4.6 From state to restrictions

Apply these steps in order:

1. Collect the `restrictions` of every premise the phone is inside. If any premise blocks a capability, it is blocked.
2. If `fail_closed` is true and location services are off, add the restrictions of **all** premises.
3. If a cellular phone call is active, remove the microphone from the list (FR-6).
4. If a tester pressed *Release all restrictions*, the list is empty until they press *Resume*.

The **Enforcer** then compares this list with the phone's *actual* state and changes only what differs.

### 4.7 Timing constants

These live in code (`Tuning`), not in the policy file.

| Constant | Value | Effect |
|---|---|---|
| Wi-Fi exit grace | 5 s | Uses half of the 10 s exit budget to ride out access-point switching |
| Start-up grace | 30 s | Time allowed for Wi-Fi to reconnect after boot |
| Location interval | 10 s | How often we ask for a fix |
| Fixes needed to exit | 2 | One stray GPS reading cannot unlock the camera |
| Maximum fix age | 60 s | Older than this counts as no information |
| Maximum accuracy error | 100 m | Worse than this is ignored |
| Heartbeat | 15 s | Re-check, and repair the state if something else changed it |

### 4.8 Worked examples

Use these to check your understanding, and as the list of tests for S07 and S08.

| # | Story | Result |
|---|---|---|
| E1 | Phone joins the premise Wi-Fi | Blocked at once |
| E2 | Wi-Fi drops for 2 s while walking between access points | Stays blocked |
| E3 | Wi-Fi-only policy, user leaves | Restored 5 s after Wi-Fi is lost |
| E4 | `ANY` policy, Wi-Fi drops, GPS still says 5 m from centre | Stays blocked |
| E5 | Last GPS fix was outdoors, user walks in, joins Wi-Fi, and turns Wi-Fi off 3 minutes later | Stays blocked. The old GPS fix is stale, so it is `UNKNOWN`, not `OUTSIDE`. |
| E6 | One GPS fix jumps 500 m away, and the next is back at 5 m | Stays blocked |
| E7 | Reboot inside the premise | Stays blocked while Wi-Fi reconnects |
| E8 | Switched off inside, carried away, switched on elsewhere (Wi-Fi-only policy) | Restored 30 s after the agent starts |
| E9 | Phone call while inside | Camera stays blocked, mic released, then blocked again after the call |
| E10 | Fake network with the right name and the wrong BSSID | Not blocked |
| E11 | User walks in, joins Wi-Fi, and turns Wi-Fi off 10 seconds later | Stays blocked until two new fixes say `OUTSIDE` |

---

## 5. Policy file

### 5.1 Format

```json
{
  "version": 1,
  "fail_closed": false,
  "enforce_location_on": true,
  "geofence_exit_buffer_m": 20,
  "premises": [
    {
      "policy_id": "premise-lab-01",
      "premise_name": "APGS Test Lab",
      "triggers": {
        "wifi": {
          "ssid": "APGS-SECURE-ZONE",
          "bssid": ["a4:2b:b0:12:34:56", "a4:2b:b0:12:34:57"]
        },
        "geofence": { "lat": 23.0225, "lng": 72.5714, "radius_m": 50 }
      },
      "match": "ANY",
      "restrictions": { "camera": "BLOCK", "microphone": "BLOCK" }
    }
  ]
}
```

### 5.2 Fields

| Field | Required | Rule |
|---|---|---|
| `version` | yes | Must be `1` |
| `fail_closed` | no, default `false` | Block everything while location services are off |
| `enforce_location_on` | no, default `true` | **New.** The agent turns location on and locks the setting. Set to `false` only for tests that need location off. |
| `geofence_exit_buffer_m` | no, default `20` | 0 to 500 |
| `premises[]` | yes | At least one |
| `policy_id` | yes | Unique, not empty |
| `premise_name` | yes | Shown to the user |
| `triggers.wifi.bssid[]` | one of `bssid` / `ssid` | Format `aa:bb:cc:dd:ee:ff`. Stored in lower case. List **every** band and access point. |
| `triggers.wifi.ssid` | one of `bssid` / `ssid` | Exact match, case-sensitive |
| `triggers.geofence` | at least one trigger | `lat` -90 to 90, `lng` -180 to 180, `radius_m` 50 or more |
| `match` | no, default `ANY` | `ANY` or `ALL` |
| `restrictions.camera`, `.microphone` | at least one | `BLOCK` or `ALLOW`. A missing field means `ALLOW`. |

Google recommends a geofence radius of at least 100 m. Start with 100 m in the first outdoor tests, then try 50 m and record the difference.

### 5.3 Loading rules

1. If the override file `policy.json` exists in app storage, try it first.
2. If it is missing, use the bundled `assets/policy.json`.
3. If a file is invalid, log `POLICY_REJECTED` with **every** problem found, and keep the policy already in use. At start-up, fall back to the bundled one.
4. Unknown fields produce a warning in the log, not an error.
5. An error message names the exact place, for example `premises[0].triggers.geofence.radius_m: must be 50 or more, was 5`.

### 5.4 Test policies

Keep these in a `policies/` folder in the repo. Each is the file above with only the listed change.

| File | Change | Used for |
|---|---|---|
| `any.json` | As shown above | TC-05 to 07, 11 to 15, 18 to 20 |
| `wifi-only.json` | Remove `geofence` | TC-03, 04, 17 |
| `geofence-only.json` | Remove `wifi` | TC-08, 09, 10 |
| `all.json` | `"match": "ALL"` | Comparison runs for research question 3 |
| `fail-closed.json` | `"fail_closed": true`, `"enforce_location_on": false` | TC-16, first half |
| `fail-open.json` | `"enforce_location_on": false` | TC-16, second half |

---

## 6. Project layout

Two Gradle modules. `:core` knows nothing about Android. `:app` connects the core to the phone.

```
apgs-mvp/
├── core/                              pure Kotlin, no Android imports possible
│   └── src/main/kotlin/com/apgs/core/
│       ├── Model.kt                   policy, facts, events, decision
│       ├── Geo.kt                     distance, geofence tracking
│       ├── Presence.kt                three-valued ANY / ALL
│       ├── Reducer.kt                 event -> updated facts
│       ├── PolicyEvaluator.kt         facts -> decision
│       ├── CallRule.kt                is a phone call active?
│       ├── Ports.kt                   interfaces that :app implements
│       ├── Enforcer.kt                decision -> actual state
│       └── GovernanceEngine.kt        ties the above together
├── app/
│   ├── src/main/assets/policy.json
│   ├── src/main/res/xml/device_admin.xml
│   ├── src/debug/AndroidManifest.xml  testOnly flag (debug builds only)
│   └── src/main/java/com/apgs/poc/
│       ├── ApgsApp.kt                 creates and connects all objects
│       ├── AdminReceiver.kt           device admin entry point
│       ├── WakeReceiver.kt            boot, app update, phone calls
│       ├── GovernanceService.kt       always-on foreground service
│       ├── device/                    Provisioner, CameraControl, MicrophoneControl
│       ├── sensing/                   WifiMonitor, LocationMonitor, CallMonitor
│       ├── data/                      PolicyParser, PolicyRepository, PrefsInsideStore, EventLog
│       └── ui/MainActivity.kt         status screen
├── policies/                          test policies from Section 5.4
├── tools/                             ADB helper scripts from Section 13
└── docs/                              this document and its companion
```

### Who does what

| Component | One job | Must not |
|---|---|---|
| `Reducer` | Turn an event into updated facts | Decide anything |
| `PolicyEvaluator` | Turn facts into a decision | Remember anything or touch Android |
| `Enforcer` | Make the phone match the decision | Know why |
| `GovernanceEngine` | Run the three above in order, save state, log conclusions | Import Android |
| `WifiMonitor`, `LocationMonitor`, `CallMonitor` | Report what Android says as events | Judge inside or outside |
| `GovernanceService` | Stay alive, own the thread, pass events to the engine | Contain rules |
| `MainActivity` | Show the latest snapshot | Call device policy APIs directly |

---

## 7. Android details that must be right

These are the places where a small mistake causes a confusing bug. The snippets compile against the Android 15 (API 35) platform. They have not been run on a phone yet.

### 7.1 Manifest

```xml
<manifest xmlns:android="http://schemas.android.com/apk/res/android">

    <uses-permission android:name="android.permission.ACCESS_FINE_LOCATION" />
    <uses-permission android:name="android.permission.ACCESS_COARSE_LOCATION" />
    <uses-permission android:name="android.permission.ACCESS_BACKGROUND_LOCATION" />
    <uses-permission android:name="android.permission.ACCESS_WIFI_STATE" />
    <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_LOCATION" />
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
    <uses-permission android:name="android.permission.RECEIVE_BOOT_COMPLETED" />
    <uses-permission android:name="android.permission.READ_PHONE_STATE" />

    <application
        android:name=".ApgsApp"
        android:allowBackup="false"
        android:label="APGS PoC Agent">

        <activity android:name=".ui.MainActivity" android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>

        <receiver
            android:name=".AdminReceiver"
            android:directBootAware="true"
            android:exported="true"
            android:permission="android.permission.BIND_DEVICE_ADMIN">
            <meta-data
                android:name="android.app.device_admin"
                android:resource="@xml/device_admin" />
            <intent-filter>
                <action android:name="android.app.action.DEVICE_ADMIN_ENABLED" />
            </intent-filter>
        </receiver>

        <receiver
            android:name=".WakeReceiver"
            android:directBootAware="true"
            android:exported="false">
            <intent-filter>
                <action android:name="android.intent.action.LOCKED_BOOT_COMPLETED" />
                <action android:name="android.intent.action.BOOT_COMPLETED" />
                <action android:name="android.intent.action.MY_PACKAGE_REPLACED" />
                <action android:name="android.intent.action.PHONE_STATE" />
            </intent-filter>
        </receiver>

        <service
            android:name=".GovernanceService"
            android:directBootAware="true"
            android:exported="false"
            android:foregroundServiceType="location" />
    </application>
</manifest>
```

`src/debug/AndroidManifest.xml` adds only `<application android:testOnly="true" />`. It allows the emergency cleanup command in Section 13, and it is why install needs `adb install -t`.

`res/xml/device_admin.xml` must declare the camera policy. Without it, `setCameraDisabled` throws an exception on Android 10:

```xml
<device-admin xmlns:android="http://schemas.android.com/apk/res/android">
    <uses-policies>
        <disable-camera />
    </uses-policies>
</device-admin>
```

Three points to notice:

- **No `INTERNET` permission.** Anyone can check that the agent cannot send data.
- **`directBootAware`** on the receivers and the service. After a reboot the mic restriction is active *before* the first unlock. The agent must be able to run then, or an emergency call from the lock screen would be silent.
- **`WakeReceiver` is not exported.** Android can still deliver system broadcasts to it, and other apps cannot fake them.

### 7.2 Provisioning

`ensureProvisioned()` calls the functions below. Every call is safe to repeat. Run it when the app opens and before the service starts, never in `AdminReceiver.onEnabled` (see C8).

```kotlin
inline fun <reified T : Any> Context.service(): T = checkNotNull(getSystemService(T::class.java))

class Provisioner(private val context: Context) {
    private val dpm = context.service<DevicePolicyManager>()
    private val admin = AdminReceiver.component(context)

    fun isDeviceOwner() = dpm.isDeviceOwnerApp(context.packageName)

    /** Safe to call as often as you like. Returns false if the app is not Device Owner yet. */
    fun ensureProvisioned(lockLocationOn: Boolean): Boolean {
        if (!isDeviceOwner()) return false
        grantPermissions()
        enforceLocation(lockLocationOn)
        return true
    }

    private fun grantPermissions() {
        val wanted = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            add(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            add(Manifest.permission.READ_PHONE_STATE)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        wanted.forEach {
            dpm.setPermissionGrantState(admin, context.packageName, it, DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED)
        }
    }

    private fun enforceLocation(enforce: Boolean) {
        if (enforce) {
            if (Build.VERSION.SDK_INT >= 30) dpm.setLocationEnabled(admin, true)
            else @Suppress("DEPRECATION") dpm.setSecureSetting(
                admin, Settings.Secure.LOCATION_MODE, Settings.Secure.LOCATION_MODE_HIGH_ACCURACY.toString())
            dpm.addUserRestriction(admin, UserManager.DISALLOW_CONFIG_LOCATION)
        } else {
            dpm.clearUserRestriction(admin, UserManager.DISALLOW_CONFIG_LOCATION)
        }
    }

    @Suppress("DEPRECATION")
    fun removeDeviceOwner() = dpm.clearDeviceOwnerApp(context.packageName)
}
```

### 7.3 Camera and microphone switches

```kotlin
class CameraControl(private val dpm: DevicePolicyManager, private val admin: ComponentName) : CapabilityControl {
    override val capability = Capability.CAMERA
    override fun isBlocked() = dpm.getCameraDisabled(admin)
    override fun setBlocked(blocked: Boolean) = dpm.setCameraDisabled(admin, blocked)
}

class MicrophoneControl(private val dpm: DevicePolicyManager, private val admin: ComponentName) : CapabilityControl {
    private val key = UserManager.DISALLOW_UNMUTE_MICROPHONE
    override val capability = Capability.MICROPHONE
    override fun isBlocked() = dpm.getUserRestrictions(admin).getBoolean(key)
    override fun setBlocked(blocked: Boolean) =
        if (blocked) dpm.addUserRestriction(admin, key) else dpm.clearUserRestriction(admin, key)
}
```

- Never call `AudioManager.setMicrophoneMute()` anywhere in the app (see C2).
- Android applies the restriction to the audio system a moment later, not instantly. Check `AudioManager.isMicrophoneMute` on the *next heartbeat*, and log an `ERROR` if it does not match. Do not check it on the line after setting it.

### 7.4 Phone calls

```mermaid
sequenceDiagram
  participant A as Android
  participant W as WakeReceiver
  participant S as Service / CallMonitor
  participant E as Engine
  participant M as Microphone
  Note over M: Blocked (inside premise)
  A->>W: PHONE_STATE broadcast
  W->>S: start service (also wakes a dead process)
  S->>S: cellular call, not an app call?
  S->>E: PhoneCall(active = true)
  E->>M: release
  Note over M: Caller can be heard
  loop every second during the call
    S->>S: check again
  end
  S->>E: PhoneCall(active = false)
  E->>M: block again
```

```kotlin
class CallMonitor(context: Context, private val handler: Handler, private val post: (AgentEvent) -> Unit) {
    private val telephony = context.service<TelephonyManager>()
    private val telecom = context.service<TelecomManager>()
    private var active = false
    private val poll = Runnable { check() }

    @SuppressLint("MissingPermission")
    fun check() {
        handler.removeCallbacks(poll)
        @Suppress("DEPRECATION")
        val phone = when (telephony.callState) {
            TelephonyManager.CALL_STATE_OFFHOOK -> PhoneState.OFFHOOK
            TelephonyManager.CALL_STATE_RINGING -> PhoneState.RINGING
            else -> PhoneState.IDLE
        }
        val now = nextCallActive(active, phone, telecom.isInManagedCall)
        if (now != active) { active = now; post(AgentEvent.PhoneCall(now)) }
        if (phone != PhoneState.IDLE) handler.postDelayed(poll, 1_000)
    }
}
```

Why it is written this way:

- **WhatsApp and Meet calls can also trigger the phone-state broadcast.** `isInManagedCall` separates real phone calls from app calls. App calls stay muted.
- **A second incoming call changes the state to `RINGING` during an active call.** The rule in `nextCallActive` keeps the mic open in that case.
- **A phone call started during an app call sends no new broadcast.** This is why the monitor checks every second until the phone is idle.
- During a cellular call, Android itself silences microphone capture by ordinary apps, so releasing the mic opens only a small gap. Assistant and accessibility apps have some exceptions.

### 7.5 Wi-Fi monitor

```kotlin
class WifiMonitor(context: Context, private val handler: Handler, private val post: (AgentEvent) -> Unit) {
    private val cm = context.service<ConnectivityManager>()
    private val wm = context.applicationContext.service<WifiManager>()
    private var current: Network? = null
    private var callback: ConnectivityManager.NetworkCallback? = null

    fun start() {
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        callback = newCallback().also { cm.registerNetworkCallback(request, it, handler) }
    }
    fun stop() { callback?.let(cm::unregisterNetworkCallback); callback = null }
    fun restart() { stop(); start() }

    private fun newCallback() =
        if (Build.VERSION.SDK_INT >= 31) {
            object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
                override fun onCapabilitiesChanged(n: Network, c: NetworkCapabilities) = connected(n, c.transportInfo as? WifiInfo)
                override fun onLost(n: Network) = lost(n)
            }
        } else {
            object : ConnectivityManager.NetworkCallback() {
                @Suppress("DEPRECATION")
                override fun onCapabilitiesChanged(n: Network, c: NetworkCapabilities) = connected(n, wm.connectionInfo)
                override fun onLost(n: Network) = lost(n)
            }
        }

    private fun connected(n: Network, info: WifiInfo?) {
        current = n
        val bssid = info?.bssid?.takeUnless { it == REDACTED_BSSID }
        val ssid = info?.ssid?.takeUnless { it == WifiManager.UNKNOWN_SSID }?.removeSurrounding("\"")
        post(if (bssid == null && ssid == null) AgentEvent.WifiUnreadable else AgentEvent.WifiConnected(ssid, bssid))
    }
    private fun lost(n: Network) { if (n == current) { current = null; post(AgentEvent.WifiLost) } }
    private companion object { const val REDACTED_BSSID = "02:00:00:00:00:00" }
}
```

- Android 12 and later hide the BSSID unless the callback is created with `FLAG_INCLUDE_LOCATION_INFO`. Android 10 and 11 need the older `connectionInfo` call.
- `onCapabilitiesChanged` fires often, for example when signal strength changes. Log `WIFI_CONNECTED` only when the name or BSSID is different from last time.
- Android wraps the SSID in quotation marks. Remove them before comparing.
- When location services come back on, call `restart()`. Otherwise the hidden values are not refreshed.
- `onLost` for an old network can arrive after a new one has connected. The `current` check prevents a false exit.

### 7.6 Location monitor

```kotlin
class LocationMonitor(private val context: Context, private val handler: Handler, private val post: (AgentEvent) -> Unit) {
    private val lm = context.service<LocationManager>()
    private val listener = object : LocationListener {
        override fun onLocationChanged(l: Location) {
            val mock = if (Build.VERSION.SDK_INT >= 31) l.isMock else @Suppress("DEPRECATION") l.isFromMockProvider
            val accuracy = if (l.hasAccuracy()) l.accuracy.toDouble() else Double.MAX_VALUE
            post(AgentEvent.LocationFix(l.latitude, l.longitude, accuracy, mock))
        }
        override fun onProviderEnabled(p: String) {}
        override fun onProviderDisabled(p: String) {}
        @Deprecated("Needed on Android 10") override fun onStatusChanged(p: String?, s: Int, b: Bundle?) {}
    }
    private val modeReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = post(AgentEvent.LocationServices(lm.isLocationEnabled))
    }
    @SuppressLint("MissingPermission")
    fun start() {
        context.registerReceiver(modeReceiver, IntentFilter(LocationManager.MODE_CHANGED_ACTION), null, handler)
        listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { it in lm.allProviders }
            .forEach { lm.requestLocationUpdates(it, 10_000L, 0f, listener, handler.looper) }
        post(AgentEvent.LocationServices(lm.isLocationEnabled))
    }
    fun stop() { lm.removeUpdates(listener); context.unregisterReceiver(modeReceiver) }
}
```

- **Override all four listener methods.** Android 10 has no default versions, so a shorter listener compiles but crashes on device D3.
- Do not use Google's Geofencing API. In the background it can take a couple of minutes to respond, which misses the 60-second target.

### 7.7 Service and threading

Every event runs on **one background thread**, in order. No locks are needed, and the log order is the real order.

```kotlin
class WakeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val dpm = context.service<DevicePolicyManager>()
        if (dpm.isDeviceOwnerApp(context.packageName)) GovernanceService.start(context, intent.action)
    }
}
```

This is the event loop inside `GovernanceService`:

```kotlin
private fun dispatch(event: AgentEvent) {
    val now = SystemClock.elapsedRealtime()
    val snapshot = engine.handle(event, now)
    handler.removeCallbacks(beat)
    val next = minOf(snapshot.decision.recheckAtMs ?: Long.MAX_VALUE, now + 15_000)
    handler.postDelayed(beat, (next - now).coerceAtLeast(0))
}
```

- Return `START_STICKY` from `onStartCommand`, so Android restarts the service after a crash.
- Call `startForeground()` first, before any slow work.
- Use `SystemClock.elapsedRealtime()` for all timing. The wall clock can be changed by the user. Use it only for log timestamps.
- Store the policy override, the saved state and the log in **device-protected storage** (`createDeviceProtectedStorageContext()`), so they can be read before the first unlock.

---

## 8. Event log

One line per event, written to a file and to Logcat with the tag `APGS`:

```
2026-12-15T10:32:04.512+05:30 | WIFI_CONNECTED  | ssid=APGS-SECURE-ZONE bssid=a4:2b:b0:12:34:56
2026-12-15T10:32:04.530+05:30 | PREMISE_ENTER   | premise=premise-lab-01 trigger=wifi
2026-12-15T10:32:04.601+05:30 | CAMERA_BLOCKED  |
2026-12-15T10:32:04.640+05:30 | MIC_BLOCKED     |
```

| Event | Details | Written by |
|---|---|---|
| `SERVICE_START` | `reason=` boot, app, crash restart, call | Service |
| `POLICY_LOADED` / `POLICY_REJECTED` | `source=` `premises=` / `problems=` | Policy repository |
| `WIFI_CONNECTED` / `WIFI_LOST` | `ssid=` `bssid=` for a premise network, `network=other` for any other | Service |
| `LOCATION_UPDATE` | `premise=` `distance_m=` `accuracy_m=` `mock=` | Service |
| `LOCATION_SERVICES_ON` / `_OFF` | | Service |
| `PHONE_CALL_START` / `_END` | No phone numbers, ever | Service |
| `PREMISE_ENTER` / `PREMISE_EXIT` | `premise=` `trigger=` | Engine |
| `CAMERA_BLOCKED` / `CAMERA_RESTORED` | | Enforcer |
| `MIC_BLOCKED` / `MIC_RESTORED` | | Enforcer |
| `FAIL_CLOSED_TRIGGERED` | `reason=` | Engine |
| `ENFORCEMENT_PAUSED` / `_RESUMED` | `by=tester` | Status screen |
| `ERROR` | `what=` `msg=` | Anyone |

Rules:

- `LOCATION_UPDATE` records the **distance to the premise, not coordinates**. A privacy tool should not keep a record of where a person goes.
- **Never log the name or BSSID of a network that is not in the policy.** Home and café networks reveal where a person goes. If only the SSID matches (TC-17), log `network=other ssid_match=true`.
- Log `LOCATION_UPDATE` when the geofence answer changes, and otherwise at most once a minute.
- Keep the file under 1 MB. When full, rename it to `events.1.log` and start again.
- Latency is measured by subtracting two timestamps in this file, so log the event when it *arrives*, before processing it.

---

## 9. Status screen and notification

One screen, plain Android views, refreshed whenever a new snapshot arrives.

```
┌──────────────────────────────────────┐
│  APGS PoC Agent                      │
│  Device Owner        YES             │
│  Premise             APGS Test Lab   │
│  Camera              BLOCKED         │
│  Microphone          BLOCKED         │
│  Wi-Fi signal        INSIDE          │
│  Geofence signal     UNKNOWN (no fix)│
│  Policy              override, v1    │
├──────────────────────────────────────┤
│ [Reload policy] [Release all/Resume] │
│ [Remove Device Owner]                │
├──────────────────────────────────────┤
│  10:32:04  CAMERA_BLOCKED            │
│  10:32:04  PREMISE_ENTER  lab  wifi  │
│  … last 50 events                    │
└──────────────────────────────────────┘
```

- Show the **two signals separately**. This is the fastest way to see why the agent decided something.
- *Release all restrictions* **pauses** enforcement. If it only cleared the restrictions, the next heartbeat would block again. The pause ends on *Resume* or on restart.
- *Remove Device Owner* asks for confirmation, releases both restrictions, and unlocks the location setting before removing itself.
- These buttons exist only in debug builds.
- With `targetSdk 35`, Android draws the app behind the status bar. Set `android:fitsSystemWindows="true"` on the root view.

Notification text:

| State | Text |
|---|---|
| Outside | "APGS agent active. Camera and microphone available." |
| Inside | "Camera and microphone disabled. You are in *APGS Test Lab*." |
| Inside, on a call | "Camera disabled. Microphone available during your call." |
| Fail-closed | "Camera and microphone disabled. Turn on location to restore." |
| Paused | "Enforcement paused by tester." |

---

## 10. Build plan

Two tracks can run in parallel after S00: **Track A** needs a phone, **Track B** needs only a laptop. They meet at S09.

```mermaid
flowchart TB
  S00["S00 Skeleton"]
  subgraph A["Track A: switches (phone)"]
    direction LR
    S01["S01<br/>Device Owner"] --> S02["S02<br/>Camera"] --> S03["S03<br/>Microphone"] --> S04["S04<br/>Event log"]
  end
  subgraph B["Track B: brain (laptop)"]
    direction LR
    S05["S05<br/>Geometry"] --> S06["S06<br/>Policy file"] --> S07["S07<br/>Evaluator"] --> S08["S08<br/>Engine"]
  end
  subgraph M["Together: make it real"]
    direction LR
    S09["S09<br/>Service"] --> S10["S10<br/>Phone calls"] --> S11["S11<br/>Wi-Fi"] --> S12["S12<br/>Geofence"]
  end
  subgraph N["Together: make it ready"]
    direction LR
    S13["S13<br/>Location off"] --> S14["S14<br/>Status screen"] --> S15["S15<br/>Endurance"] --> S16["S16<br/>Test campaign"]
  end
  S00 --> A
  S00 --> B
  A --> M
  B --> M
  M --> N
```

| Milestone | After | What you can demonstrate |
|---|---|---|
| **M0 Switches** | S04 | A button turns the camera and mic off for the whole phone (test phase P0) |
| **M1 Brain** | S08 | Every worked example in Section 4.8 passes as an automated test |
| **M2 Wi-Fi** | S11 | Join the Wi-Fi and the camera goes off. Leave and it comes back (P1) |
| **M3 Geofence** | S13 | The same by location, including edge cases (P2) |
| **M4 Field ready** | S16 | Full report and demo video (P3 to P5) |

**Size:** S = one or two small files, M = a few files, L = mostly testing time.

---

### S00 · Project skeleton · size S

**Goal:** an empty app that builds, installs and runs one test.  
**Build:** both Gradle modules, versions in `libs.versions.toml`, a blank `MainActivity`, and `Ports.kt` with `Capability`, `CapabilityControl` and `EventSink` (Appendix A.1 and A.6). Add a GitHub Actions workflow that runs the two commands below.  
**Done when:** `./gradlew :core:test :app:assembleDebug` passes, and the app opens on D1.  
**If it fails:** check that the Gradle, Android Gradle Plugin and JDK versions match the table in the companion document, Section 1.

### S01 · Device Owner · size M · Track A

**Goal:** the app becomes Device Owner and gives itself the permissions it needs.  
**Build:** `AdminReceiver`, `device_admin.xml`, the manifest (Section 7.1), `Provisioner` (7.2). The screen shows "Device Owner: YES/NO" and has a *Remove Device Owner* button.  
**Done when:**
- TC-01 passes on D1.
- After opening the app, `adb shell dumpsys package com.apgs.poc` shows the location and phone-state permissions as granted.
- *Remove Device Owner* works and the app can then be uninstalled.

**If it fails:** "accounts on the device" means a Google or vendor account exists, so remove it or factory-reset. "Not test-only" or an install error means `-t` is missing.

### S02 · Camera switch · size S · Track A

**Goal:** a button turns off every camera on the phone.  
**Build:** `CameraControl` (7.3) and two debug buttons.  
**Done when:** all camera apps in the problem statement's app list fail to open the camera, the block survives a reboot, and *Restore* brings it back.  
**Record:** what each app shows (error, black screen, crash). This goes into the final report.

### S03 · Microphone switch · size S to build, M to test · Track A · decision point

**Goal:** answer research question 2. How well can we block the microphone?  
**Build:** `MicrophoneControl` (7.3) and two debug buttons.  
**Experiment:** block the mic, record 10 seconds of speech with each method, and play it back.

| Method | D1 | D2 | D3 |
|---|---|---|---|
| Stock voice recorder | | | |
| WhatsApp voice note | | | |
| Video recording with the camera released | | | |
| WhatsApp voice call (can the other side hear?) | | | |
| Screen recorder with microphone | | | |
| Browser microphone test page | | | |
| Bluetooth headset microphone | | | |
| USB-C headset microphone | | | |
| Ordinary phone call (can the other side hear?) | | | |

Fill each cell with *silent*, *audible* or *error*.
**Done when:** the table is complete for D1. The last row should show that the other side **cannot** hear, which proves why S10 is needed.  
**Decide:** if the result is *silent* everywhere, continue. If one device or accessory is *audible*, record it as a limitation and continue. If D1 is audible in the stock recorder, stop and read decision D-09 in the companion document.  
**Safety:** do not carry a phone with the mic blocked as your only phone until S10 is done.

### S04 · Event log · size S · Track A

**Goal:** every action leaves a line in a file.  
**Build:** `EventLog` implementing `EventSink` (Section 8), with size limit and rotation. The debug buttons now log.  
**Done when:** the pull command in Section 13 returns the file, lines match the format, and the file rolls over at 1 MB (test with a small limit).

### S05 · Geometry and three-valued logic · size S · Track B

**Goal:** the small pure functions everything else relies on.  
**Build:** `Model.kt`, `Geo.kt`, `Presence.kt` (Appendix A.1 to A.3).  
**Done when:** tests cover all nine input pairs for `ANY` and `ALL` (4.4), distance is right to within 0.1 m at 50 m, and the geofence track handles the edge, the buffer and a single stray fix (4.3).

### S06 · Policy file · size M · Track B

**Goal:** a good file loads, and a bad file explains itself.  
**Build:** `PolicyParser` (uses Android's built-in `org.json`), validation (5.2), `PolicyRepository` (5.3), and the six test policies.  
**Done when:** each test policy loads, and there is one failing-file test per rule in 5.2 that checks the message names the right field.  
**If it fails:** unit tests that say "Method … not mocked" need `testImplementation("org.json:json:20240303")`.

### S07 · Evaluator · size M · Track B

**Goal:** facts in, decision out.  
**Build:** `Reducer.kt`, `PolicyEvaluator.kt`, `CallRule.kt` (Appendix A.4 and A.5).  
**Done when:** every row in 4.2 and 4.3 has a test, and all tests run with no phone and no waiting. Time is passed in as a number.

### S08 · Engine · size M · Track B

**Goal:** the whole brain, tested with fake switches.  
**Build:** `Enforcer.kt`, `GovernanceEngine.kt` (Appendix A.7 and A.8), plus `FakeControl` and `FakeStore` in the test folder.  
**Done when:** worked examples E1 to E11 each have a test, plus these three:
- If something else re-enables the camera, the next heartbeat blocks it again.
- If the camera switch throws an error, the mic switch still works.
- A random-events test (thousands of random sequences) never finds the mic blocked during a call, or a restore without `OUTSIDE` evidence.

### S09 · Service and boot · size M · both tracks meet

**Goal:** the engine runs on the phone and survives reboot and crash.  
**Build:** `GovernanceService` (7.7), `WakeReceiver`, `ApgsApp`, `PrefsInsideStore`. Add temporary debug buttons that send fake `WifiConnected` and `WifiLost` events.  
**Done when:** TC-11, 12 and 13 pass using the fake buttons, and the service is running after a reboot **before** the first unlock (check with `adb shell dumpsys activity services com.apgs.poc`).

### S10 · Phone-call safety · size S

**Goal:** FR-6. Callers are always heard.  
**Build:** `CallMonitor` (7.4).  
**Done when:** TC-22 and every variant of TC-23 pass on D1.  
**Testing rule:** **never dial a real emergency number.** Use ordinary calls between team phones. They follow the same code path in our app.

### S11 · Wi-Fi trigger · size M

**Goal:** the first real demo.  
**Build:** `WifiMonitor` (7.5). Remove the fake Wi-Fi buttons.  
**Done when:** TC-03, 04 and 17 pass on D1 with `wifi-only.json`, five runs each, with latencies recorded.  
**Watch out:** if the premise router has no internet, Android may refuse to stay connected. Give it an internet connection, or accept the "stay connected" prompt once on each phone.

### S12 · Geofence trigger · size M

**Goal:** the same behaviour without Wi-Fi.  
**Build:** `LocationMonitor` (7.6).  
**Done when:** TC-08, 09, 10 and 18 pass with `geofence-only.json`, first with simulated locations (Section 13), then on a real walk.  
**Watch out:** when simulating, replace **both** the GPS and network providers. Otherwise real network fixes mix with your fake ones and the state jumps around.

### S13 · Location switched off · size S

**Goal:** the user cannot blind the agent by turning location off.  
**Build:** `enforceLocation` (7.2) and the `fail_closed` path. Call `WifiMonitor.restart()` when location returns.  
**Done when:** TC-15, 16 and 25 pass.

### S14 · Status screen and notification · size M

**Goal:** anyone can see what the agent is doing and why.  
**Build:** the full screen and notification texts (Section 9). Remove the remaining temporary buttons.  
**Done when:** a teammate who has not seen the app can say, from the screen alone, which signal caused the current state.

### S15 · Endurance and other devices · size L

**Goal:** it works overnight and on other brands.  
**Build:** exclude the app from battery optimisation. Add vendor-specific steps to the provisioning guide.  
**Done when:** TC-20 passes on D1, and TC-01, 03, 04, 05, 07, 11, 22 pass on D2 and D3. Repeat the S03 table on D2 and D3.

### S16 · Test campaign and report · size L

**Goal:** the evidence.  
**Done when:** the exit criteria in Section 11.4 are met, the report answers all six research questions, and the demo video is recorded.

---

### Prompt template for an AI coding assistant

Give the assistant both documents, then one slice at a time:

```
Read docs/01-implementation-spec.md and docs/02-architecture-and-decisions.md.
Implement slice Sxx only. Do not build anything from later slices.

Rules:
- Follow the file names in Section 6 and the behaviour in Section 4 exactly.
- :core must not import Android. Add no libraries that are not already listed.
- Write the tests named in the slice's "Done when" and run them.
- If the spec is unclear or looks wrong, stop and ask. Do not guess.

When finished, list the files you changed, explain each in one sentence,
and tell me exactly how to check the "Done when" items on a phone.
```

---

## 11. Test plan

### 11.1 Three layers

| Layer | Runs on | Speed | Catches |
|---|---|---|---|
| Unit and scenario tests (`:core`) | Laptop and CI | Seconds | Wrong decisions |
| Parser tests (`:app`) | Laptop and CI | Seconds | Bad policy handling |
| Device tests (the TC list) | Real phones | Minutes | Android and vendor surprises |

Run the first two on every change. If a device test fails and the matching automated test passes, the problem is in `:app` or in Android, not in the logic.

### 11.2 Device test cases

*Changed* marks a test that differs from the problem statement. *Auto* marks a test that also has an automated version in `:core`.

| ID | Test | Policy | Expected result | Notes |
|---|---|---|---|---|
| TC-01 | Provision through ADB | any | Screen shows Device Owner: YES | |
| TC-02 | Manual block and restore | none | Camera and mic off, then on | |
| TC-03 | Join premise Wi-Fi | wifi-only | Both blocked ≤ 10 s, notification shown | Auto |
| TC-04 | Leave premise Wi-Fi | wifi-only | Both restored ≤ 10 s | Changed (C6), Auto |
| TC-05 | Open every camera app inside | any | No app gets a picture | |
| TC-06 | WhatsApp and Meet video call inside | any | No video, no audio sent | |
| TC-07 | Record audio inside, play it back | any | File is silent | Changed (C3) |
| TC-08 | Enter by geofence, Wi-Fi off | geofence-only | Blocked ≤ 60 s | Auto |
| TC-09 | Leave by geofence | geofence-only | Restored ≤ 60 s | Auto |
| TC-10 | Stand at the edge for 5 minutes | geofence-only | At most one change of state | Auto |
| TC-11 | Reboot inside | any | Stays blocked, including before unlock | Auto |
| TC-12 | Reboot outside | any | Stays open | Auto |
| TC-13 | Crash the agent inside | any | Block stays, service restarts, state is correct | Changed (C1) |
| TC-14 | Walk in while recording video | any | Record what happens | Prediction: Android disconnects the camera and the recording ends |
| TC-15 | Turn Wi-Fi off inside | any | Stays blocked | Auto |
| TC-16 | Turn location off | fail-closed, then fail-open | Blocked, then state unchanged | Changed (C5), Auto |
| TC-17 | Join a fake network with the same SSID | wifi-only | Not blocked | Auto |
| TC-18 | Use a mock location | geofence-only | Works, and the log shows `mock=true` | |
| TC-19 | Unmanaged phone inside | n/a | Not affected | |
| TC-20 | Leave running 8 to 12 hours | any | Service alive, battery use recorded | |
| TC-21 | iOS feasibility (optional) | n/a | Written note | |
| **TC-22** | Phone call inside, incoming and outgoing | any | Caller is heard within 2 s of the call connecting. Mic blocked again after. Camera blocked throughout. | New (C4), Auto |
| **TC-23** | TC-22 again: (a) just after crashing the agent, (b) after reboot before first unlock, (c) with a second incoming call, (d) starting the call during a WhatsApp call | any | Caller is heard every time | New (C4) |
| **TC-24** | Record with Bluetooth and USB-C headset mics | any | Silent, or documented | New |
| **TC-25** | Try to turn location off in Settings | any | The setting is locked | New (C5) |

### 11.3 Measuring latency

- **Entry:** `CAMERA_BLOCKED` time minus `WIFI_CONNECTED` time (or minus the moment the tester crosses the line, for the geofence).
- **Exit:** `CAMERA_RESTORED` time minus `WIFI_LOST` time. Expect just over 5 seconds because of the grace period.
- Android can take some seconds to notice that a network has gone out of range. Record that separately, using the tester's own timestamp.
- Five runs per device. Report minimum, average and maximum.

### 11.4 Exit criteria

- [ ] Phases P0 to P3 pass on D1.
- [ ] TC-03, 04, 05, 07, 11 **and 22** pass on D2.
- [ ] The S03 microphone table is complete for D1, D2 and D3.
- [ ] TC-13 to TC-18 are documented, whether they pass or not.
- [ ] TC-22 and TC-23 pass on **every** phone that leaves the desk. No exceptions.

---

## 12. Debugging guide

Always start with the status screen. It shows the two signals separately.

```mermaid
flowchart TD
  A["Camera is in the<br/>wrong state"] --> B{"Is the premise shown<br/>on screen correct?"}
  B -- "No" --> C{"Are the Wi-Fi and geofence<br/>signals correct?"}
  C -- "No" --> D["Monitor problem<br/>WifiMonitor or LocationMonitor"]
  C -- "Yes" --> E["Logic problem<br/>write a failing test in :core"]
  B -- "Yes" --> F{"Does the log show<br/>CAMERA_BLOCKED?"}
  F -- "No, or ERROR" --> G["Permission problem<br/>is it still Device Owner?"]
  F -- "Yes" --> H["Android or vendor problem<br/>record it as a finding"]
```

| Symptom | Likely cause | Check |
|---|---|---|
| Wi-Fi signal is always `UNKNOWN` | Location is off, or permission is missing | `adb shell dumpsys package com.apgs.poc`, look for `ACCESS_FINE_LOCATION: granted=true` |
| BSSID shows `02:00:00:00:00:00` | `FLAG_INCLUDE_LOCATION_INFO` is missing | Section 7.5 |
| SSID never matches | Quotation marks were not removed | Section 7.5 |
| Works on 2.4 GHz but not 5 GHz | Only one BSSID is listed | Add both to the policy |
| Wi-Fi drops right after joining | Router has no internet | S11, "Watch out" |
| Geofence flips while simulating | Only one provider was replaced | S12, "Watch out" |
| Crash on Android 10 with `AbstractMethodError` | Listener methods are missing | Section 7.6 |
| `SecurityException` at first launch | Setup ran before the app was Device Owner | C8 |
| Crash when the service starts on Android 14+ | Location permission not granted yet | Run `ensureProvisioned()` before starting the service |
| Mic stays muted after leaving | Something called `setMicrophoneMute` | `adb shell dumpsys audio`, find the line `mic mute FromSwitch=… FromRestrictions=… FromApi=…` |
| Service gone after some hours | Vendor battery management | S15 |
| Nothing happens after a reboot | Receiver or storage is not direct-boot ready | Sections 7.1 and 7.7 |

---

## 13. Commands

Put these in `tools/` as small scripts. They work the same on Windows, macOS and Linux. On Windows, use Command Prompt rather than PowerShell for the lines that contain `>`.

**Provision a phone** (after a factory reset, with no accounts added):

```bash
adb install -t app-debug.apk
```

```bash
adb shell dpm set-device-owner com.apgs.poc/.AdminReceiver
```

Then open the app once and confirm "Device Owner: YES".

**Load a test policy**, then tap *Reload policy*:

```bash
adb push policies/wifi-only.json /data/local/tmp/policy.json
```

```bash
adb shell "cat /data/local/tmp/policy.json | run-as com.apgs.poc sh -c 'mkdir -p /data/user_de/0/com.apgs.poc/files && cat > /data/user_de/0/com.apgs.poc/files/policy.json'"
```

**Watch the log live:**

```bash
adb logcat -s APGS
```

**Download the log:**

```bash
adb exec-out run-as com.apgs.poc cat /data/user_de/0/com.apgs.poc/files/events.log > events.log
```

**Crash the agent (TC-13):**

```bash
adb shell am crash com.apgs.poc
```

**Simulate a location** (Android 12 or later; on Android 10 and 11 use a mock location app). Run each setup line once:

```bash
adb shell appops set com.android.shell android:mock_location allow
```

```bash
adb shell "cmd location providers add-test-provider gps; cmd location providers set-test-provider-enabled gps true"
```

```bash
adb shell "cmd location providers add-test-provider network; cmd location providers set-test-provider-enabled network true"
```

Then hold a position, replacing the coordinates, and stop with Ctrl+C:

```bash
adb shell "while true; do cmd location providers set-test-provider-location gps --location 23.0225,72.5714 --accuracy 10; cmd location providers set-test-provider-location network --location 23.0225,72.5714 --accuracy 10; sleep 5; done"
```

Go back to real location afterwards:

```bash
adb shell "cmd location providers remove-test-provider gps; cmd location providers remove-test-provider network"
```

**Exclude the agent from battery optimisation** (S15):

```bash
adb shell dumpsys deviceidle whitelist +com.apgs.poc
```

**Emergency cleanup**, if the app cannot be opened (debug builds only):

```bash
adb shell dpm remove-active-admin com.apgs.poc/.AdminReceiver
```

---

## 14. Open questions: proposed answers

The build can start with these. Each one is a recommendation for the team to confirm or change.

| # | Question | Proposed answer | If you decide otherwise |
|---|---|---|---|
| 1 | Allow phone calls when the mic is blocked? | **Yes, all cellular calls.** Muting everything except emergency calls would depend on detecting them perfectly, and a mistake would leave an emergency caller unheard. | Emergency calls must still work. Discuss before changing S10. |
| 2 | Block screenshots and screen recording? | **No, not in the MVP.** The camera and mic are already blocked, so it adds little. | One extra `CapabilityControl` and one policy field |
| 3 | Fail-open or fail-closed when location is off? | **Lock location on, and default to fail-open.** Use fail-closed in the stricter test policy. | Change one policy field |
| 4 | Policy from the app or from a server? | **Bundled, plus an override file.** A server would need internet access and add security work without proving anything new. | New `PolicyRepository` source, plus the `INTERNET` permission |
| 5 | Which premise? | **Team to decide.** Prefer a room where you control the router, with open sky nearby for GPS. | Needed before S11 |
| 6 | iOS now or later? | **Later.** Write a one-page note in S16. | TC-21 needs a supervised iPhone and a Mac |

---

## 15. Traceability

Every success criterion in the problem statement, and where it is built and proven.

| Success criterion | Requirement | Slices | Tests |
|---|---|---|---|
| 1 Camera blocked in all apps | FR-1 | S02, S08 | TC-05, 06 |
| 2 Mic blocked or limitation documented | FR-2 | S03 | TC-07, 24 |
| 3 Block after entering, ≤ 10 s / 60 s | NFR-1, NFR-2 | S11, S12 | TC-03, 08 |
| 4 Restore after leaving, ≤ 10 s / 60 s | FR-5, NFR-1, NFR-2 | S11, S12 | TC-04, 09 |
| 5 Survives app kill and reboot | FR-7 | S09 | TC-11, 13 |
| 6 No false blocking outside | NFR-3 | S07, S08 | TC-10, 12, 17 |
| 7 Every event logged | FR-11 | S04, S08 | All |
| Safety: calls work (added) | FR-6 | S10 | TC-22, 23 |

---

## Appendix A. Reference decision core

This is a working version of the `:core` module, split by file. It compiles, and it passes 28 tests covering worked examples E1 to E11, the truth tables, and 3,000 random event sequences. Build it slice by slice and write the tests yourself, so that the team understands every line.

### A.1 Model.kt (S00 and S05)

```kotlin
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
```

### A.2 Geo.kt (S05)

```kotlin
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
```

### A.3 Presence.kt (S05)

```kotlin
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
```

### A.4 Reducer.kt (S07)

```kotlin
class Reducer(private val tuning: Tuning = Tuning()) {
    fun reduce(s: AgentState, event: AgentEvent, nowMs: Long): AgentState = when (event) {
        is AgentEvent.WifiConnected -> reduceWifi(s, WifiState.Connected(event.ssid, event.bssid?.lowercase()))
        AgentEvent.WifiLost ->
            if (s.wifi is WifiState.NotConnected) s
            else s.copy(wifi = WifiState.NotConnected(nowMs + tuning.wifiExitGraceMs))
        AgentEvent.WifiUnreadable -> s.copy(wifi = WifiState.Unreadable)
        is AgentEvent.LocationFix -> reduceFix(s, event, nowMs)
        is AgentEvent.LocationServices -> s.copy(locationOn = event.on)
        is AgentEvent.PhoneCall -> s.copy(inCall = event.active)
        is AgentEvent.PolicyLoaded -> s.copy(
            policy = event.policy,
            tracks = emptyMap(),
            lastFixAtMs = null,
            insideIds = s.insideIds intersect event.policy.premises.map { it.id }.toSet(),
        )
        is AgentEvent.Paused -> s.copy(paused = event.paused)
        AgentEvent.Heartbeat -> s
    }

    private fun reduceWifi(s: AgentState, wifi: WifiState.Connected): AgentState {
        if (wifi == s.wifi) return s // Android repeats this event often
        // Joining the premise Wi-Fi proves we are inside, so forget older "outside" fixes.
        val joined = s.policy.premises.filter { it.wifi?.matches(wifi) == true }.map { it.id }.toSet()
        val tracks = s.tracks.filterNot { (id, t) -> id in joined && t.presence != Presence.INSIDE }
        return s.copy(wifi = wifi, tracks = tracks)
    }

    private fun reduceFix(s: AgentState, fix: AgentEvent.LocationFix, nowMs: Long): AgentState {
        if (fix.accuracyM > tuning.fixMaxAccuracyM) return s
        val gap = s.lastFixAtMs == null || nowMs - s.lastFixAtMs > tuning.fixMaxAgeMs
        val tracks = s.policy.premises.mapNotNull { p ->
            val fence = p.geofence ?: return@mapNotNull null
            val d = Geo.distanceM(fix.lat, fix.lng, fence.lat, fence.lng)
            val previous = s.tracks[p.id].takeUnless { gap } ?: GeoTrack() // after a gap, start again
            p.id to previous.next(d, fence, s.policy.exitBufferM, tuning.outsideFixesToExit)
        }.toMap()
        return s.copy(tracks = tracks, lastFixAtMs = nowMs)
    }
}
```

### A.5 PolicyEvaluator.kt and CallRule.kt (S07)

```kotlin
class PolicyEvaluator(private val tuning: Tuning = Tuning()) {

    fun evaluate(s: AgentState, nowMs: Long): Decision {
        val inside = s.policy.premises
            .filter { p ->
                when (presenceOf(p, s, nowMs)) {
                    Presence.INSIDE -> true
                    Presence.OUTSIDE -> false
                    Presence.UNKNOWN -> p.id in s.insideIds // no evidence: keep the last answer
                }
            }
            .map { it.id }.toSet()

        val failClosed = s.policy.failClosed && !s.locationOn
        val governing = s.policy.premises.filter { failClosed || it.id in inside }
        var block = governing.flatMap { it.blocks }.toSet()
        if (s.inCall) block = block - Capability.MICROPHONE // safety: callers must be heard
        if (s.paused) block = emptySet()

        val settlesAt = (s.wifi as? WifiState.NotConnected)?.settlesAtMs?.takeIf { it > nowMs }
        return Decision(inside, block, failClosed, settlesAt)
    }

    fun presenceOf(p: Premise, s: AgentState, nowMs: Long): Presence {
        val signals = listOfNotNull(
            p.wifi?.let { wifiPresence(it, s.wifi, nowMs) },
            p.geofence?.let { geofencePresence(p.id, s, nowMs) },
        )
        return if (p.match == Match.ANY) anyOf(signals) else allOf(signals)
    }

    fun wifiPresence(t: WifiTrigger, w: WifiState, nowMs: Long): Presence = when (w) {
        WifiState.Unreadable -> Presence.UNKNOWN
        is WifiState.NotConnected -> if (nowMs >= w.settlesAtMs) Presence.OUTSIDE else Presence.UNKNOWN
        is WifiState.Connected -> if (t.matches(w)) Presence.INSIDE else Presence.OUTSIDE
    }

    fun geofencePresence(id: String, s: AgentState, nowMs: Long): Presence {
        val last = s.lastFixAtMs ?: return Presence.UNKNOWN
        if (nowMs - last > tuning.fixMaxAgeMs) return Presence.UNKNOWN // stale
        return s.tracks[id]?.presence ?: Presence.UNKNOWN
    }
}

enum class PhoneState { IDLE, RINGING, OFFHOOK }

fun nextCallActive(previous: Boolean, phone: PhoneState, inManagedCall: Boolean): Boolean = when {
    phone == PhoneState.IDLE || !inManagedCall -> false
    phone == PhoneState.OFFHOOK -> true
    else -> previous // RINGING: a second call may be ringing during an active one
}
```

### A.6 Ports.kt (S00)

```kotlin
interface CapabilityControl {
    val capability: Capability
    fun isBlocked(): Boolean
    fun setBlocked(blocked: Boolean)
}
interface InsideStore { fun load(): Set<String>; fun save(ids: Set<String>) }
fun interface EventSink { fun log(type: String, details: String) }
```

### A.7 Enforcer.kt (S08)

```kotlin
class Enforcer(private val controls: List<CapabilityControl>, private val log: EventSink) {
    fun reconcile(desired: Set<Capability>): Set<Capability> {
        for (c in controls) {
            val want = c.capability in desired
            try {
                if (c.isBlocked() == want) continue
                c.setBlocked(want)
                val label = if (c.capability == Capability.CAMERA) "CAMERA" else "MIC"
                if (c.isBlocked() == want) log.log("${label}_${if (want) "BLOCKED" else "RESTORED"}", "")
                else log.log("ERROR", "what=${label.lowercase()} msg=state did not change")
            } catch (e: RuntimeException) {
                log.log("ERROR", "what=${c.capability} msg=${e.message}")
            }
        }
        return controls.filter { runCatching { it.isBlocked() }.getOrDefault(false) }.map { it.capability }.toSet()
    }
}
```

### A.8 GovernanceEngine.kt (S08)

```kotlin
data class Snapshot(val state: AgentState, val decision: Decision, val blockedNow: Set<Capability>)

class GovernanceEngine(
    policy: Policy,
    private val store: InsideStore,
    private val enforcer: Enforcer,
    private val log: EventSink,
    startedAtMs: Long,
    tuning: Tuning = Tuning(),
) {
    private val reducer = Reducer(tuning)
    private val evaluator = PolicyEvaluator(tuning)
    private var wasFailClosed = false

    private var state = AgentState(
        policy = policy,
        wifi = WifiState.NotConnected(startedAtMs + tuning.startupGraceMs),
        insideIds = store.load() intersect policy.premises.map { it.id }.toSet(),
    )

    fun handle(event: AgentEvent, nowMs: Long): Snapshot {
        val facts = reducer.reduce(state, event, nowMs)
        val decision = evaluator.evaluate(facts, nowMs)

        val entered = decision.insideIds - state.insideIds
        val left = state.insideIds - decision.insideIds
        if (entered.isNotEmpty() || left.isNotEmpty()) store.save(decision.insideIds) // save before acting
        entered.forEach { log.log("PREMISE_ENTER", "premise=$it trigger=${triggerOf(it, facts, nowMs)}") }
        left.forEach { log.log("PREMISE_EXIT", "premise=$it") }
        if (decision.failClosed && !wasFailClosed) log.log("FAIL_CLOSED_TRIGGERED", "reason=location_off")
        wasFailClosed = decision.failClosed

        state = facts.copy(insideIds = decision.insideIds)
        return Snapshot(state, decision, enforcer.reconcile(decision.block))
    }

    private fun triggerOf(id: String, s: AgentState, nowMs: Long): String {
        val p = s.policy.premises.first { it.id == id }
        return listOfNotNull(
            "wifi".takeIf { p.wifi != null && evaluator.wifiPresence(p.wifi, s.wifi, nowMs) == Presence.INSIDE },
            "geofence".takeIf { p.geofence != null && evaluator.geofencePresence(id, s, nowMs) == Presence.INSIDE },
        ).joinToString("+")
    }
}
```
