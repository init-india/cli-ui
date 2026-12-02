# cli-ui

Your whole Android phone, run from one Linux-style terminal. Calls, SMS, mail, settings, apps and
maps work by typing — the same commands you would use on Debian. The GUI stays optional.

```
ravi@pixel:~$ sms ls -u
   57 021226 09:58 < HDFC-Bank        Rs 2450 debited … 
ravi@pixel:~$ grep -ri otp ~/sms | tail -1
ravi@pixel:~$ nmcli radio wifi off && rfkill list
ravi@pixel:~$ echo "on my way" | sms send amit
ravi@pixel:~$ nav office --avoid tolls &
[1] 4101
ravi@pixel:~$ pkg install music          # picks cmus (a command-line player) before any app
```

**Try it first:** `demo/index.html` is a tested, single-file simulation of the whole app — open it in any browser.

## What's in this repository

| Path | What |
|---|---|
| `core/` | Pure Kotlin, no Android: the shell (pipes, redirects, `&&` `||` `;` `&`, `$?`, variables, aliases), job control, cron/at, Tab completion, man pages, package preference rules. **Unit-tested** (`gradle :core:test`). |
| `app/` | The Android app: terminal UI, phone (InCallService, SMS provider), mail (IMAP), notifications, settings, Linux layer, packages, navigation. |
| `app/src/fdroid` · `app/src/play` | The two store builds (see below). |
| `app/src/main/assets/cliui-tools` | The Debian-side client: `sms`, `call`, `pkg`, `nmcli` … inside Debian talk to the launcher; bash completion; profile. |
| `scripts/build-native.sh` | Builds `proot`, its loader, and BusyBox with the Android NDK into `jniLibs`. |
| `metadata/` · `fastlane/` | F-Droid build recipe and store listing text. |
| `docs/` | Design, command list, store-policy notes. |
| `demo/` | The interactive browser demo. |

## Two builds: F-Droid and Google Play

| | F-Droid (`fdroid`) | Google Play (`play`) |
|---|---|---|
| Debian with `apt` | ✓ official Debian rootfs, SHA-256 checked, run with proot (no root) | ✗ — Play forbids downloading executable code; BusyBox tools packed in the APK only |
| `pkg install` | installs from F-Droid + IzzyOnDroid (signed index, pinned keys); later updates silent (Android 12+) | opens the F-Droid or Play page |
| Play-only apps | opens their Play page (one tap) | opens their Play page |
| Accessibility helper (lock, Back/Home/Recents) | optional | not included |
| Everything else | same | same |

```
gradle :app:assembleFdroidRelease      # or assemblePlayRelease / bundlePlayRelease
```

## Building

Requirements: JDK 17, Android SDK 35, Gradle 8.11+ (CI uses `gradle/actions/setup-gradle`). Create the wrapper once with `gradle wrapper`.

```
./scripts/build-native.sh               # optional: proot + busybox (needs ANDROID_NDK_HOME); without them there is no Linux layer
gradle :core:test                       # shell, cron, package-preference tests
gradle :app:assembleFdroidDebug :app:assemblePlayDebug
```

GitHub Actions (`.github/workflows/build.yml`) runs the tests and builds both APKs on every push.

## First run

1. Set it as your **Home** app.
2. Type `setup`. It asks for each permission once and opens the exact Android screen:
   - Phone and SMS default app
   - Notification access
   - Modify system settings
   - Do Not Disturb access
   - Usage access
   - Screen lock
3. F-Droid build: run `linux-install` to download Debian (about 30 MB).
4. Optional: run `adb on` for the helper (see below).

## Root? No.

Everything works without root. A few switches are reserved by Android for system apps:

| Tier | How | Examples |
|---|---|---|
| ✓ direct | normal permissions from `setup` | brightness, volume, DND, torch, timeout, ringtones |
| ✓+ one-time grant | `adb on` once grants `WRITE_SECURE_SETTINGS`; it keeps working after reboot | night light, private DNS, location, battery saver, animations |
| ⚡ helper | needs the helper running ([Shizuku](https://shizuku.rikka.app), started through Wireless debugging) | Wi-Fi/data/airplane/hotspot on-off, dark theme, `svc`, `pm disable`, `screencap` |
| ↗ Android page | no app may change these | SIM, screen-lock PIN, fingerprint, factory reset |

After a reboot, Android drops the Wireless-debugging session, so the helper must be started again (one tap in Shizuku). `set -l` shows the tier of every setting.

## Honest status

- **Tested:**
  - the `core` module, with 8 unit tests passing on Kotlin 2.0.21;
  - the Debian-side `cliui` client, against a test bridge;
  - the browser demo.
- **Written but not yet compiled:** the `app` module was written without an Android SDK available. Expect a round of compile fixes in Android Studio or CI before the first APK.
- **Full-screen terminal programs need more work.** These include `htop`, `mc`, `cmus`'s UI and `ncspot`. They need a VT100 terminal view; this terminal is line-based, so they don't work yet. Pipes and line-mode tools work. `nano`, `vim` and `less` are built in.
- **WhatsApp:** replies and call answers go only through WhatsApp's own notification. That is all WhatsApp permits; there is no automation.
- **Play policy items** to declare before publishing are listed in `docs/PLAY_POLICY.md`.

## License

GPL-3.0-or-later. proot and BusyBox are GPL-2.0; the Shizuku API is Apache-2.0; Jakarta Mail is EPL-2.0 or GPL-2.0 with the Classpath Exception; Apache Commons Compress is Apache-2.0; XZ for Java is public domain.
