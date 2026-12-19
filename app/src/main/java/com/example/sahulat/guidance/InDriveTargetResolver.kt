package com.example.sahulat.guidance

import com.example.sahulat.accessibility.ScreenBounds
import com.example.sahulat.accessibility.ScreenNode
import com.example.sahulat.accessibility.ScreenSnapshot
import java.util.Locale

internal object InDriveTargetResolver {
    private val whitespace = Regex("[\\s\\u00A0]+")

    fun resolve(
        snapshot: ScreenSnapshot,
        viewport: ScreenBounds,
        targets: Set<GuidanceTarget> = PassengerScreens.bookingControls,
    ): Map<GuidanceTarget, ResolvedTarget> {
        if (targets.isEmpty()) return emptyMap()
        val visibleArea = snapshot.windowBounds.intersect(viewport) ?: return emptyMap()
        val matches = mutableMapOf<GuidanceTarget, Pair<Int, ResolvedTarget>>()
        val ambiguous = mutableSetOf<GuidanceTarget>()
        snapshot.nodes.forEachIndexed { index, node ->
            if (!node.isVisibleToUser || !node.isEnabled || node.bounds.intersect(visibleArea) == null) {
                return@forEachIndexed
            }
            val id = node.resourceId?.substringAfterLast('/')?.lowercase(Locale.ROOT)
            val labels = listOfNotNull(node.text, node.contentDescription, node.hint).map(::normalize)
            for (target in targets) {
                val byId = id != null && id in target.resourceIds
                val byLabel = labels.any {
                    it in target.labels ||
                        (target == GuidanceTarget.CURRENT_FARE && it.startsWith("current fare:"))
                }
                if ((!byId && !byLabel) || !PassengerScreens.belongsToControl(target, index, snapshot.nodes)) continue

                val controlIndex = if (!target.requiresControl) index else
                    findControl(index, snapshot.nodes, visibleArea) ?: continue
                val control = snapshot.nodes[controlIndex]
                if ((target == GuidanceTarget.FROM || target == GuidanceTarget.TO) &&
                    !byId && !control.isEditable
                ) continue

                val bounds = control.bounds.intersect(visibleArea) ?: continue
                if (!target.onlineSupported && (bounds.width * 2 < control.bounds.width ||
                        bounds.height * 2 < control.bounds.height)
                ) continue
                if (PassengerScreens.isDrawerRow(target) && bounds.width * 3 < visibleArea.width) continue
                val score = (if (byId) 4 else 0) + (if (control === node) 2 else 0) +
                    (if (control.isEditable) 1 else 0)
                val previous = matches[target]
                if (score > (previous?.first ?: -1)) {
                    matches[target] = score to ResolvedTarget(target, bounds, control.isFocused, index,
                        isSelected = node.isSelected || control.isSelected || node.checked == true || control.checked == true)
                    ambiguous.remove(target)
                } else if (!target.onlineSupported && previous?.first == score && previous.second.bounds != bounds) {
                    ambiguous.add(target)
                }
            }
        }
        return matches.filterKeys { it !in ambiguous }.mapValues { it.value.second }
    }

    private fun findControl(
        index: Int,
        nodes: List<ScreenNode>,
        visibleArea: ScreenBounds,
    ): Int? {
        var current: Int? = index
        val maxAncestorArea = visibleArea.width.toLong() * visibleArea.height * 0.65
        while (current != null) {
            val candidate = nodes.getOrNull(current) ?: break
            val bounds = candidate.bounds.intersect(visibleArea)
            if (candidate.isVisibleToUser && candidate.isEnabled && bounds != null &&
                (candidate.isClickable || candidate.isEditable) &&
                (current == index || bounds.width.toLong() * bounds.height <= maxAncestorArea)
            ) return current
            current = candidate.parentIndex
        }
        return null
    }

    private fun normalize(label: String): String =
        label.trim().lowercase(Locale.ROOT).replace(whitespace, " ").trimEnd('?', ':', ' ')
}
