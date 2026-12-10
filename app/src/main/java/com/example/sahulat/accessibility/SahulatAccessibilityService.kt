package com.example.sahulat.accessibility

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.core.content.ContextCompat
import com.example.sahulat.overlay.AssistantOverlayController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class InDriveDetection {
    WAITING, ACTIVE, CONTENT_UNAVAILABLE, INACTIVE,
}

internal data class LiveAccessibilityStatus(
    val isConnected: Boolean = false,
    val detection: InDriveDetection = InDriveDetection.WAITING,
)

class SahulatAccessibilityService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private val powerManager by lazy { getSystemService(PowerManager::class.java) }
    private val keyguardManager by lazy { getSystemService(KeyguardManager::class.java) }
    private val isDebuggable by lazy {
        (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    }
    private var isConnected = false
    private var latestSnapshot: ScreenSnapshot? = null
    private var assistant: AssistantOverlayController? = null

    private val captureScreen = Runnable {
        if (!readActiveScreen(captureNodes = true)) {
            handler.postDelayed(retryCapture, CAPTURE_DELAY_MS)
        }
    }
    private val retryCapture = Runnable { readActiveScreen(captureNodes = true) }
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> pauseCapture()
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> scheduleCapture()
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (isConnected) return

        isConnected = true
        assistant = AssistantOverlayController(
            service = this,
            refreshScreen = ::refreshScreen,
            requestCapture = ::scheduleCapture,
            debugLog = ::debugLog,
        )
        val screenEvents = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(this, screenReceiver, screenEvents, ContextCompat.RECEIVER_NOT_EXPORTED)
        mutableStatus.value = LiveAccessibilityStatus(isConnected = true)
        debugLog("Accessibility service connected")
        scheduleCapture()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (!isConnected) return

        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                if (latestSnapshot != null) readActiveScreen(captureNodes = false)
                scheduleCapture()
            }
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> {
                val foregroundChanged = event.windowChanges and FOREGROUND_WINDOW_CHANGES != 0
                if (foregroundChanged && latestSnapshot != null) readActiveScreen(captureNodes = false)
                scheduleCapture()
            }
            else -> {
                if (event.packageName?.toString() == INDRIVE_PACKAGE) scheduleCapture()
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!isConnected) return

        assistant?.hide()
        latestSnapshot = null
        scheduleCapture()
    }

    override fun onInterrupt() {
        pauseCapture()
        debugLog("Accessibility service interrupted")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    private fun scheduleCapture() {
        if (!handler.hasCallbacks(captureScreen) && !handler.hasCallbacks(retryCapture)) {
            handler.postDelayed(captureScreen, CAPTURE_DELAY_MS)
        }
    }

    private fun refreshScreen() {
        if (isConnected && !readActiveScreen(captureNodes = true)) scheduleCapture()
    }

    @Suppress("DEPRECATION")
    private fun readActiveScreen(captureNodes: Boolean): Boolean {
        if (!powerManager.isInteractive || keyguardManager.isKeyguardLocked) {
            markTargetInactive()
            return true
        }

        val root = rootInActiveWindow
        if (root == null) {
            clearUnavailableScreen()
            return false
        }

        try {
            val window = root.window
            if (window == null) {
                clearUnavailableScreen()
                return false
            }
            return try {
                when {
                    window.displayId != Display.DEFAULT_DISPLAY || window.isInPictureInPictureMode -> {
                        markTargetInactive()
                        true
                    }
                    window.type == AccessibilityWindowInfo.TYPE_APPLICATION && window.isActive ->
                        readApplicationWindow(root, window, captureNodes)
                    window.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD ||
                        (window.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY &&
                            root.packageName?.toString() == packageName) ->
                        readFocusedApplication(captureNodes)
                    else -> {
                        markTargetInactive()
                        true
                    }
                }
            } finally {
                window.recycle()
            }
        } finally {
            root.recycle()
        }
    }

    // Touching our non-focusable controls or the keyboard can make that window active.
    @Suppress("DEPRECATION")
    private fun readFocusedApplication(captureNodes: Boolean): Boolean {
        val interactive = windows
        try {
            val focused = interactive.singleOrNull {
                it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isFocused &&
                    it.displayId == Display.DEFAULT_DISPLAY && !it.isInPictureInPictureMode
            }
            val root = focused?.root
            if (focused == null || root == null) {
                clearUnavailableScreen()
                return false
            }
            return try {
                readApplicationWindow(root, focused, captureNodes)
            } finally {
                root.recycle()
            }
        } finally {
            interactive.forEach { it.recycle() }
        }
    }

    private fun readApplicationWindow(
        root: AccessibilityNodeInfo,
        window: AccessibilityWindowInfo,
        captureNodes: Boolean,
    ): Boolean {
        if (root.packageName?.toString() != INDRIVE_PACKAGE) {
            markTargetInactive()
            return true
        }
        if (latestSnapshot != null && latestSnapshot?.windowId != root.windowId) {
            latestSnapshot = null
            assistant?.clearScreen()
        }
        if (!captureNodes) return true

        val snapshot = ScreenSnapshotExtractor.capture(root, INDRIVE_PACKAGE, window.screenBounds())
        if (snapshot.nodes.isEmpty() || !snapshot.windowBounds.hasArea) {
            clearUnavailableScreen()
            updateDetection(InDriveDetection.CONTENT_UNAVAILABLE)
            return false
        }
        latestSnapshot = snapshot
        assistant?.update(snapshot, keyboardBounds())
        updateDetection(InDriveDetection.ACTIVE)
        if (isDebuggable) logSnapshot(snapshot)
        return true
    }

    @Suppress("DEPRECATION")
    private fun keyboardBounds(): ScreenBounds? {
        val interactive = windows
        return try {
            interactive.firstOrNull {
                it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD && it.displayId == Display.DEFAULT_DISPLAY
            }?.screenBounds()?.takeIf { it.hasArea }
        } finally {
            interactive.forEach { it.recycle() }
        }
    }

    private fun AccessibilityWindowInfo.screenBounds(): ScreenBounds {
        val bounds = Rect()
        getBoundsInScreen(bounds)
        return ScreenBounds(bounds.left, bounds.top, bounds.right, bounds.bottom)
    }

    private fun pauseCapture() {
        handler.removeCallbacks(captureScreen)
        handler.removeCallbacks(retryCapture)
        markTargetInactive()
    }

    private fun clearUnavailableScreen() {
        latestSnapshot = null
        assistant?.hide(screenUnavailable = true)
        if (mutableStatus.value.detection == InDriveDetection.ACTIVE) {
            updateDetection(InDriveDetection.CONTENT_UNAVAILABLE)
        }
    }

    private fun markTargetInactive() {
        latestSnapshot = null
        assistant?.hide()
        when (mutableStatus.value.detection) {
            InDriveDetection.ACTIVE, InDriveDetection.CONTENT_UNAVAILABLE ->
                updateDetection(InDriveDetection.INACTIVE)
            InDriveDetection.WAITING, InDriveDetection.INACTIVE -> Unit
        }
    }

    private fun updateDetection(detection: InDriveDetection) {
        val previousStatus = mutableStatus.value
        if (previousStatus.detection == detection) return

        mutableStatus.value = previousStatus.copy(detection = detection)
        when (detection) {
            InDriveDetection.ACTIVE -> debugLog("inDrive detected")
            InDriveDetection.CONTENT_UNAVAILABLE -> debugLog("inDrive screen content unavailable")
            InDriveDetection.INACTIVE -> debugLog("inDrive inactive")
            InDriveDetection.WAITING -> Unit
        }
    }

    private fun disconnect() {
        if (!isConnected) return

        isConnected = false
        pauseCapture()
        assistant?.dispose()
        assistant = null
        unregisterReceiver(screenReceiver)
        mutableStatus.value = LiveAccessibilityStatus()
        debugLog("Accessibility service disconnected")
    }

    private fun logSnapshot(snapshot: ScreenSnapshot) {
        val nodes = snapshot.nodes
        debugLog(
            "inDrive snapshot nodes=${nodes.size}" +
                " text=${nodes.count { !it.text.isNullOrBlank() }}" +
                " descriptions=${nodes.count { !it.contentDescription.isNullOrBlank() }}" +
                " resourceIds=${nodes.count { it.resourceId != null }}" +
                " bounds=${nodes.count { it.bounds.hasArea }}" +
                " clickable=${nodes.count { it.isClickable }}" +
                " editable=${nodes.count { it.isEditable }}" +
                " visible=${nodes.count { it.isVisibleToUser }}" +
                " selected=${nodes.count { it.isSelected }}",
        )
    }

    private fun debugLog(message: String) {
        if (isDebuggable) Log.d(TAG, message)
    }

    companion object {
        private const val TAG = "Sahulat"
        private const val INDRIVE_PACKAGE = "sinet.startup.inDriver"
        private const val CAPTURE_DELAY_MS = 200L
        private const val FOREGROUND_WINDOW_CHANGES = AccessibilityEvent.WINDOWS_CHANGE_ADDED or
            AccessibilityEvent.WINDOWS_CHANGE_REMOVED or AccessibilityEvent.WINDOWS_CHANGE_ACTIVE or
            AccessibilityEvent.WINDOWS_CHANGE_FOCUSED or AccessibilityEvent.WINDOWS_CHANGE_PIP
        private val mutableStatus = MutableStateFlow(LiveAccessibilityStatus())
        internal val status = mutableStatus.asStateFlow()
    }
}
