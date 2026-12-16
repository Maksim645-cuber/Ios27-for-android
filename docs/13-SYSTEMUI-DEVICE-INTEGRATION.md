# SystemUI and device integration contract

## Siri configuration and credential security

`Settings.Secure["ios27_siri_config"]` remains a JSON string containing non-secret Siri configuration only: `enabled`, `wake_word`, `side_button`, `provider`, `base_url`, `model`, capability booleans, `history`, and TTS settings (`tts_enabled`, `tts_engine`, `tts_language`, `tts_rate`, `tts_pitch`). It must never contain `api_key` or any credential. Siri API credentials are owned by the Siri app UID and stored in `ios27_siri_keystore` as Base64 strings `api_key_iv` and `api_key_ciphertext`; key material is an AndroidKeyStore AES-256 key alias `com.ios27.siri.api-key.aes-gcm.v1`. Encryption is `AES/GCM/NoPadding`, with a fresh random 96-bit IV per encryption and a 128-bit authentication tag. The alias and ciphertext are removed together by explicit clear/rotate.

Settings submits a secret only as transient data in a Binder `ContentResolver.call` to `content://com.ios27.siri.config`. The exported Siri provider enforces signature permission `com.ios27.siri.permission.CONTROL`, declared by Siri and requested by platform-signed Settings. Supported calls save, clear/rotate, has-key, and test backend; no method returns the secret. API-key edit text is never written to Settings preferences or Secure JSON. A legacy secret in Settings-owned `ios27_siri` preferences or `ios27_siri_config` is encrypted by Siri first; Settings removes legacy plaintext only after Siri confirms encrypted commit. Siri can migrate its own legacy preference itself. No Siri-UID operation attempts a privileged `Settings.Secure` write.

## Verified key inventory (source inspection)

| App | SharedPreferences file | Keys and value types | Settings.Secure key(s) |
|---|---|---|---|
| Clock | `clock_state` | `stopwatch_running` Boolean; `stopwatch_elapsed`, `stopwatch_started_at`, `timer_duration`, `timer_remaining`, `timer_deadline_elapsed` Long; `timer_boot_count`, `font_weight`, `accent_color`, `text_color` Int; `stopwatch_laps` JSON String; `zones` StringSet; `timer_running` Boolean; `font_style` String | `ios27_clock_style`: JSON String (clock appearance fields) |
| Settings home | `ios27_settings` | `dark_appearance`, `compact_rows` Boolean; `store_manifest_url`, `clock_style` String | `ios27_store_manifest_url`: URL String; `ios27_clock_style`: JSON String |
| Siri / Siri Settings | `ios27_siri` | configuration strings (`provider`, `base_url`, `model`, TTS language/rate/pitch) and booleans (enabled, triggers, capabilities, history, TTS); legacy `api_key` string is migration-only and removed; `conversation_history` legacy clear target | `ios27_siri_config`: non-secret JSON String only; legacy `api_key` field is removed by Settings migration |
| Siri credential store | `ios27_siri_keystore` | `api_key_iv`, `api_key_ciphertext`: Base64 String values only; encrypted with AndroidKeyStore | none |
| Launcher | `launcher_layout` | `widget_ids` StringSet; `app_order`, `folders` JSON/String String | none |
| AppStore | `store_state` | `generatedAt` String | reads `ios27_store_manifest_url` URL String |

Names and types above reflect the inspected Kotlin call sites; this is an inventory, not a claim that all runtime/platform permission behavior has been tested. Settings' `ios27_siri` SharedPreferences are Settings-UID-local and distinct from Siri's same-named preferences; migration handles both relevant legacy locations through their owning apps/provider.

## Device and platform integration

Target device is Redmi 10C (`fog`), Qualcomm bengal / Adreno 610, arm64, dynamic partitions. Keep SELinux enforcing, grant least privilege, and do not introduce broad domains or relax policy to make the UI work. App Store package verification and signed/fail-closed installation behavior are outside the Siri credential change and must remain intact.

SystemUI integration should call the Siri service only through explicit, permission-guarded interfaces. Validate overlay, microphone foreground service, permissions, wake-word behavior, and hardware-specific rendering on the target build/device. Do not infer successful integration from source inspection alone.
