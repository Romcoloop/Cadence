package app.aaps.plugins.aps.openAPSAutoISF.learning

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ActivitySignalsTest {

    private val minute = 60_000L
    private val start = 1_000 * 24 * 60 * minute

    /**
     * A row every 5 minutes from [from] on, [blocks] of them, with [perBlock] steps in each 5 minutes.
     * The sums are those of a counter that started at [from].
     */
    private fun walking(from: Long, blocks: Int, perBlock: Int): List<StepRow> =
        (1..blocks).map { k ->
            StepRow(
                time = from + k * 5 * minute,
                steps5 = perBlock,
                steps30 = minOf(k, 6) * perBlock,
                steps60 = minOf(k, 12) * perBlock,
                steps180 = minOf(k, 36) * perBlock
            )
        }

    @Test
    fun stepsOfSixHoursAreTwoWindowsOfThreeHours() {
        val rows = walking(start, 72, 100)

        assertEquals(7200, ActivitySignals.stepsBetween(rows, start, start + 360 * minute))
    }

    @Test
    fun stepsOfATimeThatIsNoWholeWindowAreNotCountedTwice() {
        val rows = walking(start, 72, 100)

        // 100 minutes are 20 blocks: one hour, then half an hour, then two single blocks.
        assertEquals(2000, ActivitySignals.stepsBetween(rows, start, start + 100 * minute))
    }

    @Test
    fun aStretchWithoutRowsAddsNothing() {
        // Rows only for the last hour of six.
        val rows = walking(start + 300 * minute, 12, 100)

        assertEquals(1200, ActivitySignals.stepsBetween(rows, start, start + 360 * minute))
    }

    @Test
    fun withoutRowsTheStepsAreNotKnown() {
        assertNull(ActivitySignals.stepsBetween(emptyList(), start, start + 360 * minute))
        assertNull(ActivitySignals.steps3h(emptyList(), start))
    }

    @Test
    fun stepsOfThreeHoursComeFromTheNewestRow() {
        val rows = walking(start, 72, 100)

        assertEquals(3600, ActivitySignals.steps3h(rows, start + 362 * minute))
    }

    @Test
    fun anOldRowSaysNothingAboutNow() {
        val rows = walking(start, 72, 100)

        assertNull(ActivitySignals.steps3h(rows, start + 360 * minute + 20 * minute))
    }

    @Test
    fun theRestingHeartRateIsNearTheLowestOfTheNight() {
        // 60 readings from 50 to 109: one in ten is below 56.
        val night = (0 until 60).map { PulsePoint(start + it * 5 * minute, 50.0 + it, minute) }

        assertEquals(56.0, ActivitySignals.nightRest(night, start))
    }

    @Test
    fun aNightWithFewReadingsHasNoRestingHeartRate() {
        val night = (0 until 10).map { PulsePoint(start + it * 5 * minute, 55.0, minute) }

        assertNull(ActivitySignals.nightRest(night, start))
    }

    @Test
    fun theUsualRestingHeartRateIsTheMiddleOne() {
        assertEquals(56.0, ActivitySignals.usualRest(listOf(54.0, 60.0, 56.0, 55.0, 70.0)))
        assertEquals(55.5, ActivitySignals.usualRest(listOf(54.0, 60.0, 56.0, 55.0, 70.0, 50.0)))
        assertNull(ActivitySignals.usualRest(listOf(54.0, 60.0, 56.0, 55.0)))
    }

    @Test
    fun aHighHeartRateWithoutStepsIsEffort() {
        val now = start + 180 * minute
        // 20 minutes at 120 with a usual resting heart rate of 60, the rest at 70.
        val pulse = (1..180).map { PulsePoint(start + it * minute, if (it in 100..119) 120.0 else 70.0, minute) }

        assertEquals(20, ActivitySignals.effortMinutes(pulse, emptyList(), 60.0, now))
    }

    @Test
    fun aHighHeartRateFromWalkingIsNotCountedAgain() {
        val now = start + 180 * minute
        val pulse = (1..180).map { PulsePoint(start + it * minute, 120.0, minute) }
        val rows = walking(start, 36, 400)

        assertEquals(0, ActivitySignals.effortMinutes(pulse, rows, 60.0, now))
    }

    @Test
    fun effortIsNotKnownWithoutHeartRate() {
        val now = start + 180 * minute

        assertNull(ActivitySignals.effortMinutes(emptyList(), emptyList(), 60.0, now))
        assertNull(ActivitySignals.effortMinutes(listOf(PulsePoint(now, 120.0, minute)), emptyList(), null, now))
    }
}
