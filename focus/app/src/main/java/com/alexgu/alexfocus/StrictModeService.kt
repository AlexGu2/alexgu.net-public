package com.alexgu.alexfocus

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.os.Build
import android.view.accessibility.AccessibilityEvent

/**
 * The part of strict mode that needs Android's accessibility permission: during a strict Focus session it closes the
 * notification shade and leaves Settings and uninstall screens. It does nothing at any other time, and it only looks
 * at which app a window belongs to, never at what is on the screen.
 */
class StrictModeService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        // A Pomodoro break leaves the phone open, notification shade and Settings included.
        val active = focusApp.active.get()
        if (active == null || active.onBreak || !focusApp.rules.strict) return
        val packageName = event.packageName?.toString() ?: return
        val locked = getSystemService(KeyguardManager::class.java).isKeyguardLocked
        when (StrictMode.reactionTo(packageName, locked)) {
            StrictMode.Reaction.CLOSE_SHADE -> closeShade()
            StrictMode.Reaction.GO_HOME -> performGlobalAction(GLOBAL_ACTION_HOME)
            StrictMode.Reaction.NOTHING -> Unit
        }
    }

    private fun closeShade() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
        }
    }

    override fun onInterrupt() = Unit
}
