# APGS PoC Agent: Architecture and Decisions

**Project:** AI Privacy Governance System (APGS), Phase 0 / Proof of Concept  
**Team:** Monika Katiyar, Yash Dudhatra  
**Version:** 1.0 (draft for team review), December 2026  
**Companion:** [Implementation Specification](01-implementation-spec.md), which explains *what* to build and in what order

> Confidential - AI Privacy Governance Research. © 2026 Monika Katiyar. All Rights Reserved.

---

## How to use this document

This document explains the shape of the system and the reason behind every significant choice. Read Sections 1 to 4 before writing code. Use Section 6 when someone asks "why did you do it this way?" Each decision lists what was rejected and when to change your mind.

---

## 1. The stack at a glance

| Area | Choice | The reason in one line | Decision |
|---|---|---|---|
| Platform | Native Android, `minSdk 29`, `targetSdk 35` | Only a native app can be Device Owner | [D-01](#d-01) |
| Privilege | Device Owner | The only way to block capture for *all* apps without a commercial MDM | [D-01](#d-01) |
| Language | Kotlin | Null safety, exhaustive `when`, and first-class Android support | [D-02](#d-02) |
| Structure | Two modules: `:core` and `:app` | The compiler keeps Android out of the decision logic | [D-03](#d-03) |
| Architecture | Ports and adapters around a pure decision core | Decisions can be tested on a laptop | [D-04](#d-04) |
| Concurrency | One background thread, one event at a time | No race conditions, and logs read in true order | [D-05](#d-05) |
| Decision model | Three-valued: inside, outside, unknown | "I don't know" must never unlock a camera | [D-06](#d-06) |
| Enforcement | Compare desired state with actual state | Repairs itself after crashes and reboots | [D-07](#d-07) |
| Camera | `DevicePolicyManager.setCameraDisabled` | The official switch for all apps | [D-08](#d-08) |
| Microphone | `DISALLOW_UNMUTE_MICROPHONE` restriction only | One switch that also survives reboot | [D-09](#d-09) |
| Policy | JSON, read with Android's built-in `org.json` | Readable, and no library needed | [D-14](#d-14) |
| Screen | One plain Android view layout | A single screen does not justify a UI framework | [D-16](#d-16) |
| Libraries | None at run time beyond Kotlin itself | A Device Owner app should be small enough to audit | [D-15](#d-15) |
| Tests | JUnit 4 with hand-written fakes | Easy to read, and no mocking library to learn | [D-19](#d-19) |

### Build tools

| Tool | Version | Note |
|---|---|---|
| Android Studio | Latest stable | |
| Android Gradle Plugin | 9.5.x | Current stable line at the time of writing. Includes Kotlin support. |
| Gradle | 9.6.0 or newer | Minimum for AGP 9.5 |
| Kotlin | Default version for the chosen AGP | Use the same version for `:core` |
| JDK | 17 or newer | Bundled with Android Studio |
| JUnit | 4.13.2 | Tests only |
| `org.json:json` | 20240303 | Tests only. The phone already has it. |

Pin exact versions in `gradle/libs.versions.toml` during S00, and do not upgrade in the middle of the project.

---

## 2. The architecture in one picture

```mermaid
flowchart LR
  subgraph IN[":app, sensing adapters"]
    WM["WifiMonitor"]
    LM["LocationMonitor"]
    CM["CallMonitor"]
  end
  SVC["GovernanceService<br/>owns the single thread"]
  subgraph COREM[":core, pure Kotlin"]
    ENG["GovernanceEngine"] --> RED["Reducer"]
    ENG --> EVA["PolicyEvaluator"]
    ENG --> ENF["Enforcer"]
  end
  subgraph ACT[":app, acting adapters"]
    CC["CameraControl"]
    MC["MicrophoneControl"]
    EL["EventLog, InsideStore"]
  end
  UI["MainActivity"]
  WM --> SVC
  LM --> SVC
  CM --> SVC
  SVC -- event --> ENG
  SVC -- snapshot --> UI
  ENF -- port --> CC
  ENF -- port --> MC
  ENG -- port --> EL
```

Three rules hold the design together:

1. **Dependencies point inward.** `:app` depends on `:core`, never the other way. Gradle enforces this, because `:core` is a plain Kotlin module with no Android on its classpath.
2. **Events in, snapshot out.** Everything that happens becomes an event. Everything the screen shows comes from the latest snapshot.
3. **One owner per fact.** Only the reducer changes facts, only the evaluator decides, and only the enforcer touches the camera and microphone.

### The life of one event

```mermaid
sequenceDiagram
  participant A as Android
  participant W as WifiMonitor
  participant S as GovernanceService
  participant E as GovernanceEngine
  participant F as Enforcer
  participant C as Camera / Mic
  A->>W: network changed
  W->>S: WifiConnected(ssid, bssid)
  S->>S: log the fact
  S->>E: handle(event, now)
  E->>E: reduce: update the facts
  E->>E: evaluate: inside?
  E->>E: save "inside" to storage
  E->>F: reconcile({CAMERA, MICROPHONE})
  F->>C: read actual state
  F->>C: change only what differs
  F-->>E: what is blocked now
  E-->>S: snapshot for screen and notification
```

The whole path runs on one thread and takes no shortcuts. To debug any wrong behaviour, find the first step where the value is not what you expected.

---

## 3. Design principles

| Principle | What it means here |
|---|---|
| **Evidence before action** | The state changes only when a signal positively says inside or outside |
| **Safety beats policy** | Phone calls always release the microphone, whatever the policy says |
| **The phone is the truth** | We read what Android reports and correct it. We never trust our own memory of it. |
| **Boring technology** | Plain SDK, one thread, one screen. The research is novel, so the code should not be. |
| **Practise what we research** | No internet permission, no coordinates in logs, no phone numbers |

---

## 4. Design patterns, and what each one buys us

| Pattern | Where | Problem it solves | How it helps debugging |
|---|---|---|---|
| **Ports and adapters** (hexagonal) | `Ports.kt`, all of `:app` | Android APIs cannot run on a laptop | Replace the phone with a fake and repeat the bug in a test |
| **Functional core, imperative shell** | `Reducer` and `PolicyEvaluator` inside, the service outside | Logic mixed with side effects is hard to test | Same input always gives the same output |
| **Unidirectional data flow** | event → facts → decision → action | State changed from several places | One direction to trace |
| **Finite state machine** | Inside / Outside for each premise | Flicker, and impossible states | Every transition is one log line |
| **Reconciler** (desired against actual) | `Enforcer` | Our memory and the phone disagree after a reboot | The heartbeat repairs it and logs the change |
| **Strategy** | One `CapabilityControl` for each capability | An `if camera… else if mic…` chain that keeps growing | A fault in one switch cannot stop the other |
| **Observer** | The three monitors | Repeatedly asking Android wastes battery | Each monitor can be tested by itself |
| **Repository** | `PolicyRepository` | The rest of the app should not care where a policy came from | One place decides which policy is active |
| **Composition root** | `ApgsApp` | Objects creating their own dependencies | One file shows how everything connects |
| **Test doubles (fakes)** | `FakeControl`, `FakeStore` | Real hardware in tests | A fake is about five lines and can be told to fail |

### Two patterns worth understanding well

**Functional core.** `PolicyEvaluator.evaluate(facts, now)` has no memory, no clock and no Android. A field bug can be copied from the log into a unit test, with the same events and times, and it will behave the same way every time.

**Reconciler.** The simple approach is "on enter, block; on exit, restore". It breaks if the app dies between the two, because nobody remembers to restore. Ours asks a different question on every event and every heartbeat: *what should be blocked, what is blocked, and what is the difference?* Crashes, reboots and interference are all handled by the same few lines.

---

## 5. How it runs

### Threads

| Thread | Does | Never does |
|---|---|---|
| Main | Draws the screen, receives Android broadcasts | Files, policy, decisions |
| `apgs-agent` (one `HandlerThread`) | Every event, decision, restriction and log write | Drawing |

### Start-up

```mermaid
flowchart TD
  T["Boot, app opened, crash restart<br/>or phone call"] --> A["startForeground()"]
  A --> B{"Device Owner?"}
  B -- no --> X["Show NO on screen and stop"]
  B -- yes --> C["ensureProvisioned()<br/>permissions, location on"]
  C --> D["Load policy<br/>override, else bundled"]
  D --> E["Load saved 'inside' state"]
  E --> F["Start the three monitors"]
  F --> G["Send first Heartbeat<br/>repairs any mismatch"]
```

### What survives what

| Item | App crash | Reboot | Where it lives |
|---|---|---|---|
| Camera and mic restrictions | Yes | Yes | Android's own device policy storage |
| Which premises we are inside | Yes | Yes | Device-protected storage |
| Active policy | Yes | Yes | Device-protected storage or app assets |
| Wi-Fi and location facts | No | No | Memory. They are rebuilt from fresh events. |
| Tester's pause | No | No | Memory. The agent restarts in the enforcing state. |

---

## 6. Decision records

Each record has the same five parts, so that a decision can be challenged or reversed with full information.

<a id="d-01"></a>

### D-01 · Native Android app running as Device Owner

**Decision.** Build a native Android app and enrol it as Device Owner through ADB.  
**Why.** Android does not allow an ordinary app to disable the camera or microphone for other apps. Device Owner is the official role for that, and it can be set on a test phone with one command.  
**Rejected.** *Ordinary app:* cannot block other apps. *Commercial MDM:* would show that the vendor's product works, not that our approach does. *iOS first:* needs supervised devices and a server, and has no built-in switching by location or network.  
**What it costs.** Each phone needs a factory reset, and personal phones cannot take part.  
**Reconsider when** the project needs personal devices or a second platform.

<a id="d-02"></a>

### D-02 · Kotlin

**Decision.** Kotlin for all code, including build files.  
**Why.** It is Android's main language. `sealed` types with an exhaustive `when` mean that adding a new event will not compile until every place handles it. Null safety matters because much of what Android tells us (SSID, BSSID, last fix) can be missing.  
**Rejected.** *Java:* works, but gives weaker compile-time checks. *Flutter or React Native:* everything important here is an Android system API, so we would write the native code anyway plus a bridge.  
**What it costs.** Nothing significant for this project.  
**Reconsider when** the decision core must run on iOS. Kotlin Multiplatform could then reuse `:core`.

<a id="d-03"></a>

### D-03 · Two modules

**Decision.** `:core` is a plain Kotlin module. `:app` is the Android module.  
**Why.** A rule such as "do not import Android here" is forgotten under pressure. A module boundary cannot be forgotten, because the build fails. It also lets two people work in parallel from day one.  
**Rejected.** *One module with packages:* nothing enforces the boundary. *A module per feature:* too much setup for an app this small.  
**What it costs.** One more build file.  
**Reconsider when** `:core` is reused by another device type, which is a good moment to publish it as a library.

<a id="d-04"></a>

### D-04 · Ports and adapters around a pure core

**Decision.** The core defines small interfaces (ports). The Android code implements them (adapters).  
**Why.** The risky parts of this project are Android's behaviour and our own decision rules. This design lets us test each one separately, so we always know which is at fault.  
**Rejected.** *MVVM alone:* it organises screens, and this app has one screen and a lot of background logic. *Full Clean Architecture* with use-case and mapper layers: more files than behaviour.  
**What it costs.** Three small interfaces.  
**Reconsider when** never, for the core. The adapters can be replaced freely.

<a id="d-05"></a>

### D-05 · One thread, one event at a time

**Decision.** All events go through a single `HandlerThread`.  
**Why.** Wi-Fi, location and call events arrive at unpredictable times. On several threads, "entered" and "left" could overlap and leave the camera in the wrong state. In a queue, they cannot.  
**Rejected.** *Coroutines and Flow:* good tools, but they add a library and hide the order of events, which is what we most need to see. *Locks:* easy to get wrong, and hard to test.  
**What it costs.** One slow step would delay the rest, so nothing slow is allowed on this thread. There is no network access in this app.  
**Reconsider when** policy is fetched from a server. Do the fetch elsewhere and post the result as an event.

<a id="d-06"></a>

### D-06 · Three-valued signals, and unknown means "no change"

**Decision.** Every signal is `INSIDE`, `OUTSIDE` or `UNKNOWN`. `UNKNOWN` keeps the current state.  
**Why.** GPS disappears indoors and Wi-Fi drops between access points. A yes/no design must guess at those moments. Guessing "outside" lets a user unlock the camera by walking deeper into the building. Guessing "inside" blocks people at home.  
**Rejected.** *Treat unknown as outside:* a simple bypass. *Treat unknown as inside:* breaks the "no false blocking" criterion. *A confidence score:* harder to explain, test and tune than the evidence justifies.  
**What it costs.** After leaving, a phone with no GPS signal can stay blocked until its next good fix.  
**Reconsider when** field tests show people staying blocked for too long after leaving.

<a id="d-07"></a>

### D-07 · Reconcile, don't react

**Decision.** On every event and every heartbeat, compare what should be blocked with what Android says is blocked, and change only the difference.  
**Why.** Restrictions live in Android and outlast our process. After a crash or reboot, only the phone knows the real state.  
**Rejected.** *Act on enter and exit only:* a crash between the two leaves the phone blocked for good.  
**What it costs.** Two quick reads on each event.  
**Reconsider when** the reads turn out to be slow, which is unlikely.

<a id="d-08"></a>

### D-08 · Camera through `setCameraDisabled`

**Decision.** Use the device policy camera switch.  
**Why.** It covers all apps, survives reboot, and is made for this. In the Android source, a camera that is already open is also disconnected when the restriction arrives, which is our prediction for TC-14.  
**Rejected.** *Removing the camera permission from each app:* misses preinstalled apps and closes running ones. *Hiding camera apps:* misses every other app that has a camera button. *Covering the screen:* does not stop capture.  
**What it costs.** All or nothing. It cannot allow a QR scanner and block everything else.  
**Reconsider when** APGS moves on to capability-level policies.

<a id="d-09"></a>

### D-09 · Microphone through one restriction

**Decision.** Set `DISALLOW_UNMUTE_MICROPHONE` and nothing else. Do **not** also call `setMicrophoneMute`.  
**Why.** Android has no "disable microphone" switch, and this is the closest thing. The restriction mutes the microphone in the audio layer and survives reboot. Adding the second call creates a second state to clean up. While the restriction is on, Android ignores unmute requests, so releasing the two in the wrong order leaves the phone muted.  
**Rejected.**

| Alternative | Why not |
|---|---|
| `setMicrophoneMute` alone | Any app can undo it, and it does not survive a reboot |
| `DISALLOW_RECORD_AUDIO` | Exists inside Android, but Device Owners are not allowed to set it |
| The privacy toggle in quick settings | No public way for an app to switch it |
| Remove the microphone permission from every app | Misses system apps, closes running apps, and does not restore cleanly. **Keep as the fallback if S03 fails.** |

**What it costs.** Apps record silence instead of showing an error, and the user may not notice. The notification has to explain it. Phone calls need special handling (D-10).  
**Reconsider when** S03 finds a phone or headset that still records sound.

<a id="d-10"></a>

### D-10 · Release the microphone during phone calls

**Decision.** While a cellular call is active, the microphone is released. The camera stays blocked. App calls such as WhatsApp stay muted.  
**Why.** Android keeps the mute in force even in an emergency call: the call connects, but nobody hears the caller. That is not acceptable in any trial. Trying to recognise only emergency numbers adds a way to fail at the worst moment, so every cellular call is treated the same.  
**Rejected.** *Emergency calls only:* depends on perfect detection. *No exception, with a warning sticker:* unsafe.  
**What it costs.** Someone can hold a normal phone call in the premise, and the other side can hear the room. Android silences recording by ordinary apps during a cellular call, so this is a conversation risk rather than a recording risk.  
**Reconsider when** a premise needs calls blocked as well. Emergency calls must still work.

<a id="d-11"></a>

### D-11 · Identify the premise by the BSSID of the connected network

**Decision.** Compare the BSSID of the network the phone is connected to. Use the SSID only if no BSSID is listed.  
**Why.** Anyone can create a network with the same name in seconds. Being *connected* to a password-protected network with the right BSSID is much stronger evidence.  
**Rejected.** *Wi-Fi scanning without connecting:* Android limits how often apps may scan, and results are easy to imitate. *Bluetooth beacons:* promising, and already listed as a next phase.  
**What it costs.** Phones must have the premise Wi-Fi saved, and the policy must list every access point and band. An attacker with the password and the right equipment can still imitate the network.  
**Reconsider when** phones that do not join the Wi-Fi must be governed.

<a id="d-12"></a>

### D-12 · Our own location checks, not Google's Geofencing API

**Decision.** Ask Android for a location every 10 seconds and calculate the distance ourselves.  
**Why.** Google's documentation says that background geofence events arrive every couple of minutes, which misses our 60-second target. Doing it ourselves also gives us the raw distance and accuracy that the test report needs, and works without Google Play services.  
**Rejected.** *Geofencing API:* saves battery, but is too slow. *One provider only:* GPS fails indoors, and network location is rough outdoors.  
**What it costs.** More battery. TC-20 measures how much.  
**Reconsider when** the battery result is unacceptable. The first step is to slow the checks down while the premise Wi-Fi is connected.

<a id="d-13"></a>

### D-13 · Lock location on, with fail-closed as an option

**Decision.** The agent switches location on and prevents the user from changing it. `fail_closed` stays available and is off by default.  
**Why.** With location off, Android hides the BSSID too, so both triggers stop working. As Device Owner we can prevent the situation instead of only reacting to it.  
**Rejected.** *Fail-closed as the only defence:* blocks people at home if location is ever off. *Block when GPS is merely weak:* would block people in any basement.  
**What it costs.** The user of a test phone cannot turn location off. The trial consent form must say so.  
**Reconsider when** personal devices are included. Locking location would not be acceptable there.

<a id="d-14"></a>

### D-14 · One JSON policy, bundled with an override file

**Decision.** Ship a policy inside the app and allow a file pushed over ADB to replace it. Read it with Android's built-in `org.json`. Validate strictly and report every problem at once.  
**Why.** Testers change policies many times a day, and should not have to rebuild the app. A policy governs a camera, so a typing mistake must be loud, not silent.  
**Rejected.** *Policy server:* needs internet access, login and a security review, and proves nothing extra about feasibility. *YAML:* needs a library. *kotlinx.serialization:* pleasant to use, but one more library for one small file.  
**What it costs.** About a hundred lines of parsing code written by hand.  
**Reconsider when** there are more than a few premises or phones.

Timing values such as the 5-second grace period stay in code. The policy says *what* is governed. How the agent measures it is an engineering matter, and it should not vary from premise to premise during the tests.

<a id="d-15"></a>

### D-15 · No run-time libraries, objects connected by hand

**Decision.** Use the Android SDK and the Kotlin standard library. Create objects in `ApgsApp`, with no dependency-injection framework.  
**Why.** This app has the highest level of control over the phone that Android offers. The fewer parts it has, the easier it is to review and trust. With about 15 objects, a framework would hide more than it saves.  
**Rejected.** *Hilt or Koin, Room, coroutines, AndroidX:* each is good at scale, and none solves a problem this app has.  
**What it costs.** A little more code in a few places.  
**Reconsider when** `ApgsApp` becomes hard to read, or a server connection is added.

<a id="d-16"></a>

### D-16 · Plain views instead of Jetpack Compose

**Decision.** One XML layout and one activity.  
**Why.** The screen is a status list and three buttons. Compose would add a compiler plugin and several libraries for that.  
**Rejected.** *Compose:* the right choice for a real product interface.  
**What it costs.** Text fields are updated by hand in one `render(snapshot)` function.  
**Reconsider when** the app gets a second screen.

<a id="d-17"></a>

### D-17 · Privacy-respecting log

**Decision.** A local text file. It records distance to the premise instead of coordinates, and it never records phone numbers or the names of networks outside the policy. The app has no `INTERNET` permission.  
**Why.** A location history of employees would be a privacy problem created by a privacy project. Distance answers every question the test report asks.  
**Rejected.** *Database:* the file is read by people and spreadsheets, not queried. *Crash reporting services:* send data off the phone.  
**What it costs.** Someone has to collect logs over USB.  
**Reconsider when** auditors need tamper-proof evidence. That is part of the later trust and attestation work.

<a id="d-18"></a>

### D-18 · Ready before the first unlock

**Decision.** The receivers, the service and their storage work in Android's *direct boot* mode, before the user unlocks the phone.  
**Why.** After a reboot the microphone restriction is active straight away, while a normal app has to wait for the first unlock. In that gap, an emergency call from the lock screen would be silent.  
**Rejected.** *Start after unlock:* simpler, and unsafe.  
**What it costs.** The policy, saved state and log are kept in storage that is available before unlock, and is therefore less strongly protected. They contain nothing secret.  
**Reconsider when** policies start to contain secrets.

<a id="d-19"></a>

### D-19 · Test decisions on the laptop, and Android on the phone

**Decision.** Scenario tests in `:core` with hand-written fakes. No emulator or UI test automation in the MVP.  
**Why.** Emulators do not behave like real phones for Wi-Fi roaming, microphone hardware or vendor battery management, which are the things we need to learn about. The logic does not need a phone at all.  
**Rejected.** *Mocking libraries:* tests end up describing calls instead of behaviour. *Robolectric:* imitates Android, while our open questions are about real Android.  
**What it costs.** Device tests are done by hand, following the test case list.  
**Reconsider when** the same device tests are being repeated every week.

---

## 7. Evidence for the platform facts

These facts drive the design. They were read in the Android source code, except where noted. Each is confirmed on a real phone in the slice shown.

| Fact | Where it was found | Versions read | Confirm in |
|---|---|---|---|
| The restriction alone mutes the mic | `AudioService`, user restriction listener | 10, 15 | S03 |
| The mute is applied to the audio hardware layer | `AudioFlinger::setMicMute` | 15 | S03 |
| Unmute requests are ignored while restricted | `AudioService.setMicrophoneMute` | 15 | S03 |
| The restriction is not lifted for emergency calls | `AudioService`, `CallAudioManager` | 15 | S03 (with an ordinary call), S10 |
| Ordinary apps get silence during a cellular call | `AudioPolicyService` | 15 | S10 |
| App calls can also trigger the phone-state broadcast | `PhoneStateBroadcaster`, `TelephonyManager` docs | 15 | S10 |
| `DISALLOW_RECORD_AUDIO` cannot be set by owners | `UserRestrictionsUtils` | 15 | n/a |
| An open camera is disconnected on restriction | `CameraService::opChanged` | 15 | TC-14 |
| Force-stop is ignored for a Device Owner | `ActivityManagerService`, `ProtectedPackages` | 10, 11, 14, 15 | S09 |
| The *Force stop* button is disabled | Settings app | 10, 15 | S09 |
| ADB sets the admin first, then Device Owner | `Dpm`, shell command | 11, 15 | S01 |
| An ADB-provisioned owner may grant itself location | `DevicePolicyManagerService.setDeviceOwner` | 14, 15 | S01 |
| Wi-Fi name and BSSID are hidden when location is off | Android documentation | 12 and later | S13 |
| A Device Owner may start the service from the background | `ActiveServices` | 15 | S09 |
| `LocationListener` has no default methods on Android 10 | `LocationListener` | 10, 11 | S12 |
| Background geofence events take a couple of minutes | Android documentation | n/a | n/a |

Platform services, except where a vendor changes them, come from the Android Open Source Project. The camera, audio, phone and Settings sources were read from the LineageOS copy of Android 15, which may differ slightly from Google's own.

---

## 8. Safety, security and privacy

### Safety

| Hazard | Control |
|---|---|
| Emergency caller cannot be heard | D-10 and D-18. TC-22 and TC-23 must pass on every phone that leaves the desk. |
| Agent is dead while the mic is blocked | Android wakes it through the phone-state broadcast. TC-23(a) tests this. |
| Agent crashes on every start | **Remaining risk.** The mic would stay muted. Trial users should carry a second phone until S15 is complete. |
| Phone stuck in the blocked state | *Release all* button, and the ADB cleanup command |

### Security: what the MVP does and does not stop

| Attempt | Result |
|---|---|
| Turn Wi-Fi off inside | Stays blocked with `match: ANY` |
| Turn location off | Not possible, because the setting is locked |
| Force-stop or uninstall the agent | Not possible for a Device Owner app |
| Fake network with the same name | Not matched |
| Safe mode, factory reset, airplane mode | **Not stopped.** Out of scope for the MVP. |
| Fake GPS location | **Not stopped,** but logged. Our own tests rely on it. |
| Copied access point with the correct password | **Not stopped.** Needs cryptographic proof of premise, which is later APGS work. |
| Bring a second phone that is not enrolled | **Not stopped.** Out of scope, and the central question for the wider research. |

### Privacy of the people testing

- Written consent that covers location, the locked location setting, and possible microphone silence.
- Logs contain premise names, premise Wi-Fi details, distances, and the times of events and calls. The full list is in the [privacy assessment](03-stories-privacy-approvals.md#3-privacy-assessment).
- Delete logs from the phones when the report is complete.

---

## 9. Working agreements

| Topic | Agreement |
|---|---|
| Branches | One branch per slice, for example `s07-evaluator` |
| Commits | `S07: hold state when signals are unknown` |
| Review | The other person runs the "Done when" checks before merging |
| Definition of done | Tests pass, "Done when" is met, and any surprise is written into the spec |
| Changing a decision | Edit the record here in the same pull request as the code |
| Automation | Every push runs `:core:test` and `:app:assembleDebug` |
| Naming | Events in past tense or as facts (`WifiLost`), functions as verbs (`reconcile`) |
| Comments | Explain *why*, not *what* |
| Never commit | Real premise coordinates, BSSIDs or Wi-Fi passwords. Use the sample values. |

---

## 10. How this grows into APGS

The MVP is small on purpose, but its joints are where the wider research will need them.

| Future step | What changes | What stays |
|---|---|---|
| Finer capabilities (face recognition, OCR) | New `Capability` values and one control each | Engine, evaluator, log |
| Bluetooth beacon discovery | A new monitor and a new trigger type | Everything after the event |
| Policies from a premise or server | A new source in `PolicyRepository`, with signature checks | Policy model |
| Personal preferences ("don't record me") | A second source of restrictions, merged with the premise's | Enforcer |
| Glasses, robots, drones | New adapters for each device | All of `:core` |
| Proof of compliance | A signed version of the event log | Event vocabulary |

**What is new in APGS is not this step.** Commercial MDM products already restrict cameras by location. The MVP provides a measured, open and well-understood foundation, plus evidence about the limits of today's platforms, especially for the microphone.

---

## 11. Glossary

| Term | Meaning |
|---|---|
| **ADB** | Android Debug Bridge, the command-line tool that talks to a phone over USB |
| **Adapter / port** | A port is an interface the core defines. An adapter is the Android code that implements it. |
| **BSSID** | The hardware address of one Wi-Fi access point on one band |
| **Device Owner** | The Android role with full management control of a phone |
| **Direct boot** | The state after a reboot and before the first unlock |
| **Fail-closed / fail-open** | Block, or allow, when the agent cannot tell |
| **Foreground service** | A long-running background task with a permanent notification |
| **Geofence** | A circle on the map, given by a centre and a radius |
| **MDM** | Mobile Device Management, software companies use to control their phones |
| **Reconcile** | Compare the desired state with the actual state and fix the difference |
| **SSID** | The visible name of a Wi-Fi network |
