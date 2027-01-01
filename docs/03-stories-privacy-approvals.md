# APGS PoC Agent: User Stories, Privacy Assessment and Approvals

**Project:** AI Privacy Governance System (APGS), Phase 0 / Proof of Concept  
**Team:** Monika Katiyar, Yash Dudhatra  
**Version:** 1.0 (draft for team review)  
**Companions:** [Implementation Specification](01-implementation-spec.md) · [Architecture and Decisions](02-architecture-and-decisions.md)

> Confidential - AI Privacy Governance Research. © 2026 Monika Katiyar. All Rights Reserved.

This document adds three things the first two do not cover: who the app is for, what it means for their privacy, and who has approved what. Requirement (FR, NFR), slice (S) and test (TC) numbers refer to the Implementation Specification.

---

## 1. Personas

These are working assumptions, not the result of interviews. Correct them as you learn more.

| Persona | Who they are | What they want | What worries them |
|---|---|---|---|
| **Device user** | Carries an enrolled test phone | A phone that works normally outside the premise | Being tracked, or missing an important call |
| **Premise owner** | Responsible for a boardroom, lab or ward | No photos, video or recordings inside | A rule that looks enforced but is not |
| **Administrator** | Sets up the phones and policies | Quick setup, clear errors, a way to undo everything | A phone stuck in the blocked state |
| **Tester / researcher** | Runs the trial and writes the report | Evidence they can measure and repeat | Results they cannot explain |

---

## 2. User stories

| ID | Story | Accepted when | Requirements | Slices |
|---|---|---|---|---|
| US-1 | As a **premise owner**, I want cameras to turn off when an enrolled phone enters, so that nobody can take pictures inside. | TC-03, 05, 06 and 08 pass | FR-1, 3, 4 | S02, S11, S12 |
| US-2 | As a **premise owner**, I want microphones muted inside, or to be told exactly where that fails, so that I know what I can rely on. | TC-07 and 24 are complete, and the S03 table is filled in | FR-2 | S03 |
| US-3 | As a **device user**, I want my camera and mic back when I leave, without doing anything. | TC-04 and 09 pass | FR-5 | S11, S12 |
| US-4 | As a **device user**, I want to be heard on any phone call, including an emergency call, wherever I am. | TC-22 and 23 pass on every phone | FR-6 | S10 |
| US-5 | As a **device user**, I want to see when and why my phone is restricted, so that I do not think it is broken. | The notification names the premise and what is off | FR-10 | S14 |
| US-6 | As a **device user**, I want the app to record as little about me as possible. | The checks in Section 3.5 pass | NFR-5, FR-11 | S04, S14 |
| US-7 | As an **administrator**, I want to change a policy without rebuilding the app, and to be told precisely what is wrong with a bad file. | S06 tests pass | FR-8 | S06 |
| US-8 | As an **administrator**, I want to release a phone completely when the trial ends. | The app can be removed and both capabilities work | FR-7 | S01 |
| US-9 | As a **premise owner**, I want the restriction to survive a reboot, a crash, or location being switched off. | TC-11, 13, 15, 16 and 25 pass | FR-7, 9 | S09, S13 |
| US-10 | As a **tester**, I want every change logged with a time and a reason, so that I can measure speed and explain results. | Latency can be calculated from the log alone | FR-11, NFR-1, 2 | S04 |

---

## 3. Privacy assessment

This is a first assessment by the project team. It is not legal advice. Before testing with anyone outside the team, check what applies locally, for example the Digital Personal Data Protection Act if testing in India, and any rules of your employer or university.

### 3.1 Why we process personal data

Only to find out whether a phone can detect a premise and switch its capture functions off and on. The data must not be used to check attendance, performance or behaviour.

### 3.2 What is processed

| Data | Used for | Stored? | Where | Kept until |
|---|---|---|---|---|
| Exact location | Distance to the premise | **No.** Used in memory, then discarded | n/a | Seconds |
| Distance to the premise | Test evidence | Yes | Log on the phone | Report complete |
| Name and BSSID of the **premise** Wi-Fi | Test evidence | Yes | Log on the phone | Report complete |
| Name and BSSID of **other** networks | Comparing with the policy | **No.** Logged only as "other" | n/a | Seconds |
| Enter and exit times | Test evidence | Yes | Log on the phone | Report complete |
| Start and end time of phone calls | Proving that FR-6 works | Yes, without numbers or names | Log on the phone | Report complete |
| Photos, video, audio, messages, contacts | Nothing | **Never accessed** | n/a | n/a |

The app cannot send data, because it does not request internet permission. Logs leave the phone only when a team member copies them over USB.

### 3.3 Risks and controls

| # | Risk to the person | Level before | Control | Level after |
|---|---|---|---|---|
| P1 | Cannot be heard in an emergency call | High | Mic released during all cellular calls (FR-6), plus a second phone until S15 | Low once TC-22 and 23 pass. **High until then.** |
| P2 | Movements can be reconstructed from the log | High | No coordinates. Distance only. Other networks are not named. | Low |
| P3 | Enter and exit times used as an attendance record | Medium | Purpose limited by 3.1, access limited to the team, logs deleted after the report | Low |
| P4 | Location is locked on, so *other* apps can use it too | Medium | Explained in the consent form. Use dedicated phones with few apps installed. | Medium, accepted for the trial |
| P5 | A recording is silent and the person does not notice | Medium | Notification while inside | Low |
| P6 | The person feels unable to refuse | Medium | Taking part is voluntary, with no consequence for refusing or stopping | Low |
| P7 | A lost phone exposes its log | Low | Only the data in 3.2, phone lock required, old entries overwritten | Low |
| P8 | The phone stays blocked after leaving | Medium | *Release all* button and the ADB cleanup command | Low |

### 3.4 What participants must be told and agree to

- [ ] What the trial is for, and who runs it
- [ ] That the camera and microphone will stop working inside the premise
- [ ] That recordings may be silent with no error message
- [ ] That location is switched on and cannot be switched off during the trial
- [ ] What is logged, who sees it, and when it is deleted (table 3.2)
- [ ] That a second phone should be carried for emergencies
- [ ] That they can stop at any time, and how to do so
- [ ] Who to contact with questions: ____________________

People inside the premise who are not taking part are not affected. The app does not detect or record other phones.

### 3.5 Checks before the trial

- [ ] The built app requests no `INTERNET` permission
- [ ] A full day's log contains no coordinates, phone numbers or names of other networks
- [ ] TC-22 and TC-23 pass on every phone used
- [ ] Removing the app restores the camera, mic and location setting
- [ ] A named person is responsible for deleting the logs: ____________________

**Repeat this assessment** if the project adds personal phones, a server, Bluetooth, or any data not listed in 3.2.

---

## 4. Approvals

Nothing in this table has been approved yet. Fill it in at the review meeting, and commit the change so that Git records who approved it and when.

| # | What is approved | Needed before | Approved by | Date | Conditions |
|---|---|---|---|---|---|
| A1 | Requirements and user stories | S07 | | | |
| A2 | Changes to the problem statement (Implementation Specification, Section 2) | S07 | | | |
| A3 | Answers to the open questions (Implementation Specification, Section 14) | S07 | | | |
| A4 | Architecture decisions D-01 to D-19 | S07 | | | |
| A5 | Privacy assessment (Section 3) | Any phone leaves the desk | | | |
| A6 | Permission to test at the chosen premise | S11 | | | |
| M0 | Switches work, and the microphone result is accepted | S09 | | | |
| M1 | The brain passes all worked examples | S09 | | | |
| M2 | Wi-Fi demo | S12 | | | |
| M3 | Geofence demo | S14 | | | |
| M4 | Final report and demo video | Project close | | | |

### Agenda for the review meeting

1. Read the changes to the problem statement together (A2).
2. Decide each open question (A3). The choice of premise is the one only the team can make.
3. Correct the personas and stories (A1).
4. Challenge at least three architecture decisions (A4). D-09, D-10 and D-13 affect people most.
5. Go through the privacy risks (A5).
