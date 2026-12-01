# iOS — Install & Build

> The current repository documents an unsigned iOS IPA for personal sideloading through AltStore or
> SideStore. This is a development/evaluation route, not a maintenance-free family install: signing and
> refresh depend on the sideloader and its account/device setup. See **[Install (sideload)](#install-sideload)**.
> The native `NOOPiOS` target can also be built from source on macOS with Xcode (**[Build from source](#build-from-source)**).
> CI has an app-build workflow for the macOS and iOS schemes; a successful compile does not prove iPhone BLE,
> HealthKit entitlements, background collection, or a release update journey.

## Install (sideload)

The release `.ipa` is unsigned. iOS will not run an unsigned app, so the sideloading tool signs it
with the Apple account configured by the user. This route requires a computer/sideloading setup and
periodic refresh; it is not equivalent to an App Store install.

1. **Install a sideloader on your computer** — [AltStore](https://altstore.io) or
   [SideStore](https://sidestore.io) (both free). Follow their one-time setup (it installs a helper +
   AltStore/SideStore onto your iPhone using your own Apple ID).
2. **Download `NOOP-v<version>-ios.ipa`** from [Releases](https://github.com/MatB57/noop/releases) to your iPhone (or your
   computer, then AirDrop/transfer it).
3. **Open the `.ipa` with AltStore/SideStore** (Share → AltStore, or the app's "+" button). It signs
   and installs NOOP. First launch may need **Settings → General → VPN & Device Management → trust
   your Apple ID**.

### Add the release source (optional)

Add the NOOP source in AltStore or SideStore if you want published releases to appear in that client. This
only improves release discovery. It does not guarantee installation, background refresh, or re-signing.

**Source URL:** `https://raw.githubusercontent.com/MatB57/noop/main/altstore-source.json`

- In AltStore, open **Browse**, tap **?**, paste the raw URL, and choose **Add Source**.
- In SideStore, open **Browse** or **Sources**, tap **? Add Source**, paste the same URL, and add it.

Check the current release and the sideloader's status before updating. A periodic signing refresh may still
require the sideloader's helper, account, network, and user action.

> ### Sideloading limits
> - **Periodic signing refresh.** A free Apple ID signature expires and must be refreshed through the sideloader. Background refresh depends on its helper, device/network conditions, and account setup; NOOP cannot refresh its own signature.
> - **Entitlements depend on the signed artifact.** HealthKit and widgets/Live Activities require valid entitlements and provisioning. Do not assume a free-signed IPA has them; check the release signing profile and verify the features on the target iPhone.
> - **This is not a hands-off install.** Users must maintain the sideloader/signing route. App Store or TestFlight distribution and its ownership are not established by this guide.

iOS shares the cross-platform Swift packages with macOS, so the number-crunching (recovery, strain,
HRV, sleep) is the **same code**. This does not establish identical runtime behavior: iOS scheduling,
permissions, signing entitlements, and CoreBluetooth background execution differ from macOS. Background
BLE restoration is best-effort under iOS lifecycle rules; the app cannot promise uninterrupted collection
or execution. Live BLE, reconnect, and backfill behavior must be validated on a real iPhone and reported
separately from CI compilation.

## Build from source

To build from source and use a signing identity you control, configure the required bundle IDs, App Group, and entitlements, then run
`xcodegen generate`, then build the **`NOOPiOS`** scheme in Xcode. The reconciliation that brought the
[PR #42](../../../pull/42) port onto current `main` is summarised in **"Lessons from the fold-in"**
below.

> 🛠️ **Signing it under your own Apple ID** (thanks @gingerbeardman for the recipe). Apple requires a
> bundle id and an app group that are unique to *your* developer account, so for each target that has
> them (the `NOOPiOS` app **and** the `NOOPiOSWidgets` extension):
> 1. **Select your Team** (Signing & Capabilities).
> 2. **Change the bundle id** to your own reverse-domain prefix (e.g. `com.yourdomain.noop`).
> 3. **Change the App Group** to match (e.g. `group.com.yourdomain.noop`) — the app and the widget
>    extension must share the *same* group.
>
> Set the team + bundle prefix in **`project.yml`**, and set the App Group **once** via the
> **`APP_GROUP_ID`** build setting there — both targets' entitlements/Info.plist reference
> `$(APP_GROUP_ID)`, and the runtime `WidgetSnapshot.suiteName` reads it back from the Info.plist, so
> there's a single value to change and nothing hard-coded in Swift. Then re-run `xcodegen` so the
> change survives regeneration instead of being overwritten. The App Group is only needed for the
> **widgets / Live Activity** — if you don't need those, you can skip wiring it and the core app still builds.

> ℹ️ **Cross-platform engineering lives in [`CROSS_PLATFORM.md`](CROSS_PLATFORM.md)** — the shared-code
> boundary across the macOS / iOS / Android clients, the `Platform.swift` shim convention, the
> Swift↔Kotlin parity discipline, and the playbook for adding a feature across all three. Read that
> first if you're building something that should land on more than one client.

This document describes the current native iOS client, its build and install paths, implemented integrations,
and remaining platform and distribution checks. Core tracking data is stored locally. Optional AI and MCP
flows have separate data-sharing behavior; see the privacy and MCP documentation.

> **Not affiliated with WHOOP.** NOOP is an independent, unofficial project. It is
> not affiliated with, endorsed by, or connected to WHOOP, Inc. "WHOOP" is used
> nominatively only to identify the hardware the app interoperates with — your own
> device and your own data. NOOP performs no DRM circumvention and ships no WHOOP
> proprietary code, firmware, or assets. **NOOP is not a medical device;** all
> metrics (HR, HRV, recovery, strain, sleep, SpO₂, temperature) are approximations
> and not clinically validated.

The reverse-engineering that makes any of this possible is built on prior
community work: the WHOOP 4.0 protocol from **`johnmiddleton12/my-whoop`** and
the WHOOP 5.0 / MG protocol from **`b-nnett/goose`**. See [`../ATTRIBUTION.md`](../ATTRIBUTION.md).

---

## Current iOS status

The repository already contains a native iPhone target. The sections below describe the current implementation; the historical fold-in notes at the end are background, not a list of work still required to create the target.

- `NOOPiOS` and `NOOPiOSWidgets` are defined in [`project.yml`](../project.yml). The app entry point is `StrandiOS/App/StrandiOSApp.swift`; it uses the iOS tab shell and the shared SwiftUI screens.
- The shared packages support iOS 16 and later. The iOS app includes CoreBluetooth, HealthKit, App Intents, widgets, and Live Activities.
- The documented release install is an unsigned IPA sideloaded through AltStore or SideStore. This requires an external signing/refresh workflow and is not a maintenance-free installation path. App Store or TestFlight distribution, signing ownership, and the account needed for HealthKit/widget entitlements remain release decisions.
- Background BLE restoration is best-effort. iOS controls wakeups and may suspend or terminate the process; NOOP cannot promise uninterrupted collection. A build or simulator run does not prove background reliability.

### Shared packages

| Package | iOS role |
|---|---|
| `WhoopProtocol` | BLE framing, CRC, and protocol decoding without platform APIs. |
| `WhoopStore` | GRDB/SQLite persistence and migrations. |
| `StrandAnalytics` | Shared health and activity calculations. |
| `StrandImport` | WHOOP and Apple Health import models and parsers. |
| `StrandDesign` | Shared SwiftUI components and charts. |

### CoreBluetooth configuration

The iOS target configures `CBCentralManagerOptionRestoreIdentifierKey` in the shared `BLEManager` iOS initializer, and [`StrandiOS/Resources/Info.plist`](../StrandiOS/Resources/Info.plist) declares `bluetooth-central`. The macOS initializer intentionally has no restoration identifier. `willRestoreState` and the powered-on path attempt to resume the saved peripheral, subject to iOS lifecycle policy and permissions.

CoreBluetooth behavior must be checked on a physical iPhone with a real strap. Simulator or CI compilation cannot prove background relaunch, reconnect, offload continuity, or recovery after protected data becomes available. Current source-level work and open device checks are tracked in [`PROJECT_REBOOT.md`](PROJECT_REBOOT.md).

### Platform-specific surfaces

| Surface | Current iOS implementation or limit |
|---|---|
| Main navigation | `RootTabView` in `StrandiOS/App/RootTabView.swift` provides Today, Trends, Sleep, and More. |
| Menu bar glance | iOS uses WidgetKit widgets and ActivityKit Live Activities under `StrandiOS/Widgets/`. Their refresh frequency is controlled by iOS. |
| App actions | Supported portable actions are exposed through `Strand/System/NOOPAppIntents.swift`. Locking the phone is not available to a third-party app; the lock-screen action is omitted from iOS choices. |
| Clipboard | `PlatformPasteboard` in `Strand/System/Platform.swift` selects `UIPasteboard` on iOS and `NSPasteboard` on macOS. |
| File access and sharing | iOS uses the document picker and app Documents folder. It does not have Finder or unrestricted filesystem access. |
| Notifications and automation | iOS permissions and Shortcuts execution differ from macOS. Background execution of arbitrary user Shortcuts is not promised. |

### HealthKit behavior

`StrandiOS/Health/HealthKitBridge.swift` reads supported Apple Health samples on-device. Writing is a separate NOOP opt-in in the Apple Health screen, independent of the per-type HealthKit permission. Previous HealthKit share grants do not enable the new opt-in; users must turn it on explicitly after updating. Reading remains available when previously opted in.

The current writer shares only resting heart rate and respiration, and only when those fields have persisted BLE provenance. SpO2 remains disabled because the compute pipeline does not yet establish provenance from raw optical samples. NOOP's HRV is RMSSD, while HealthKit's HRV type represents SDNN, so NOOP does not write HRV as SDNN. Only fields tagged with persisted BLE provenance by the compute pipeline are eligible. The additive sample-evidence migration records stream, timestamp, and payload identity only for newly inserted BLE inputs. A computed field must use a BLE-registered owner and every raw input row in its window must have matching BLE evidence; a source label alone or a mixed imported/BLE window is insufficient. Provenance is then stored per field in the additive `dailyMetric` migration. Old rows and raw samples remain ineligible until a later calculation has attributable BLE evidence. Imported WHOOP, Oura, Fitbit, Garmin, Apple Health, Health Connect, and unknown/source-only summaries are not written back, including when used as a fallback. No filtering depends on a device identifier or matching metric values. Turning write-back off does not remove existing NOOP-authored HealthKit samples. New writes skip a type/day when the matching legacy ExternalUUID sample still exists; the user must remove the old sample in Apple Health before NOOP resumes that type/day. A HealthKit query error also skips the write. This avoids duplicates while retaining existing samples.

HealthKit permission is still checked independently for each sample type. Revoking a type's permission can prevent later writes for that type; independent types are handled separately. NOOP rechecks its write opt-in immediately before each save. A save already submitted to HealthKit cannot be recalled if the user turns the opt-in off while that save is in flight. Existing samples remain in HealthKit unless the user removes them.

Apple Health HRV is SDNN, while the NOOP `hrv` signal is RMSSD. NOOP must not label or write RMSSD as SDNN. HealthKit access depends on the signed app's entitlement and user consent; a source build or unsigned artifact does not prove that a particular signing identity has the needed entitlement. This bridge does not send samples directly to an AI or MCP provider. Separately configured AI/MCP flows have their own privacy behavior, documented in the README and [`MCP.md`](MCP.md).

### Build and distribution

Generate the Xcode project from `project.yml` with XcodeGen, then build the `NOOPiOS` scheme on macOS with Xcode. The repository CI workflow compiles app schemes, but iOS release signing and real-device behavior have separate gates. This Windows environment has no Xcode toolchain, so no local iOS build or device validation is claimed here.

The current sideload instructions above are useful for development and personal evaluation, but they require the user to maintain the sideloader/signing path. A simple install and update experience for a family member requires a deliberate distribution choice, working release credentials, and a verified update/rollback procedure. The repository does not yet establish those ownership details.

---

## Historical iOS port notes

The following notes document the earlier iOS fold-in. They explain why platform-specific files exist, but the target and capabilities described as future work in the original port plan are now implemented. Use the current-status sections above for present behavior.

## Lessons from the fold-in (v1.94)

How PR #42's port was brought onto current `main` — useful the next time a screen has to span platforms.

- **Don't merge a stale port; reconcile it.** PR #42 was ~9 releases behind (139 commits, conflicting). A direct merge would have fought conflicts in shared files the macOS app *also* uses. Instead we stood up a **fresh `StrandiOS` target** on current `main` and **harvested** the field-proven iOS-only files (app shell, HealthKit, widgets, App Intents, the `Platform`/`DocumentPicker`/`FileExport` shims), then applied small guards to the shared screens. The shared **packages already built for iOS** (every `Package.swift` declares `.iOS(.v16)`), so ~90% of the code needed nothing.
- **The macOS-only API surface is small + enumerable.** Folding in iOS only required touching these in shared code: file dialogs (`NSSavePanel`/`NSOpenPanel` → `DocumentPicker`/`FileExport`), `NSWorkspace.activateFileViewerSelecting` ("reveal in Finder", `#if os(macOS)`-guarded out), clipboard/`NSImage`/`NSWorkspace.open` (→ `Platform.*`), `MacActions.lockScreen` (returns false on iOS) / `runShortcut` (→ `PlatformOpen`), and two macOS-only SwiftUI modifiers (`.toggleStyle(.checkbox)`, `.onExitCommand`). The macOS-only *files* (`StrandApp`, `RootView`, `MenuBar`, notification settings) are **excluded from the iOS target** in `project.yml`.
- **`ContentView` vs `RootTabView`.** macOS uses a `NavigationSplitView` sidebar (`ContentView` → `RootView`); iOS uses a `TabView` (`RootTabView`). The fold-in's one real drift was `ContentView` (not excluded) referencing the excluded `RootView`. Fix: exclude `ContentView.swift` from iOS and render `RootTabView` via `iOSRootView`, which reproduces the same onboarding / Terms / What's-New gates around the tab bar.
- **CI is stricter than a bleeding-edge local Xcode — on purpose.** The first `app-build` run was red: `AppleHealthView` interpolated a `String?` into a `LocalizedStringKey` subtitle (`"\(optional)"`). A current local Xcode tolerates it as a deprecation (and renders `Optional(...)`); the runner's older Xcode rejects it. The maintainer can't device-test iOS, so the **CI compile gate on an older Xcode is the safety net** — treat its failures as real and fix the source (don't pin the runner to bleeding-edge).
- **Anonymity when harvesting a community branch:** the fetched PR branch carried a real-name commit author. The pre-push hook scans `git log --all`, so **delete the fetched PR ref (and any worktree branches) before pushing**, and re-author harvested files as `NoopApp`. (`git checkout <ref> -- <paths>` brings the *content*; commit it yourself.)

---

*The core tracker stores health data locally. Optional networked AI and separately configured MCP clients have different data-sharing paths; this repository documents their consent and platform limits separately.*
