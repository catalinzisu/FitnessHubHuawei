package ro.fitnesshub.data.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ro.fitnesshub.data.health.RawTotals.Entry
import java.time.Instant

class RawTotalsTest {

    private val watch = "nodomain.freeyourgadget.gadgetbridge"
    private val phone = "com.sec.android.app.shealth"

    @Test
    fun sumsTheMinutesOfOneApp() {
        val total = RawTotals.fromOneSource(listOf(Entry(watch, 100.0), Entry(watch, 80.0), Entry(watch, 20.0)))
        assertEquals(Entry(watch, 200.0), total)
    }

    @Test
    fun neverAddsTwoAppsTogether_takesTheBiggerOne() {
        // The phone and the watch both counted the same walk: 1200 + 1500 would be wrong.
        val total = RawTotals.fromOneSource(
            listOf(Entry(phone, 700.0), Entry(watch, 900.0), Entry(phone, 500.0), Entry(watch, 600.0)),
        )
        assertEquals(Entry(watch, 1500.0), total)
    }

    @Test
    fun noRecords_noValue() {
        assertNull(RawTotals.fromOneSource(emptyList()))
    }

    @Test
    fun average_comesFromTheAppWithTheMostReadings() {
        val avg = RawTotals.averageFromOneSource(listOf(Entry(watch, 58.0), Entry(phone, 70.0), Entry(watch, 62.0)))
        assertEquals(Entry(watch, 60.0), avg)
        assertNull(RawTotals.averageFromOneSource(emptyList()))
    }

    @Test
    fun asleepMinutes_leavesOutTheAwakeParts() {
        val start = Instant.parse("2026-12-05T23:00:00Z")
        val end = Instant.parse("2026-12-06T07:00:00Z") // 8 h in bed
        val awake = listOf(
            Instant.parse("2026-12-06T03:00:00Z") to Instant.parse("2026-12-06T03:20:00Z"),
            Instant.parse("2026-12-06T06:50:00Z") to Instant.parse("2026-12-06T07:00:00Z"),
        )
        assertEquals(450.0, RawTotals.asleepMinutes(start, end, awake), 0.001) // 480 - 30
    }
}
