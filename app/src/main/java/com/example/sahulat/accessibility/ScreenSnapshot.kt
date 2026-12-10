package com.example.sahulat.accessibility

import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo

internal data class ScreenSnapshot(
    val windowId: Int,
    val capturedAtElapsedMillis: Long,
    val nodes: List<ScreenNode>,
    val windowBounds: ScreenBounds,
)

internal data class ScreenNode(
    val text: String?,
    val contentDescription: String?,
    val resourceId: String?,
    val bounds: ScreenBounds,
    val isClickable: Boolean,
    val isEditable: Boolean,
    val isVisibleToUser: Boolean,
    val isSelected: Boolean,
    val parentIndex: Int?,
    val hint: String?,
    val isEnabled: Boolean,
    val isFocused: Boolean,
    val checked: Boolean? = null,
)

internal data class ScreenBounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val hasArea: Boolean get() = left < right && top < bottom
    val width: Int get() = right - left
    val height: Int get() = bottom - top

    fun intersect(other: ScreenBounds): ScreenBounds? =
        ScreenBounds(
            maxOf(left, other.left), maxOf(top, other.top),
            minOf(right, other.right), minOf(bottom, other.bottom),
        ).takeIf { it.hasArea }
}

internal object ScreenSnapshotExtractor {
    private const val MAX_NODE_LOOKUPS = 512
    private const val MAX_DEPTH = 48

    // Node recycling releases pooled objects on Android 11 and 12.
    @Suppress("DEPRECATION")
    fun capture(
        root: AccessibilityNodeInfo,
        packageName: String,
        windowBounds: ScreenBounds,
    ): ScreenSnapshot {
        val capturedAt = SystemClock.elapsedRealtime()
        val nodes = mutableListOf<ScreenNode>()
        val bounds = Rect()
        var remainingLookups = MAX_NODE_LOOKUPS - 1

        fun visit(node: AccessibilityNodeInfo, depth: Int, parentIndex: Int?) {
            if (node.packageName?.toString() != packageName || node.isPassword) return
            val id = node.viewIdResourceName?.substringAfterLast('/')
            if (id != null && isMovingAnchor(id) && !node.refresh()) return

            node.getBoundsInScreen(bounds)
            val indexInSnapshot = nodes.size
            nodes += ScreenNode(
                text = node.text?.toString(),
                contentDescription = node.contentDescription?.toString(),
                resourceId = node.viewIdResourceName,
                bounds = ScreenBounds(bounds.left, bounds.top, bounds.right, bounds.bottom),
                isClickable = node.isClickable,
                isEditable = node.isEditable,
                isVisibleToUser = node.isVisibleToUser,
                isSelected = node.isSelected,
                parentIndex = parentIndex,
                hint = node.hintText?.toString(),
                isEnabled = node.isEnabled,
                isFocused = node.isFocused,
                checked = if (node.isCheckable) node.isChecked else null,
            )

            if (depth >= MAX_DEPTH) return
            for (index in 0 until node.childCount) {
                if (remainingLookups == 0) break
                remainingLookups--
                val child = node.getChild(index) ?: continue
                try {
                    visit(child, depth + 1, indexInSnapshot)
                } finally {
                    child.recycle()
                }
            }
        }

        visit(root, depth = 0, parentIndex = null)
        return ScreenSnapshot(root.windowId, capturedAt, nodes.toList(), windowBounds)
    }

    private fun isMovingAnchor(id: String): Boolean =
        id == "selected_tariff_price" || id == "sbs_selected_tariff_card" ||
            id == "form_footer_container" || id == "autoaccept_container" ||
            id.startsWith("sbs_tariff_card_") || id == "sbs_increase_price_button" ||
            id == "sbs_decrease_price_button" ||
            id == "autocomplete_departure_field" || id == "autocomplete_destination_field"
}
