# SystemUI and device integration contract

## Siri configuration and credential security

`Settings.Secure["ios27_siri_config"]` remains a JSON string containing non-secret Siri configuration only: `enabled`, `wake_word`, `side_button`, `provider`, `base_url`, `model`, capability booleans, `history`, and TTS settings (`tts_enabled`, `tts_engine`, `tts_language`, `tts_rate`, `tts_pitch`). It must never contain `api_key` or any credential. `Settings.Secure["ios27_ui_preferences"]` is a separate non-secret JSON string containing only `reduce_motion`, `reduce_transparency`, and `increase_contrast` booleans; Settings owns writes, and the Launcher, Clock, App Store, and Siri overlay read it with default-false fallbacks. Siri API credentials are owned by the Siri app UID and stored in `ios27_siri_keystore` as Base64 strings `api_key_iv` and `api_key_ciphertext`; key material is an AndroidKeyStore AES-256 key alias `com.ios27.siri.api-key.aes-gcm.v1`. Encryption is `AES/GCM/NoPadding`, with a fresh random 96-bit IV per encryption and a 128-bit authentication tag. The alias and ciphertext are removed together by explicit clear/rotate.

Settings submits a secret only as transient data in a Binder `ContentResolver.call` to `content://com.ios27.siri.config`. The exported Siri provider enforces signature permission `com.ios27.siri.permission.CONTROL`, declared by Siri and requested by platform-signed Settings. Supported calls save, clear/rotate, has-key, and test backend; no method returns the secret. API-key edit text is never written to Settings preferences or Secure JSON. A legacy secret in Settings-owned `ios27_siri` preferences or `ios27_siri_config` is encrypted by Siri first; Settings removes legacy plaintext only after Siri confirms encrypted commit. Siri can migrate its own legacy preference itself. No Siri-UID operation attempts a privileged `Settings.Secure` write.

## Verified key inventory (source inspection)

| App | SharedPreferences file | Keys and value types | Settings.Secure key(s) |
|---|---|---|---|
| Clock | `clock_state` | `stopwatch_running` Boolean; `stopwatch_elapsed`, `stopwatch_started_at`, `timer_duration`, `timer_remaining`, `timer_deadline_elapsed` Long; `timer_boot_count`, `font_weight`, `accent_color`, `text_color` Int; `stopwatch_laps` JSON String; `zones` StringSet; `timer_running` Boolean; `font_style` String | `ios27_clock_style`: JSON String (clock appearance fields); reads `ios27_ui_preferences` JSON |
| Settings home | `ios27_settings` | `dark_appearance`, `compact_rows`, `reduce_motion`, `reduce_transparency`, `increase_contrast` Boolean; `store_manifest_url`, `clock_style` String | `ios27_store_manifest_url`: URL String; `ios27_clock_style`: JSON String; `ios27_ui_preferences`: JSON String with the three non-secret accessibility/display booleans |
| Siri / Siri Settings | `ios27_siri` | configuration strings (`provider`, `base_url`, `model`, TTS language/rate/pitch) and booleans (enabled, triggers, capabilities, history, TTS); legacy `api_key` string is migration-only and removed; `conversation_history` legacy clear target | `ios27_siri_config`: non-secret JSON String only; legacy `api_key` field is removed by Settings migration |
| Siri credential store | `ios27_siri_keystore` | `api_key_iv`, `api_key_ciphertext`: Base64 String values only; encrypted with AndroidKeyStore | none; overlay reads `ios27_ui_preferences` for reduced motion/transparency/contrast |
| Launcher | `launcher_layout` | `widget_ids` StringSet; `app_order`, `folders` JSON/String String | reads `ios27_ui_preferences` JSON for motion/transparency/contrast fallbacks |
| AppStore | `store_state` | `generatedAt` String | reads `ios27_store_manifest_url` URL String and `ios27_ui_preferences` JSON |

Names and types above reflect the inspected Kotlin call sites; this is an inventory, not a claim that all runtime/platform permission behavior has been tested. Settings' `ios27_siri` SharedPreferences are Settings-UID-local and distinct from Siri's same-named preferences; migration handles both relevant legacy locations through their owning apps/provider.

## Device and platform integration

Target device is Redmi 10C (`fog`), Qualcomm bengal / Adreno 610, arm64, dynamic partitions. Keep SELinux enforcing, grant least privilege, and do not introduce broad domains or relax policy to make the UI work. App Store package verification and signed/fail-closed installation behavior are outside the Siri credential change and must remain intact.

## Cohesive UI and interaction contracts

`Ios27Settings` provides a dedicated **Firmware System Settings** group alongside its `ios27` preferences. Its Network & Internet/Wi-Fi, Connected Devices/Bluetooth, Display & Brightness, Sound & Vibration, Apps & Notifications, Battery, and System/About Phone entries launch documented `android.provider.Settings` or `Intent.ACTION_POWER_USAGE_SUMMARY` actions. Each tries ordered fallbacks, checks `PackageManager.resolveActivity`, catches launch failures, and shows an unavailable-on-this-firmware message rather than crashing. These are links into the installed firmware's actual settings activities, not copied or simulated settings screens.

Settings, Clock, and App Store use the same light canvas/surface/blue-accent visual language; Siri Settings follows the Settings app dark-appearance preference. Cards use near-opaque layered fills, rounded corners, and fine edge highlights rather than expensive animated blur. Launcher uses a restrained gradient wallpaper, translucent rounded dock, rounded search field, and consistent pill controls. Settings persists non-secret reduce-motion/transparency and contrast preferences in `ios27_ui_preferences`; consuming modules use static/opaque/high-contrast fallbacks and avoid detached-view animation. The Siri overlay blur-behind is API 31+ only and is disabled when reduced transparency is selected. Catalog/list cards keep large readable touch targets and concise primary/secondary text. App Store distinguishes Get, Update, and Open by comparing the verified catalog release version with the installed package version; PackageInstaller remains user-confirmed when Android requires confirmation, and signed-manifest / HTTPS verification remains fail-closed.

Use short alpha transitions for list/tab changes and Android `HapticFeedbackConstants` for user-initiated navigation and high-value actions. Do not run permanent animations while views are detached: Siri's edge-glow animator starts on attach and is canceled on detach. Prefer stable flat/translucent surfaces over real-time blur in scrolling lists; blur-behind is an optional API 31+ overlay enhancement and must retain a legible opaque fallback. Search, empty/error/loading messages, and asynchronous install/network status remain visible and should not block the main thread.

SystemUI integration should call the Siri service only through explicit, permission-guarded interfaces. Validate overlay, microphone foreground service, permissions, wake-word behavior, and hardware-specific rendering on the target build/device. This repository's app modules do not replace AOSP Keyguard/SystemUI/Quick Settings or implement OS-owned lock-screen controls; those changes require the complete platform source tree and must use supported framework extension points rather than app-level imitation. Phone/Messages/FaceTime/Safari/Mail/Photos/Maps/Health/Wallet/Home and cloud services are not implemented as first-party apps here; Settings routes to Android's installed system activities when available and must not claim Apple/iCloud service compatibility. StandBy, Live Activities, true subject-depth wallpaper compositing, AirDrop, CarPlay, satellite SOS, and hardware Action Button/Camera Control require platform services or hardware integration not present in this app tree. Do not infer successful integration from source inspection alone.

## Verification recipes

In a complete AOSP/LineageOS checkout that includes this tree, run `source build/envsetup.sh && lunch ios27_fog-userdebug && m Ios27Settings Ios27Launcher Ios27Clock Ios27AppStore SiriAssistant`. Run XML/resource checks from the repository with `python3`/`xml.etree.ElementTree`, plus `git diff --check`; these do not replace AAPT/Soong resource linking or Kotlin compilation. On a connected target, run `adb devices`, install the built platform-signed packages with `adb install -r <apk>` (or use the ROM image), then smoke-test app navigation/search, clock alarm/timer/stopwatch lifecycle, App Store Get/Open/Update and installer confirmation, Siri provider permission denial/allow paths, overlay attach/detach, and accessibility/contrast at target display density. Use `adb logcat` during tests to check for crashes and ensure no credentials are emitted.

## Repository build and verification harness

The harness is self-contained Python 3 plus Bash and uses no pip dependencies:

```bash
python3 tools/ios27_verify.py
bash -n tools/build_ios27_fog.sh
python3 -m py_compile tools/ios27_verify.py
# Optional when installed:
shellcheck tools/build_ios27_fog.sh
```

The offline pass checks the required Soong module blocks (`Ios27Settings`, `Ios27Launcher`, `Ios27Clock`, `Ios27AppStore`, `SiriAssistant`) and their declared Kotlin sources/static-library dependencies; parses app manifests/layouts/drawables/values; resolves local XML and Kotlin `R.*` references; and verifies credential and shared-preference contracts. It detects `kotlinc`, `aapt2`, `d8`, `apksigner`, `adb`, SDK environment variables, and a full Android tree. When `aapt2` is available it compiles the four app resource directories into ignored intermediate artifacts under `out/ios27-verification/aapt2/`. This is only resource compilation, not app/Kotlin compilation or an APK. SDK command-line tools alone cannot build these modules because Android framework APIs, Kotlin/Android integration, platform signing, and Soong dependencies are required.

For a real, integrated AOSP/LineageOS checkout, ensure this repository's `packages/apps/Android.bp` and source/resource directories are at `$ANDROID_BUILD_TOP/packages/apps`, and ensure the `ios27_fog` product is defined and included in the tree. Then run:

```bash
python3 tools/ios27_verify.py --build
# Or explicitly:
source build/envsetup.sh
lunch ios27_fog-userdebug
m Ios27Settings Ios27Launcher Ios27Clock Ios27AppStore SiriAssistant
```

The wrapper searches `ANDROID_BUILD_TOP` or parent directories for `build/envsetup.sh`, validates that expected module names are visible in `packages/apps/Android.bp`, sources the real environment, runs the listed Soong targets, and reports matching APK paths under `ANDROID_PRODUCT_OUT` (or `out/target/product/fog`). It does not create or emulate AOSP/LineageOS files; if the tree/product integration is missing it exits with actionable diagnostics. To select a tree explicitly, use `ANDROID_BUILD_TOP=/path/to/android/tree python3 tools/ios27_verify.py --build`.
