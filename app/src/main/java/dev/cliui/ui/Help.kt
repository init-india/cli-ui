package dev.cliui.ui

/** `help` topics. Short; `man <cmd>` and `<cmd> --help` carry the detail. */
object Help {
    val TOPICS = listOf(
        "The Linux way (start here)" to "Every phone task uses the Linux tool for that job. <cmd> --help · man <cmd> · apropos <word>. Your data are files: ls ~/sms · tail -5 ~/sms/amit · grep -ri otp ~/sms · cat ~/calls | grep missed · cat ~/mail/inbox · cat ~/contacts. Writing (sms, mail, WhatsApp): type lines, end with . or CTRL+D, then Send? [Y/n/d]. Pipes: echo \"on my way\" | sms send amit.",
        "Windows are jobs" to "One window per app. CTRL+Z pauses the app you are in · jobs lists them · fg %3 or fg mail brings one back · bg · kill %3 · exit closes · ALT+1…9 · CTRL+B then n/p/w/l/c/x (tmux). Inside an app its own commands need no prefix: [sms]> ls -u · rm 5 · send mom · help · quit.",
        "Calls" to "call <name|number> · ans · rej · end · hold · merge · swap · mute · speaker · keypad. A ringing call takes the call window; what you were typing waits and comes back. calls shows who called and when, by day (calls -m or missed for missed ones, calls amit, calls today). Missed calls wait on home and on the lock screen.",
        "SMS" to "sms · sms <name> · sms ls -u · sms send <name> [text] · echo text | sms send mom · sms rm <id> (y/N + fingerprint) · sms drafts.",
        "Mail" to "mail · mail ls -u · mail <n> · mail send <to> [-s subject] · reply · forward · mail search <words> · mail drafts. Gmail over IMAP: mail login (Google app password).",
        "WhatsApp" to "wa · wa <name> · r to reply through WhatsApp's own notification. Calls: ans / rej on the ringing notification. WhatsApp does not allow other apps to send by themselves.",
        "Settings" to "nmcli radio wifi off · nmcli dev wifi list · nmcli dev wifi connect SSID password PW · bluetoothctl · rfkill block all · brightnessctl set 40% · amixer set Master 30% · timedatectl set-timezone Asia/Kolkata · localectl set-locale hi_IN.UTF-8 · systemctl status location · set -l · get <key> · settings get|put system|secure|global <key> · echo 40 > /sys/phone/brightness. What needs adb on is marked ⚡ in set -l.",
        "Apps" to "Type an app's name to open it (CLI mode when it has one). pkg search <words> · pkg install <name> (command-line tools first) · pkg remove · pkg update · pkg list --upgradable · pkg upgrade · ps · kill <app> · which · ls /apps · xdg-open <file|url>.",
        "Maps & navigation" to "whereami · geocode \"mg road\" · route office --via petrol --avoid tolls --shortest · nav office & (voice + text, keeps running) · fg nav · kill %nav.",
        "Shell" to "&& || ; & pipes and > >> < redirects · $? exit codes · ~/.bashrc · alias · export · history · !! · CTRL+R · at 07:30 <cmd> · crontab -e · sleep 5m && notify-send tea &.",
        "Alerts & security" to "Top bar: ☎ missed calls ✉ SMS wa WhatsApp @ mail 🔔 other apps. alerts · n · log · log -p sec · clear alerts. sec shows who used the mic, camera, location or screen. Nothing pops over your work except system and security events.",
        "Copy, select & share" to "copy <text|loc|number name|otp|file|n> · cmd | copy · paste · clip · sel 1,3 · share <thing> to <name|sms|wa|mail|bt|nearby|qr>.",
        "Linux layer" to "Debian 13 runs inside the app (proot, no root). apt update · apt install <pkg> · a missing command offers to install it. F-Droid build: full Debian from deb.debian.org. Play build: the tools packed in the app (Google Play does not allow downloading programs).",
        "Root?" to "No root needed. Most things work with normal permissions (setup). Some switches Android reserves for the system: adb on once (Wireless debugging pairing) unlocks them; the helper has to be restarted after a reboot.",
    )
}
