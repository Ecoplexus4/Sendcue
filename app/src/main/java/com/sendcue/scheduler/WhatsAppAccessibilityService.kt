package com.sendcue.scheduler

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

object DispatchQueueState {
    private val pendingGroups = ArrayDeque<String>()
    var activeMessage: String = ""
    var autoSend: Boolean = true
    var delayMs: Long = 4000L
    var isRunning: Boolean = false

    fun enqueue(groupNames: List<String>, message: String, autoSend: Boolean, delayMs: Long) {
        pendingGroups.clear()
        pendingGroups.addAll(groupNames)
        activeMessage = message
        this.autoSend = autoSend
        this.delayMs = delayMs
        isRunning = pendingGroups.isNotEmpty()
    }

    fun currentGroup(): String? = pendingGroups.firstOrNull()

    fun completeCurrent() {
        pendingGroups.removeFirstOrNull()
        if (pendingGroups.isEmpty()) isRunning = false
    }
}

class WhatsAppAccessibilityService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var busy = false

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!DispatchQueueState.isRunning || busy) return
        val root = rootInActiveWindow ?: return
        val targetGroup = DispatchQueueState.currentGroup() ?: return

        val matches = root.findAccessibilityNodeInfosByText(targetGroup)
        val groupRow = matches.firstOrNull { node ->
            node.text?.toString()?.equals(targetGroup, ignoreCase = true) == true
        }

        if (groupRow != null) {
            busy = true
            clickNearestClickable(groupRow)

            handler.postDelayed({
                if (DispatchQueueState.autoSend) {
                    tapSendButton()
                }
                DispatchQueueState.completeCurrent()
                busy = false
            }, DispatchQueueState.delayMs.coerceAtLeast(1500L))
        }
    }

    private fun tapSendButton() {
        val root = rootInActiveWindow ?: return
        val sendIds = listOf(
            "com.whatsapp:id/send",
            "com.whatsapp.w4b:id/send"
        )
        for (viewId in sendIds) {
            val nodes = root.findAccessibilityNodeInfosByViewId(viewId)
            val sendBtn = nodes.firstOrNull { it.isClickable && it.isEnabled }
            if (sendBtn != null) {
                sendBtn.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                return
            }
        }
    }

    private fun clickNearestClickable(node: AccessibilityNodeInfo?) {
        var current = node
        while (current != null && !current.isClickable) {
            current = current.parent
        }
        current?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    override fun onInterrupt() {
        busy = false
    }
}
