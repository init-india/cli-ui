# Google Play: what the `play` build declares and avoids

| Area | Play rule | What we do |
|---|---|---|
| SMS & Call Log permissions | Only for the default SMS / Phone / Assistant handler | The app *is* a default SMS and Phone handler (RoleManager in `setup`). Fill the **Permissions declaration form**: core use "Default SMS handler" and "Default Phone handler". |
| `QUERY_ALL_PACKAGES` | Allowed for device launchers | Declare: "Device launcher". |
| Executable code | Apps may not download dex/so/executables outside Play | `play` flavour: `LINUX_DOWNLOADS=false` — no Debian rootfs download, no `apt`; only BusyBox packed in the APK. |
| `REQUEST_INSTALL_PACKAGES` | Only for app-store-like core use | Not in the `play` manifest; `pkg install` opens store pages. |
| Accessibility API | Must be the core purpose or declared | Not in the `play` build. Locking uses Device Admin `force-lock` only. |
| Foreground service (location) | Declare the use | Navigation (`nav`): turn-by-turn while the screen is off. Fill the FGS declaration with a short video. |
| `WRITE_SECURE_SETTINGS` | Not grantable from Play; harmless to declare | Granted only by the user through `adb on`. |
| Device admin | Allowed with clear disclosure | `force-lock` policy only; explained in the activation screen. |
| Data safety | Required | No data leaves the device except the user's own mail (IMAP/SMTP), map/route lookups (Photon/Valhalla, configurable), and F-Droid index downloads. No analytics, no ads. |
