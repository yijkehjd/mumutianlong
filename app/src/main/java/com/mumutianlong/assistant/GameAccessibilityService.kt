package com.mumutianlong.assistant

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast

/**
 * Safe foundation only. No game-specific selectors or coordinates are shipped yet.
 * The service deliberately performs no taps until screenshot-derived rules are reviewed.
 */
class GameAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
    }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Game-specific screen recognition will be added after real screenshots are supplied.
        // Never infer task completion from a generic window-content event.
    }
    override fun onInterrupt() {}
}
