package dev.cliui.sys

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/** F-Droid build only, opt-in: lock screen, Back / Home / Recents. canRetrieveWindowContent=false — it reads nothing. */
class CliuiAccessibility : AccessibilityService(), AccessibilityBridge {
    override fun onServiceConnected() { Accessibility.impl = this }
    override fun onUnbind(intent: android.content.Intent?): Boolean { Accessibility.impl = null; return super.onUnbind(intent) }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun connected() = true
    override fun lock() = performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
    override fun global(action: Int) = performGlobalAction(action)
}
