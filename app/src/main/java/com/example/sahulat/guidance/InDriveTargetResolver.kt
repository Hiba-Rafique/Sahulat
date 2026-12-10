package com.example.sahulat.guidance

import com.example.sahulat.accessibility.ScreenBounds
import com.example.sahulat.accessibility.ScreenNode
import com.example.sahulat.accessibility.ScreenSnapshot
import java.util.Locale

internal object InDriveTargetResolver {
    private val whitespace = Regex("[\\s\\u00A0]+")

    fun resolve(snapshot: ScreenSnapshot, viewport: ScreenBounds): Map<GuidanceTarget, ResolvedTarget> {
        val visibleArea = snapshot.windowBounds.intersect(viewport) ?: return emptyMap()
        val matches = mutableMapOf<GuidanceTarget, Pair<Int, ResolvedTarget>>()
        snapshot.nodes.forEachIndexed { index, node ->
            if (!node.isVisibleToUser || !node.isEnabled || node.bounds.intersect(visibleArea) == null) {
                return@forEachIndexed
            }
            val id = node.resourceId?.substringAfterLast('/')?.lowercase(Locale.ROOT)
            val labels = listOfNotNull(node.text, node.contentDescription, node.hint).map(::normalize)
            for (target in GuidanceTarget.entries) {
                val byId = id != null && id in target.resourceIds
                val byLabel = labels.any {
                    it in target.labels ||
                        (target == GuidanceTarget.CURRENT_FARE && it.startsWith("current fare:"))
                }
                if (!byId && !byLabel) continue

                val controlIndex = if (!target.requiresControl) index else
                    findControl(index, snapshot.nodes, visibleArea) ?: continue
                val control = snapshot.nodes[controlIndex]
                if ((target == GuidanceTarget.FROM || target == GuidanceTarget.TO) &&
                    !byId && !control.isEditable
                ) continue

                val bounds = control.bounds.intersect(visibleArea) ?: continue
                val score = (if (byId) 4 else 0) + (if (control === node) 2 else 0) +
                    (if (control.isEditable) 1 else 0)
                if (score > (matches[target]?.first ?: -1)) {
                    matches[target] = score to ResolvedTarget(target, bounds, control.isFocused, index)
                }
            }
        }
        return matches.mapValues { it.value.second }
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
