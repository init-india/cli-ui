# Command list (v0.19)

Every command takes `--help` and has a man page (`man <cmd>`; inside Debian too). Tab completes sub-commands, flags, names, places and setting keys.

## Shell & jobs

| Command | What it does |
|---|---|
| `alias` | define or list aliases (add them to ~/.bashrc to keep them) |
| `at` | run a command later |
| `atq` | list pending at jobs |
| `atrm` | remove an at job |
| `bg` | leave the current job running and go back |
| `crontab` | repeat commands on a schedule |
| `echo` | print arguments |
| `env` | print the environment |
| `export` | set environment variables |
| `false` | do nothing, unsuccessfully |
| `fg` | bring a job to the front |
| `history` | previous commands (↑ ↓, !!, CTRL+R) |
| `jobs` | list jobs: open app windows, background commands, navigation |
| `kill` | end a job (%n, %b1) or stop an app |
| `sleep` | wait |
| `source` | run commands from a file in this shell |
| `true` | do nothing, successfully |
| `type` | how a name would run |
| `unalias` | remove aliases |

## Phone

| Command | What it does |
|---|---|
| `ans` | answer the ringing call (others go on hold) |
| `call` | phone calls: dial, call log, controls |
| `contacts` | address book: list, find, add, remove |
| `end` | hang up (end <name> · end all) |
| `hold` | hold / unhold the current call |
| `keypad` | send DTMF tones |
| `merge` | join calls into a conference |
| `mute` | mute / unmute the microphone |
| `rej` | reject the ringing call |
| `sms` | text messages: list, read, send, delete |
| `speaker` | speaker on / off |
| `swap` | switch between the active and the held call |

## Mail

| Command | What it does |
|---|---|
| `mail` | email (Gmail Primary): list, read, write, reply, delete |

## Alerts & notifications

| Command | What it does |
|---|---|
| `alerts` | phone alerts: missed calls, SMS, WhatsApp, Gmail |
| `dmesg` | system events from the feed |
| `log` | the home feed (like journalctl) |
| `n` | other apps' notifications |
| `nc` | dismiss notifications |
| `notify-send` | post a line to the home feed |
| `nr` | reply to a notification (apps that allow replies) |
| `wa` | WhatsApp: chats from its notifications, reply, answer calls |

## Settings & system

| Command | What it does |
|---|---|
| `adb` | the elevated helper: adb on | off | status (no root) |
| `am` | Android: am start -n pkg/act · am start -a VIEW -d <uri> · am force-stop <pkg> |
| `amixer` | volumes (ALSA syntax) |
| `bluetoothctl` | Bluetooth (its own [bluetooth]# prompt, or one-shot) |
| `brightnessctl` | screen brightness |
| `cmd` | Android: cmd <service> … (wifi, location, uimode, bluetooth_manager …) |
| `dumpsys` | Android: dumpsys battery|wifi|meminfo|cpuinfo|activity top |
| `get` | read a setting |
| `hostnamectl` | device name (also the hotspot / Bluetooth name) |
| `input` | Android: input keyevent POWER|HOME|BACK|RECENTS|VOLUME_UP|VOLUME_DOWN · input text |
| `localectl` | language |
| `lock` | lock the phone (double-tap the screen also locks) |
| `loginctl` | lock-session locks the phone |
| `nmcli` | network: Wi-Fi, mobile data, hotspot (NetworkManager syntax) |
| `pm` | Android: pm list packages [-3|-s] · pm path · pm uninstall · pm disable-user|enable |
| `reboot` | restart the phone (helper, or Android's power menu) |
| `rfkill` | block / unblock radios (all = airplane mode) |
| `screencap` | screenshot to a file (helper) |
| `set` | change a setting (honest tiers: ✓ ✓+ ⚡ ↗) |
| `settings` | Android settings: get/put/list, or open a section |
| `svc` | Android: svc wifi|data|bluetooth|nfc enable|disable · svc power reboot |
| `systemctl` | phone services as units |
| `timedatectl` | time and time zone |
| `upower` | battery details |
| `vol` | volume |

## Apps, files, sharing

| Command | What it does |
|---|---|
| `apps` | installed apps (see also pkg list, ls /apps) |
| `copy` | copy to the clipboard (text, loc, number name, otp, file, or a pipe) |
| `open` | open an app, file or link with the right app |
| `paste` | print the clipboard (CTRL+V while typing) |
| `ps` | running apps (usage access) — Debian processes: ps aux in linux |
| `share` | share text, a file, a contact or your location with any app |
| `top` | what uses the CPU and memory (helper gives per-app CPU) |
| `which` | where a command or app comes from |

## Packages

| Command | What it does |
|---|---|
| `pkg` | apps from Debian, F-Droid and Play — command-line versions first |

## Maps & navigation

| Command | What it does |
|---|---|
| `geocode` | find places and their coordinates |
| `nav` | turn-by-turn navigation, voice + text |
| `places` | saved places: places add home · places |
| `route` | compare routes without starting (from current location by default) |
| `whereami` | your position (GPS) |

## Linux layer

| Command | What it does |
|---|---|
| `apt` | packages (not in the Google Play build) |
| `cd` | change directory |
| `linux` | a Debian shell window (Linux commands also work from anywhere) |
| `linux-install` | install / repair the Linux layer |
| `pwd` | print the working directory |

## Screen & help

| Command | What it does |
|---|---|
| `apropos` | find commands and apps by word |
| `clear` | clear the window (and alerts / notifications / feed) |
| `cls` | clear only the screen |
| `exit` | close this window (home stays) |
| `help` | guides; every command also has --help and a man page |
| `home` | go to the home window |
| `less` | pager: Space next · b back · /word · n · g G · q quit |
| `look` | colours, font, size, wallpaper |
| `man` | manual page for any command |
| `nano` | text editor (CTRL+O save · CTRL+X exit · CTRL+W search) |
| `setup` | guided permissions: Home, Phone, SMS, notifications, helper |
| `vim` | modal editor: i a o insert · ESC normal · :w :q :wq :q! · dd yy p u · /search |
| `w` | list or switch windows (same as jobs / fg) |

## Other

| Command | What it does |
|---|---|

Quick switches generated from `set` (each also works as `set <key> <value>`): `wifi data airplane bt hotspot nfc loc bright timeout rotate fontscale torch dnd ringer dark nightlight saver privdns anim autotime usbdebug tz`.

Any installed app opens by typing its name; apps with a CLI mode (WhatsApp, Gmail, Messages, Contacts…) open in their terminal window instead. Anything else runs in Debian.
