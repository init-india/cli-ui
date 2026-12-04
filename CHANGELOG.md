# Changelog

## 0.22.3
- TAB on an empty line does nothing (it listed every command and app); with many matches it says how many instead of listing them all
- The top bar shows all its lines again (only the first two were visible) and is more compact: time, battery, network / RAM, storage / alerts

## 0.22.2
- Fixed: "cli-ui keeps stopping" — 0.22 looked for its settings file in the wrong folder and stopped when it could not create it. A broken or unreadable settings file can no longer stop the app; the default look is used instead
- If cli-ui ever stops unexpectedly, the next start says so in one line, and `dmesg` shows the details (also in `~/.local/state/cli-ui/crash.log`)

## 0.22.1
- Phone storage as Linux folders (F-Droid build): `~/storage/dcim`, `downloads`, `pictures`, `music`, `movies`, `documents`, `shared` — `ls`, `cp`, `mv`, `rm`, `wget -P` work on them, in cli-ui and in Debian. Setup asks for "All files access"; `storage` repairs the folders
- Theme names: `default` (black, a colour per kind of information) and `green` (the earlier look); older settings move to the new default once

## 0.22.0
- Themes and full customisation, the Linux way: everything about the look lives in one plain file, `~/.config/cli-ui/look.conf`, changed with `look …` or any editor (`look edit`) and applied within seconds
- New default look: black background, one colour per kind of information (time blue, RAM red, battery green, storage purple, network yellow, alerts orange), larger text, `$ ` prompt and flat coloured keys. Other themes: `green` (the earlier look), `amber`, `matrix`, `paper`
- Top bar fields, order and colours are yours: `look bar "time / batt ram rom / net alerts"`, `look bar.ram red`; new fields: time, date, unlocks today, todo count
- Prompt uses bash PS1 escapes (`look prompt '\w \$ '` or `export PS1='$ '`)
- Extra keys: `look keys flat|buttons|off`

## 0.21.3
- `apps` lists the apps you installed; `apps -a` adds the phone's own (Camera, Clock, Chrome…), `apps -s` shows only those, `-l` adds package names
- `killall` (or `kill all`) closes every window except home and stops the apps in them; `killall <app>` stops one app
- `mail` signs you in the first time instead of showing an error: asks your Gmail address, opens Google's App passwords page, checks the sign-in before saving; `mail logout`

## 0.21.2
- Questions such as `[y/N]` stay on the screen above the cursor, and what you type is visible while you type it (before, a long question pushed the typing area off the line)
- TAB completes installed app names (`nif` → `niftysignals`) and, once Debian is installed, its programs (`wg` → `wget`)
- `sudo <command>` runs the command (cli-ui's Linux already runs as root)

## 0.21.1
- Typing works with keyboards such as Brahmi: the command line is no longer marked as a password field (that made them show *****); `look keyboard strict` brings the old behaviour back for keyboards that keep suggesting words
- Setup opens permission dialogs from the main screen and reports ✓ / ✗ after each step, instead of waiting forever when Android does not open a screen
- Phones on Android 13+ with cli-ui installed from a downloaded file: setup first walks through ⋮ › Allow restricted settings, which Android requires before SMS, calls, notification access and device admin can be allowed

## 0.21.0
- First open runs `setup` by itself and asks for every permission in one pass (Android gives none at install time); if Android stops asking, cli-ui opens its permission page
- `help` is the manual: how cli-ui works, the command for each everyday job, and what still needs an app's own screen; `help all` lists every command by group
- New everyday commands: `alarm`, `timer`, `remind`, `cal`, `todo`, `calc`, `weather`, `playerctl`
- `calls` / `missed`: who called and when, grouped by day
- `update` and `upgrade` keep phone apps and Linux tools apart; `upgrade` asks which
- `install` / `uninstall` short forms; no "what to type next" lines and no suggestion chips (opt in: `look chips on`)
- `linux-install` works with Debian's new download layout and shows progress
- Release builds signed with one key, so new versions install as updates

## 0.19.0
- Full shell: exit codes for every command (`&&`/`||` work with phone commands), `&` background jobs, `at`, `crontab`, `~/.bashrc`, `$?`
- Tab completion for sub-commands, flags, names, places, units and setting keys; a man page for every command (also inside Debian)
- Maps as tools: `whereami`, `geocode`, `route --via --avoid tolls`, `nav … &`
- Real Linux and Android commands for settings: nmcli, bluetoothctl, rfkill, brightnessctl, amixer, timedatectl, localectl, systemctl, upower, loginctl, settings, svc, am, pm, cmd, dumpsys, input, screencap
- Windows are jobs: CTRL+Z, jobs, fg, bg, kill %n, tmux keys
- `pkg` over Debian, F-Droid (signed index, pinned keys) and Play, command-line versions first; silent F-Droid updates
- Two store builds: `fdroid` and `play`
