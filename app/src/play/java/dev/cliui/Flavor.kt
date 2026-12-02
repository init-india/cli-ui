package dev.cliui

/**
 * Google Play build. Play policy (Device and Network Abuse) forbids downloading executable code outside Play,
 * and REQUEST_INSTALL_PACKAGES is reserved for app-store-like core use. So:
 *   - the Linux layer uses only the tools packed inside the APK (BusyBox + bundled binaries); `apt` explains this
 *   - pkg install opens the F-Droid client or the Play page instead of installing itself
 */
object Flavor {
    const val NAME = "play"
    const val LINUX_DOWNLOADS = false
    const val APK_INSTALLS = false
    const val PLAY_LINKS = true
}
