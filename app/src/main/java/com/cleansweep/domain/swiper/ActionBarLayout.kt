/*
 * CleanSweep
 * Copyright (c) 2025 LoopOtto
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package com.cleansweep.domain.swiper

/**
 * One button of the swiper's bottom action bar.
 *
 * The order of these entries is also the order of the default layout, so a fresh install and a
 * "reset layout" action both produce the same, hand-tuned arrangement.
 */
enum class SwiperBarAction {
    // Primary decision row.
    DELETE,
    UNDO,
    KEEP,
    SKIP,
    SUMMARY,

    // Quick tool row.
    SHARE,
    OPEN,
    MOVE_TO_EDIT,
    SCREENSHOT,
    ADD_FOLDER,
    /**
     * Hand the current photo to ACG Image Tracer.
     *
     * Appended last on purpose: [ActionBarLayout.decode] rebuilds a stored layout by walking the
     * enum, so a new entry costs existing users nothing and lands at the end of the tool row.
     */
    TRACE_SOURCE
}

/**
 * The user's custom arrangement of [SwiperBarAction]s.
 *
 * Two rows rather than one flat list: the swift decision buttons and the secondary tools are
 * rendered in rows of different heights, so a flat list would still need a split index that could
 * drift out of range. Drags may cross rows - the lists keep whatever the user produced, they are
 * not constrained to the default sizes.
 */
data class ActionBarConfig(
    val primaryRow: List<SwiperBarAction>,
    val toolRow: List<SwiperBarAction>
) {

    /** Every action, primary row first, without duplicates. */
    val allActions: List<SwiperBarAction>
        get() = (primaryRow + toolRow).distinct()
}

/**
 * Pure layout rules for the swiper's draggable action bar.
 *
 * Kept out of the composable and the ViewModel so the interesting parts - drag semantics, the
 * DataStore round trip and the "never lose a button" upgrades - are all unit testable on the JVM
 * without an emulator.
 */
object ActionBarLayout {

    val DEFAULT_PRIMARY_ROW: List<SwiperBarAction> = listOf(
        SwiperBarAction.DELETE,
        SwiperBarAction.UNDO,
        SwiperBarAction.KEEP,
        SwiperBarAction.SKIP,
        SwiperBarAction.SUMMARY
    )

    val DEFAULT_TOOL_ROW: List<SwiperBarAction> = listOf(
        SwiperBarAction.SHARE,
        SwiperBarAction.OPEN,
        SwiperBarAction.MOVE_TO_EDIT,
        SwiperBarAction.SCREENSHOT,
        SwiperBarAction.ADD_FOLDER,
        SwiperBarAction.TRACE_SOURCE
    )

    val DEFAULT_CONFIG: ActionBarConfig = ActionBarConfig(DEFAULT_PRIMARY_ROW, DEFAULT_TOOL_ROW)

    /** The row an action starts in when the user never moved it anywhere. */
    fun defaultRowOf(action: SwiperBarAction): List<SwiperBarAction> =
        if (action in DEFAULT_PRIMARY_ROW) DEFAULT_PRIMARY_ROW else DEFAULT_TOOL_ROW

    private const val ROW_SEPARATOR = "|"
    private const val ACTION_SEPARATOR = ","

    /**
     * Moves [fromAction] into [toAction]'s slot, swapping with it.
     *
     * Handles both cases the UI offers: reordering inside one row and dragging across the two rows.
     * A move onto itself, or one involving an action that is not in the config, is a no-op so a
     * stale drag can never corrupt the stored layout.
     */
    fun moveAction(
        config: ActionBarConfig,
        fromAction: SwiperBarAction,
        toAction: SwiperBarAction
    ): ActionBarConfig {
        if (fromAction == toAction) return config

        val primary = config.primaryRow.toMutableList()
        val tools = config.toolRow.toMutableList()

        val fromInPrimary = primary.indexOf(fromAction)
        val fromInTools = tools.indexOf(fromAction)
        val toInPrimary = primary.indexOf(toAction)
        val toInTools = tools.indexOf(toAction)

        // Unknown action or unknown target: keep the layout as-is.
        if (fromInPrimary < 0 && fromInTools < 0) return config
        if (toInPrimary < 0 && toInTools < 0) return config

        if (fromInPrimary >= 0 && toInPrimary >= 0) {
            return config.copy(primaryRow = moveWithinRow(primary, fromInPrimary, toInPrimary))
        }
        if (fromInTools >= 0 && toInTools >= 0) {
            return config.copy(toolRow = moveWithinRow(tools, fromInTools, toInTools))
        }

        // Cross-row drag: pull the action out of its row and drop it exactly where the target sits.
        if (fromInPrimary >= 0) {
            primary.removeAt(fromInPrimary)
            tools.add(toInTools.coerceIn(0, tools.size), fromAction)
            return config.copy(primaryRow = primary, toolRow = tools)
        }
        tools.removeAt(fromInTools)
        primary.add(toInPrimary.coerceIn(0, primary.size), fromAction)
        return config.copy(primaryRow = primary, toolRow = tools)
    }

    /**
     * Reorders [row] by taking the item at [fromIndex] and inserting it at [toIndex].
     *
     * The target index is measured before the removal, which is what makes an adjacent drag look
     * like a swap instead of a no-op.
     */
    private fun moveWithinRow(
        row: MutableList<SwiperBarAction>,
        fromIndex: Int,
        toIndex: Int
    ): List<SwiperBarAction> {
        val item = row.removeAt(fromIndex)
        row.add(toIndex.coerceIn(0, row.size), item)
        return row.toList()
    }

    /**
     * Serialises the layout for DataStore.
     *
     * A plain "row|row" string was preferred over JSON or a delimited single list because it stays
     * readable in `adb shell` dumps and cannot be mis-parsed by a future formatter change.
     */
    fun encode(config: ActionBarConfig): String =
        config.primaryRow.joinToString(ACTION_SEPARATOR) { it.name } +
            ROW_SEPARATOR +
            config.toolRow.joinToString(ACTION_SEPARATOR) { it.name }

    /**
     * Parses a stored layout, repairing whatever is wrong with it.
     *
     * Upgrades are the interesting case: an older build knows fewer actions, a corrupted write can
     * duplicate one or contain a name from a removed build. Unknown and duplicate entries are
     * dropped, and every action the current build knows is re-inserted into the row it belongs to
     * by default - so a button can never disappear because of a bad preference value.
     */
    fun decode(raw: String?): ActionBarConfig {
        if (raw.isNullOrBlank()) return DEFAULT_CONFIG

        val rows = raw.split(ROW_SEPARATOR, limit = 2)
        val known = SwiperBarAction.entries.toSet()
        val seen = mutableSetOf<SwiperBarAction>()
        val primary = mutableListOf<SwiperBarAction>()
        val tools = mutableListOf<SwiperBarAction>()

        fun parseInto(row: String?, target: MutableList<SwiperBarAction>) {
            if (row.isNullOrBlank()) return
            row.split(ACTION_SEPARATOR).forEach { token ->
                val name = token.trim()
                if (name.isEmpty()) return@forEach
                val action = known.firstOrNull { it.name == name } ?: return@forEach
                if (!seen.add(action)) return@forEach
                target.add(action)
            }
        }

        parseInto(rows.getOrNull(0), primary)
        parseInto(rows.getOrNull(1), tools)

        // Re-add anything the stored string forgot, in default order, to its default row.
        SwiperBarAction.entries.forEach { action ->
            if (action !in seen) {
                if (action in DEFAULT_PRIMARY_ROW) primary.add(action) else tools.add(action)
            }
        }

        return ActionBarConfig(primaryRow = primary, toolRow = tools)
    }

    /**
     * Whether an action can be drawn right now.
     *
     * Hiding is a render-time decision only: the action keeps its slot in the config, so turning
     * "merge keep and skip" back off (or opening a video) puts it back where the user left it.
     *
     * [SwiperBarAction.TRACE_SOURCE] is image-only: the tracer indexes still pictures, so showing
     * the button on a video would offer something that can never work.
     */
    fun isActionVisible(
        action: SwiperBarAction,
        hideSkipButton: Boolean,
        isVideo: Boolean
    ): Boolean = when (action) {
        SwiperBarAction.SKIP -> !hideSkipButton
        SwiperBarAction.SCREENSHOT -> isVideo
        SwiperBarAction.TRACE_SOURCE -> !isVideo
        else -> true
    }

    /** Primary row as it should be drawn, hidden actions filtered out but still stored. */
    fun visiblePrimaryRow(
        config: ActionBarConfig,
        hideSkipButton: Boolean,
        isVideo: Boolean
    ): List<SwiperBarAction> = config.primaryRow.filter { isActionVisible(it, hideSkipButton, isVideo) }

    /** Tool row as it should be drawn, hidden actions filtered out but still stored. */
    fun visibleToolRow(
        config: ActionBarConfig,
        hideSkipButton: Boolean,
        isVideo: Boolean
    ): List<SwiperBarAction> = config.toolRow.filter { isActionVisible(it, hideSkipButton, isVideo) }
}
