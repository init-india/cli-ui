package dev.cliui.ui

/** `help` topics. Short; `man <cmd>` and `<cmd> --help` carry the detail. */
object Help {
    /** `help` with no arguments: how cli-ui works, and the command for each everyday job. */
    val GUIDE = """
cli-ui — your phone, run from a Linux command line

HOW IT WORKS
  Type a command, press ⏎. Commands work like Linux: name, options, arguments.
  ↑ ↓      earlier commands         TAB   complete a name
  ESC      cancel / clear the line  CTRL+C stop   CTRL+Z pause
  Writing a message: Enter starts a new line. A line with only . (or CTRL+D)
  finishes it, then Send? [Y/n/d] — y sends, n cancels, d keeps a draft.
  Each app is a window: jobs lists them · fg <n|name> · exit closes · home
  Top bar: battery net RAM storage · sensors in use · ☎ missed ✉ SMS
  wa WhatsApp @ mail 🔔 others. Only system and security events pop up.
  Your data are files: ~/sms ~/calls ~/mail ~/contacts ~/todo.txt

EVERYDAY JOBS
  call someone          call amit · call 98765 43210
  answer / reject / end ans · rej · end   (hold mute speaker merge)
  who called            calls · missed · calls amit · calls today
  read SMS              sms · sms amit · sms ls -u (unread)
  send SMS              sms send amit   (or: echo "late" | sms send amit)
  OTP                   copy otp · grep -i otp ~/sms
  mail                  mail (signs in the first time) · mail 3 · mail send a@b.com -s "Hi"
  WhatsApp              wa · wa 2 · r 2 on my way
  contacts              contacts · contacts amit · contacts add
  alarm / timer         alarm 6:30 · alarm next · timer 10m
  reminder              remind 18:00 call bank · remind in 20m tea
  calendar              cal · cal ls · cal add dentist tue 10:30
  to-do                 todo · todo add milk · todo done 1
  notes                 nano ~/notes.txt · cat ~/notes.txt
  calculator            calc 2500 * 18% · calc (12+7)*3
  weather               weather · weather pune
  where am I / go       whereami · route office · nav office &
  music                 playerctl play|pause|next · playerctl metadata
  torch                 torch on · torch off
  Wi-Fi / data / BT     wifi off · data on · nmcli dev wifi list
                        bluetoothctl · airplane
  volume / brightness   vol 40 · vol ring 80 · bright 40
  silent / DND          ringer vibrate · dnd on
  battery / storage     upower · df -h · free -h
  open an app           type its name: maps · open "google pay" · apps lists yours
  close apps            exit (this window) · killall (all windows) · kill whatsapp
  install / remove      install vlc · uninstall vlc
  updates               update · upgrade apps · upgrade linux
  copy / paste / share  copy loc · paste · share loc to amit
  files / photos        ls ~/storage/dcim/Camera · cp · mv · xdg-open photo.jpg
  web page              xdg-open https://… · w3m <url> (Linux tools)
  lock                  lock (or double-tap the screen)
  all settings          set -l · set <name> <value>
  how cli-ui looks      look · look theme green · look bar … · look edit

STILL NEED THE APP'S OWN SCREEN
  camera, UPI payment, cab or food ordering, video calls, videos, games:
  type the app's name to open it; exit or Home brings you back.

MORE
  help <word>   e.g. help sms · help settings · help shell
  help all      every command with one line about it
  <cmd> --help  usage of one command · man <cmd> full manual
""".trimIndent()

    /** `help all`: every command, grouped. */
    val GROUPS = listOf(
        "Calls & contacts" to listOf("call", "calls", "missed", "ans", "rej", "end", "hold", "swap", "merge", "mute", "speaker", "keypad", "contacts"),
        "Messages" to listOf("sms", "mail", "wa", "alerts", "n", "nr", "nc", "notify-send"),
        "Everyday" to listOf("alarm", "timer", "remind", "cal", "todo", "calc", "weather", "playerctl", "torch"),
        "Maps" to listOf("whereami", "geocode", "route", "nav", "places"),
        "Apps & packages" to listOf("open", "xdg-open", "apps", "which", "ps", "top", "install", "uninstall", "update", "upgrade", "pkg", "apt"),
        "Copy & share" to listOf("copy", "paste", "share"),
        "Settings & system" to listOf("set", "get", "settings", "vol", "nmcli", "bluetoothctl", "rfkill", "brightnessctl", "amixer", "timedatectl", "localectl", "hostnamectl", "systemctl", "upower", "acpi", "loginctl", "lock", "reboot", "setup", "look"),
        "Windows & shell" to listOf("jobs", "fg", "bg", "kill", "w", "home", "exit", "clear", "cls", "history", "alias", "export", "source", "type", "echo", "sleep", "at", "atq", "atrm", "crontab", "cd", "pwd", "less", "nano", "vim"),
        "Help" to listOf("help", "man", "apropos"),
        "Linux layer & Android tools" to listOf("linux", "linux-install", "adb", "svc", "cmd", "dumpsys", "am", "pm", "input", "screencap", "log", "dmesg"),
    )

    val TOPICS = listOf(
        "The Linux way (start here)" to "Every phone task uses the Linux tool for that job. <cmd> --help · man <cmd> · apropos <word>. Your data are files: ls ~/sms · tail -5 ~/sms/amit · grep -ri otp ~/sms · cat ~/calls | grep missed · cat ~/mail/inbox · cat ~/contacts. Writing (sms, mail, WhatsApp): type lines, end with . or CTRL+D, then Send? [Y/n/d]. Pipes: echo \"on my way\" | sms send amit.",
        "Windows are jobs" to "One window per app. CTRL+Z pauses the app you are in · jobs lists them · fg %3 or fg mail brings one back · bg · kill %3 · exit closes · ALT+1…9 · CTRL+B then n/p/w/l/c/x (tmux). Inside an app its own commands need no prefix: [sms]> ls -u · rm 5 · send mom · help · quit.",
        "Calls" to "call <name|number> · ans · rej · end · hold · merge · swap · mute · speaker · keypad. A ringing call takes the call window; what you were typing waits and comes back. calls shows who called and when, by day (calls -m or missed for missed ones, calls amit, calls today). Missed calls wait on home and on the lock screen.",
        "SMS" to "sms · sms <name> · sms ls -u · sms send <name> [text] · echo text | sms send mom · sms rm <id> (y/N + fingerprint) · sms drafts.",
        "Mail" to "mail · mail ls -u · mail <n> · mail send <to> [-s subject] · reply · forward · mail search <words> · mail drafts. Gmail over IMAP: mail login (Google app password).",
        "WhatsApp" to "wa · wa <name> · r to reply through WhatsApp's own notification. Calls: ans / rej on the ringing notification. WhatsApp does not allow other apps to send by themselves.",
        "Settings" to "nmcli radio wifi off · nmcli dev wifi list · nmcli dev wifi connect SSID password PW · bluetoothctl · rfkill block all · brightnessctl set 40% · amixer set Master 30% · timedatectl set-timezone Asia/Kolkata · localectl set-locale hi_IN.UTF-8 · systemctl status location · set -l · get <key> · settings get|put system|secure|global <key> · echo 40 > /sys/phone/brightness. What needs adb on is marked ⚡ in set -l.",
        "Apps" to "Type an app's name to open it (CLI mode when it has one). install <name> (command-line tools first) · uninstall <app> · pkg search <words> · update checks phone apps and Linux tools separately · upgrade asks which: apps, linux or both · upgrade apps · upgrade linux · ps · kill <app> · which · xdg-open <file|url>.",
        "Everyday" to "alarm 6:30 [label] [--days mon,tue] · alarm next · alarm rm 6:30 · timer 10m · remind 18:00 <text> · remind in 20m <text> · cal · cal ls · cal add <title> <day> [time] · cal rm <#id> · todo · todo add <text> · todo done <n> · calc <sum> · weather [city] · playerctl play|pause|next|previous|status|metadata · torch on|off.",
        "Maps & navigation" to "whereami · geocode \"mg road\" · route office --via petrol --avoid tolls --shortest · nav office & (voice + text, keeps running) · fg nav · kill %nav.",
        "Shell" to "&& || ; & pipes and > >> < redirects · $? exit codes · ~/.bashrc · alias · export · history · !! · CTRL+R · at 07:30 <cmd> · crontab -e · sleep 5m && notify-send tea &.",
        "Alerts & security" to "Top bar: ☎ missed calls ✉ SMS wa WhatsApp @ mail 🔔 other apps. alerts · n · log · log -p sec · clear alerts. sec shows who used the mic, camera, location or screen. Nothing pops over your work except system and security events.",
        "Copy, select & share" to "copy <text|loc|number name|otp|file|n> · cmd | copy · paste · clip · sel 1,3 · share <thing> to <name|sms|wa|mail|bt|nearby|qr>.",
        "Linux layer" to "Debian 13 runs inside the app (proot, no root). apt update · apt install <pkg> · a missing command offers to install it. F-Droid build: full Debian from deb.debian.org. Play build: the tools packed in the app (Google Play does not allow downloading programs).",
        "Root?" to "No root needed. Most things work with normal permissions (setup). Some switches Android reserves for the system: adb on once (Wireless debugging pairing) unlocks them; the helper has to be restarted after a reboot.",
    )
}
