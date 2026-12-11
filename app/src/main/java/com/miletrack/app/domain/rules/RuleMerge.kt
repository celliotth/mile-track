package com.miletrack.app.domain.rules

import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.domain.model.RuleAnchor

/**
 * Finds places that have both a "start at" and an "end at" rule with the same category, which
 * read better as one "to or from" rule card.
 */
object RuleMerge {
    data class Item(
        val id: Long,
        val placeId: Long,
        val anchor: RuleAnchor,
        val category: DriveCategory,
        val enabled: Boolean,
        val suggested: Boolean,
    )

    data class Merge(
        val placeId: Long,
        val category: DriveCategory,
        val enabled: Boolean,
        val suggested: Boolean,
        /** Rule ids the single "to or from" rule replaces. */
        val replaces: List<Long>,
    )

    fun plan(rules: List<Item>): List<Merge> =
        rules.groupBy { Triple(it.placeId, it.category, it.suggested) }
            .mapNotNull { (key, group) ->
                val start = group.firstOrNull { it.anchor == RuleAnchor.START }
                val end = group.firstOrNull { it.anchor == RuleAnchor.END }
                if (start == null || end == null || group.any { it.anchor == RuleAnchor.EITHER }) return@mapNotNull null
                Merge(
                    placeId = key.first,
                    category = key.second,
                    enabled = start.enabled || end.enabled,
                    suggested = key.third,
                    replaces = listOf(start.id, end.id),
                )
            }
}
