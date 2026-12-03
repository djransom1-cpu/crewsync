package com.djransom.crewsync.util

import com.djransom.crewsync.data.model.SchedulePhase

/**
 * A phase's bar colour. Blank (the default) means the bar is coloured by its status; otherwise it's
 * one picked for the phase itself, or given to every phase of its trade at once - stored on each
 * phase as "#RRGGBB", the same field the connector's create_phase / update_phase write.
 */
val PHASE_COLORS = listOf(
    "#D32F2F", "#C2185B", "#7B1FA2", "#512DA8", "#1976D2", "#0097A7", "#00796B",
    "#388E3C", "#AFB42B", "#FBC02D", "#F57C00", "#5D4037", "#455A64"
)

/** "#RRGGBB" (or without the #, or "#AARRGGBB") as an ARGB value for Color(); null for blank or anything else. */
fun parsePhaseColor(hex: String): Long? {
    val digits = hex.trim().removePrefix("#")
    if (digits.isEmpty() || digits.any { it !in "0123456789abcdefABCDEF" }) return null
    val value = digits.toLongOrNull(16) ?: return null
    return when (digits.length) {
        6 -> 0xFF000000L or value
        8 -> value
        else -> null
    }
}

/** The stored form of a colour: "#RRGGBB" in capitals, or "" if it isn't one. */
fun normalizePhaseColor(hex: String): String =
    if (parsePhaseColor(hex) == null) "" else "#" + hex.trim().removePrefix("#").uppercase()

private fun tradeKey(trade: String) = trade.trim().lowercase()

/** The colour the phases of [trade] already have (the most common one), or "" if none has one - what a new phase of that trade starts with. */
fun tradeColor(phases: List<SchedulePhase>, trade: String): String {
    val key = tradeKey(trade)
    if (key.isEmpty()) return ""
    return phases.filter { tradeKey(it.trade) == key }
        .map { normalizePhaseColor(it.color) }.filter { it.isNotEmpty() }
        .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: ""
}

/** The phases of [trade] not yet in [color] - what "Use this color for every ... phase" changes. */
fun phasesToRecolor(phases: List<SchedulePhase>, trade: String, color: String): List<SchedulePhase> {
    val key = tradeKey(trade)
    if (key.isEmpty()) return emptyList()
    val stored = normalizePhaseColor(color)
    return phases.filter { tradeKey(it.trade) == key && normalizePhaseColor(it.color) != stored }
}
