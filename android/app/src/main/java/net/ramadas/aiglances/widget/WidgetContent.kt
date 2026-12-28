package net.ramadas.aiglances.widget

import net.ramadas.aiglances.data.AppState
import net.ramadas.aiglances.data.Meter
import net.ramadas.aiglances.data.ProviderId
import net.ramadas.aiglances.data.UsageError
import net.ramadas.aiglances.data.UsageRecord
import net.ramadas.aiglances.data.UsageWindow
import net.ramadas.aiglances.data.WidgetConfig
import net.ramadas.aiglances.refresh.RefreshPolicy

enum class Status {
    OK,

    /** Connected, but nothing was read yet. */
    LOADING,

    /** The reading is older than it should be, or its limit has reset since. */
    STALE,
    SIGN_IN,
    OFFLINE,
    FAILED,

    /** The provider was disconnected. */
    NOT_CONNECTED,
}

/** What a widget says about one provider. [meters] holds the last good figures, whatever the [status]. */
data class ProviderContent(
    val provider: ProviderId,
    val status: Status,
    /** The limit to lead with, then the others in order of length. */
    val meters: List<Meter> = emptyList(),
    val fetchedAt: Long = 0,
    /** The figures are made up. */
    val isDemo: Boolean = false,
) {
    val main: Meter? get() = meters.firstOrNull()

    /** The limits that the ring style draws: the inner ring, then the outer one. Only one when there is one range. */
    val rings: List<Meter> get() = meters.rings()
}

/** Turns the saved state into what [config]'s widget shows. An empty list means no provider was chosen. */
fun widgetContent(state: AppState, config: WidgetConfig, batterySaver: Boolean, now: Long): List<ProviderContent> =
    config.providers.map { id ->
        val record = state.usage[id]
        if (id !in state.accounts || record == null) return@map ProviderContent(id, Status.NOT_CONNECTED)
        // Rings show two limits of their own choice.
        val meters = record.report?.meters.orEmpty().leadBy(config.window.takeUnless { config.showsRings })
        val shown = meters.rings().takeIf { config.showsRings && it.isNotEmpty() } ?: meters.take(1)
        ProviderContent(id, record.status(shown, config, batterySaver, now), meters, record.fetchedAt, state.isDemo(id))
    }

private fun UsageRecord.status(shown: List<Meter>, config: WidgetConfig, batterySaver: Boolean, now: Long): Status = when {
    error == UsageError.SIGN_IN -> Status.SIGN_IN
    error == UsageError.OFFLINE -> Status.OFFLINE
    error != null -> Status.FAILED
    shown.isEmpty() -> Status.LOADING
    shown.any { it.resetsAt != null && it.resetsAt <= now } -> Status.STALE
    // One late refresh is normal: the system decides when background work runs.
    now - fetchedAt > RefreshPolicy.effectiveMinutes(config.intervalMinutes, batterySaver) * 60_000L * 5 / 2 -> Status.STALE
    else -> Status.OK
}

/**
 * Puts the meter for [window] first. Without a choice, or when the provider doesn't report that limit, it is the one
 * closest to running out. When several limits are for that window, the one for the whole plan leads, or else the one
 * closest to running out. A tools-only allowance leads only when there is nothing else.
 */
fun List<Meter>.leadBy(window: UsageWindow?): List<Meter> {
    val asked = filter { it.window == window && !it.toolsOnly }
    val main = asked.firstOrNull { it.scope == null }
        ?: asked.ifEmpty { filterNot { it.toolsOnly } }.ifEmpty { this }.maxByOrNull { it.percent ?: -1.0 }
        ?: return this
    return listOf(main) + (this - main)
}

/**
 * The limit with the shortest range and the one with the longest, or just one when all have the same range. Several limits
 * of one range follow the rule of [leadBy]: the one for the whole plan, or else the one closest to running out. Amounts
 * without a percentage can't fill a ring.
 */
fun List<Meter>.rings(): List<Meter> {
    val limits = filter { it.percent != null }
    val candidates = limits.filterNot { it.toolsOnly }.ifEmpty { limits }
    val windows = candidates.map { it.window }
    return listOfNotNull(windows.minOrNull(), windows.maxOrNull()).distinct()
        .map { window -> candidates.filter { it.window == window }.leadBy(window).first() }
}
