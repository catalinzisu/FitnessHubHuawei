package ro.fitnesshub.data.health

import java.time.Duration
import java.time.Instant

/**
 * Adds up raw Health Connect records when Health Connect's own daily total comes back empty.
 *
 * Why it is needed: for steps, distance, calories and sleep, Health Connect's totals only count apps
 * in its "data sources and priority" list. Gadgetbridge is not always put in that list (and some
 * phones don't show the list at all), so the totals stay empty even though its per-minute records
 * are there. Heart rate is not affected, which is why it showed up while steps did not.
 *
 * Two apps can record the same steps (e.g. the phone and the watch), so the records are never mixed:
 * the day's value comes from one app only, the one with the biggest total.
 * Pure Kotlin, so it is unit-tested (RawTotalsTest).
 */
object RawTotals {

    /** A value written by one app (its package name). */
    data class Entry(val source: String, val value: Double)

    /** The app with the biggest total and that total; null when there are no records. */
    fun fromOneSource(entries: List<Entry>): Entry? =
        entries.groupBy { it.source }
            .map { (source, items) -> Entry(source, items.sumOf { it.value }) }
            .maxByOrNull { it.value }

    /**
     * For readings that are averaged, not added up (resting heart rate): the average of the app
     * with the most readings; null when there are none.
     */
    fun averageFromOneSource(entries: List<Entry>): Entry? =
        entries.groupBy { it.source }
            .maxByOrNull { (_, items) -> items.size }
            ?.let { (source, items) -> Entry(source, items.map { it.value }.average()) }

    /** Minutes asleep in one sleep session: its length minus the parts marked as awake. */
    fun asleepMinutes(start: Instant, end: Instant, awake: List<Pair<Instant, Instant>>): Double {
        val awakeMillis = awake.sumOf { (from, to) -> Duration.between(from, to).toMillis() }
        return (Duration.between(start, end).toMillis() - awakeMillis).coerceAtLeast(0) / 60_000.0
    }
}
