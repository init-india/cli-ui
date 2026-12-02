# Design in one page

- **One rule:** if Linux (or Android's shell) already has a command for the job, that exact command is the interface (`nmcli`, `bluetoothctl`, `rfkill`, `brightnessctl`, `amixer`, `timedatectl`, `systemctl`, `settings`, `svc`, `am`, `pm`, `dumpsys`, `input`). New commands exist only where nothing does: `sms`, `call`, `wa`, built in the style of `mail(1)`.
- **The screen is yours:** a fixed system bar on top, the current window, and two rows of keys below (`ESC / - _ ↑ ~ ⏎` · `TAB CTRL ALT ← ↓ → |`). Nothing pops over your work except system and security events. Alerts are counted in the top bar (☎ ✉ wa @ 🔔); `alerts` and `n` list them. bash's "You have mail" line appears before the prompt.
- **Windows are jobs:** one window per app; CTRL+Z, `jobs`, `fg`, `bg`, `kill %n`, ALT+1…9 and tmux keys. A ringing call takes the call window (priority call > WhatsApp call > SMS > mail); what you were typing waits in its own window.
- **Writing** works like `mail(1)`: type lines, end with `.` or CTRL+D, then `Send? [Y/n/d]`.
- **Data as files:** `~/sms`, `~/calls`, `~/mail`, `~/contacts`, written only after the same fingerprint that opens the app and wiped when the phone locks; `/sys/phone/*` reads and writes settings.
- **Shell:** pipes, redirects, `&&` `||` `;` `&`, `$?`, aliases, `~/.bashrc`, `at`, `crontab`, history, Tab completion, a man page for every command.
- **Linux layer:** Debian 13 under proot (F-Droid build) or BusyBox (Play build). Linux commands and phone commands mix in one pipeline; inside Debian, `cliui-tools` exposes the phone commands so scripts and cron can use them.
- **Packages:** `pkg` searches Debian, F-Droid and Play together and prefers command-line tools, then apps with a CLI mode, then F-Droid, then Play.
- **Security:** fingerprint once per session for SMS/mail/contacts/calls; deletions ask `[y/N]` and fingerprint; secrets are kept in the Android Keystore; F-Droid indexes are signature-checked against pinned keys; APKs and the rootfs are SHA-256 checked.

The project's detailed specs (v0.3 → v0.19) live in the Claude project; `demo/index.html` shows all of it working.
