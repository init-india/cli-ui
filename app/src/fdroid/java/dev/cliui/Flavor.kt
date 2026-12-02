package dev.cliui

/** F-Droid build: everything on. */
object Flavor {
    const val NAME = "fdroid"
    const val LINUX_DOWNLOADS = true      // apt from deb.debian.org; rootfs downloaded on first `linux-install`
    const val APK_INSTALLS = true         // pkg install from F-Droid repos via PackageInstaller
    const val PLAY_LINKS = true           // Play-only apps: open their Play page
}
