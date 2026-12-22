# Listen For M6: quality program on the Asus

The owner wants Listen For to be **rock solid in the background**, **butter smooth**, **delightful (motion and haptics)** and to have a **detailed, focused onboarding**. All builds, emulators and tests run on the **Asus** (Ubuntu, 12 cores, 22 GB RAM, RTX 3050, about 54 GB of free disk), because the PC is busy with other projects. The boss (an Opus session on the PC) writes the briefs, reviews the evidence and merges. Sonnet worker sessions do the hands-on work.

- Repo: `~/projects/ListenFor` on the Asus (`master` is the base). It came from the PC repo as a git bundle; the remote is named `pc-bundle`.
- **Don't use subagents (the Agent tool).** Do the work yourself in your session.
- Don't touch other projects on the Asus (`~/jiggle-asus`, `~/romp`, Blender and so on).

## Workers
| Worker | Branch / folder | Scope |
|---|---|---|
| **W0 Setup + audit** | `master` in `~/projects/ListenFor` | Toolchain, emulators, audio injection, the baseline build/tests, then the baseline audit → `review/M6/AUDIT.md` |
| **W1 Reliability + engine** | its own worktree, branch `m6-reliability` | Background survival, crashes and ANRs, the service and audio pipeline, detector CPU, health reporting, soak tests |
| **W2 Experience** | its own worktree, branch `m6-experience` | Onboarding, motion engine polish, the haptics language, delight, accessibility, rendering the health UI |
| **W3 Performance + release QA** (later) | after W1 and W2 merge | Baseline profiles, jank and startup, APK size, the final soak and full regression |

W1 and W2 run in parallel. They start reading the code and planning straight away, but **don't build or start an emulator until `~/projects/ListenFor/.m6/SETUP-DONE` exists**. Then they `git merge master` to get W0's scripts.

## Shared Asus rules
- **RAM:** at most one emulator per worker, started with `-memory 2048`. Gradle uses `org.gradle.jvmargs=-Xmx2g`, `kotlin.daemon.jvmargs=-Xmx1536m` and `--max-workers=4`. Before you start an emulator, check that `free -g` shows at least 6 GB available. If not, wait, and say so in your notes. Stop your emulator and Gradle daemons when you finish a stretch of work.
- **Disk:** keep `df -h /` at 18 GB or more free. SDK, AVDs and caches stay in `~/Android` and `~/.gradle`. No files in other users' or projects' folders.
- **Audio isolation:** each worker's emulator uses its **own** PipeWire/Pulse null sink and source (`lf_w0`, `lf_w1`, `lf_w2`), so injected knocks never leak between emulators. W0 provides `tools/asus/emu-start.sh <worker>` and `tools/asus/inject.sh <worker> <wav> [gain_db]`.
- **Hard product rules (unchanged):**
  - built-in mic only
  - never SCO, `setCommunicationDevice` or `MODE_IN_COMMUNICATION`
  - **no INTERNET permission**
  - data leaves the phone only through the user's own share tap
  - no analytics
- **Release signing:** `app/build.gradle.kts` has Runway versioning and upload-key wiring. Keep it intact. Never add, print or commit keystores, passwords or secrets. Use debug builds, or a `benchmark` build type signed with the debug key.
- **Detector maths:** any change to detector code must keep the existing Kotlin↔Python parity fixtures and tests green (`model/fixtures/**`, the JVM and instrumentation parity tests). `model/data` isn't on the Asus, and that's fine.
- **Commits:** small and descriptive. Never commit `model/data/`, build outputs, AVDs or recordings over 20 MB (put big evidence in `~/lf-evidence/` and link to it).
- **Evidence for the boss:** every claim backed by a file:
  - screen recordings: `adb shell screenrecord` → mp4, kept under 15 MB each
  - screenshots
  - logs, metric JSON
- Each worker writes `review/M6/<worker>/STATUS.md` in plain words, with what's done, the numbers, what's left and links to evidence. LAST, it creates `review/M6/<worker>/DONE.txt`.

## Shared health API (W1 implements, W2 renders)
To avoid merge conflicts, **both workers create this exact file** at `app/src/main/java/com/littyl/listenfor/ListeningHealth.kt` in their first commit. Only W1 changes its behaviour later. W2 may only add UI in other files.

```kotlin
package com.littyl.listenfor

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Problems that stop or weaken listening, each with a plain fix. W1 fills it; W2 renders it. */
enum class HealthIssue(val blocking: Boolean) {
    MicPermissionMissing(true),
    NotificationsBlocked(true),
    FullScreenAlertsBlocked(false),
    BatteryRestricted(false),
    MicInUseByAnotherApp(true),
    StoppedBySystem(true),
    NoDoorSoundTaught(false),
    StorageLow(false),
}

data class ListeningHealth(
    val listening: Boolean = false,
    val issues: List<HealthIssue> = emptyList(),
)

object HealthBus {
    private val state = MutableStateFlow(ListeningHealth())
    val health: StateFlow<ListeningHealth> = state
    fun publish(value: ListeningHealth) { state.value = value }
}
```

W2 owns the copy, the screens and how each issue is fixed in the UI: deep links to the right system settings page, with a short "why". W1 owns detecting each issue and publishing it.
