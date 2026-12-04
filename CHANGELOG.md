# Changelog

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
