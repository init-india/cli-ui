package dev.cliui

import android.app.Application
import dev.cliui.apps.AppCommands
import dev.cliui.core.Builtins
import dev.cliui.core.Registry
import dev.cliui.core.Shell
import dev.cliui.data.Store
import dev.cliui.data.Vault
import dev.cliui.linux.Bridge
import dev.cliui.linux.LinuxLayer
import dev.cliui.linux.PhoneFs
import dev.cliui.mail.MailCommands
import dev.cliui.nav.NavCommands
import dev.cliui.notify.AlertCommands
import dev.cliui.phone.PhoneCommands
import dev.cliui.pkg.PkgCommand
import dev.cliui.sys.AndroidShellCommands
import dev.cliui.sys.LinuxSysCommands
import dev.cliui.sys.SettingsCommands
import dev.cliui.term.AppFs
import dev.cliui.term.Hub
import dev.cliui.ui.UiCommands
import kotlinx.coroutines.launch

class App : Application() {
    lateinit var store: Store; private set
    lateinit var vault: Vault; private set
    lateinit var fs: AppFs; private set
    lateinit var registry: Registry; private set
    lateinit var shell: Shell; private set
    lateinit var linux: LinuxLayer; private set

    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { crashLog().apply { parentFile?.mkdirs() }.appendText("--- ${java.time.LocalDateTime.now().withNano(0)}  cli-ui ${BuildConfig.VERSION_NAME}  Android ${android.os.Build.VERSION.RELEASE}  ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}  thread ${t.name}\n${e.stackTraceToString().lines().take(40).joinToString("\n")}\n") }
            previous?.uncaughtException(t, e)
        }
        instance = this
        store = Store(this)
        vault = Vault(store)
        fs = AppFs(filesDir)
        registry = Registry()
        shell = Shell(registry, Hub, fs)
        shell.env["USER"] = store.cfg("user"); shell.env["HOSTNAME"] = store.cfg("host")
        linux = LinuxLayer(this, fs)

        val crontab = "/var/spool/cron/crontabs/${store.cfg("user")}"
        Builtins.register(registry, shell, Hub, { store.history() }, crontab)
        UiCommands.register(registry, this)
        PhoneCommands.register(registry, this)
        MailCommands.register(registry, this)
        AlertCommands.register(registry, this)
        SettingsCommands.register(registry, this)
        LinuxSysCommands.register(registry, this)
        AndroidShellCommands.register(registry, this)
        AppCommands.register(registry, this)
        PkgCommand.register(registry, this)
        NavCommands.register(registry, this)
        dev.cliui.daily.Daily.register(registry, this)
        dev.cliui.linux.Storage.register(registry, this)
        runCatching { dev.cliui.linux.Storage.link(this) }
        linux.register(registry)
        // used by bash completion inside Debian: cliui __complete "<line>"
        registry.add(dev.cliui.core.Simple("sudo", "run a command (cli-ui's Linux already runs as root — sudo just runs it)", "sudo <command…>") { a, c ->
            if (a.isEmpty()) 1.also { c.err("usage: sudo <command>") } else c.exec(a.joinToString(" ") { dev.cliui.core.Lexer.quote(it) }) })
        registry.add(dev.cliui.core.Simple("__complete", "completion helper for the Debian side") { a, c -> dev.cliui.core.Completion(registry, shell, { firstWords() }).complete(a.joinToString(" ")).forEach { c.out(it) }; 0 })

        // Anything not built in: an app name, a Debian command (runs in the Linux layer), or command-not-found.
        androidx.core.content.ContextCompat.registerReceiver(this, object : android.content.BroadcastReceiver() {
            override fun onReceive(c: android.content.Context, i: android.content.Intent) { dev.cliui.ui.Unlocks.record() }
        }, android.content.IntentFilter(android.content.Intent.ACTION_USER_PRESENT), androidx.core.content.ContextCompat.RECEIVER_EXPORTED)
        shell.notFound = { argv, ctx -> AppCommands.launchByName(this, argv, ctx) ?: linux.exec(argv, ctx) }
        SettingsCommands.mountSys(fs, this)

        PhoneFs.start(this)
        Bridge.start(this)
        shell.scope.launch {
            if (fs.read("~/.bashrc") == null) fs.write("~/.bashrc", DEFAULT_BASHRC, false)
            shell.source("${fs.home}/.bashrc")
            Builtins.startCron(shell, crontab)
        }
    }

    companion object {
        lateinit var instance: App; private set
        const val DEFAULT_BASHRC = """# ~/.bashrc — read every time the launcher starts, like any Linux shell.
# Add your own aliases and settings here, then: source ~/.bashrc

export EDITOR=nano
export PAGER=less
export BROWSER=w3m

alias ll='ls -l'
alias la='ls -la'
alias airplane='rfkill block all'
alias lock='loginctl lock-session'
alias inbox='mail ls -u'

# your own, for example:
# alias m='sms send mom'
# alias office='nav office &'
"""
    }

    // ---------- TAB: installed apps and Debian programs ----------
    @Volatile private var words: Pair<Long, List<String>> = 0L to emptyList()
    /** App names as you type them (lowercase, no spaces: googlepay, niftysignals) and programs in Debian's bin folders; cached 30 s. */
    fun firstWords(): List<String> {
        words.takeIf { System.currentTimeMillis() - it.first < 30_000 }?.let { return it.second }
        val apps = runCatching { dev.cliui.apps.AppsRepo.all(this).map { it.id }.filter { it.isNotEmpty() } }.getOrDefault(emptyList())
        val bins = if (linux.installed()) listOf("usr/bin", "bin", "usr/sbin", "usr/local/bin").flatMap { java.io.File(fs.rootfs, it).list()?.toList().orEmpty() } else emptyList()
        return (apps + bins).distinct().also { words = System.currentTimeMillis() to it }
    }


    /** Where crashes are written: ~/.local/state/cli-ui/crash.log (cat it, or dmesg). */
    fun crashLog() = java.io.File(filesDir, "linux/home/.local/state/cli-ui/crash.log")

}
