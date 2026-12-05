package app.aaps.plugins.aps.openAPSAutoISF.learning

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LearningCodecTest {

    private val time = 1_733_400_000_000L

    private val full = Situation(minuteOfDay = 735, workDay = true, steps3h = 820, steps24h = 7400, effortMinutes = 12, restingPulse = -1.5)
    private val bare = Situation(minuteOfDay = 15, workDay = false)

    private val rises = listOf(
        RiseSample(time, full, slopeMgdl = 12.5, mealSize = 'U', applied = 1.06, tuning = -123456, end = RiseEnd.StillHigh, peakMgdl = 187.0, lowestMgdl = 121.0),
        RiseSample(time + 1000, bare, slopeMgdl = 9.0, end = RiseEnd.Low, peakMgdl = 150.0, lowestMgdl = 61.0)
    )
    private val quiet = listOf(
        QuietSample(time, full, ratio = 0.875, weight = 0.5),
        QuietSample(time + 3_600_000, bare, ratio = 0.75, weight = 2.0)
    )

    @Test
    fun samplesComeBackAsTheyWere() {
        val text = LearningCodec.encodeSamples(rises, quiet)

        val (readRises, readQuiet) = LearningCodec.decodeSamples(text)

        assertEquals(rises, readRises)
        assertEquals(quiet, readQuiet)
    }

    @Test
    fun noSamplesAreAnEmptyText() {
        assertEquals("", LearningCodec.encodeSamples(emptyList(), emptyList()))
        assertEquals(emptyList<RiseSample>() to emptyList<QuietSample>(), LearningCodec.decodeSamples(""))
    }

    @Test
    fun aBrokenLineIsDroppedAndTheOthersAreKept() {
        val lines = LearningCodec.encodeSamples(rises, quiet).split('\n').toMutableList()
        lines[1] = lines[1].replace(";S;", ";?;")
        lines.add("Q;not;a;line")
        lines.add("something else")

        val (readRises, readQuiet) = LearningCodec.decodeSamples(lines.joinToString("\n"))

        assertEquals(listOf(rises[1]), readRises)
        assertEquals(quiet, readQuiet)
    }

    @Test
    fun aSampleWithAValueThatCannotBeIsDropped() {
        val wrongRatio = LearningCodec.encodeSamples(emptyList(), listOf(quiet[0])).replace(";875;", ";3000;")
        val wrongFactor = LearningCodec.encodeSamples(listOf(rises[0]), emptyList()).replace(";1060;", ";2500;")

        assertTrue(LearningCodec.decodeSamples(wrongRatio).second.isEmpty())
        assertTrue(LearningCodec.decodeSamples(wrongFactor).first.isEmpty())
    }

    @Test
    fun aTextOfAnotherVersionIsNotRead() {
        val text = LearningCodec.encodeSamples(rises, quiet).replaceFirst("1\n", "9\n")

        val (readRises, readQuiet) = LearningCodec.decodeSamples(text)

        assertTrue(readRises.isEmpty())
        assertTrue(readQuiet.isEmpty())
    }

    @Test
    fun theProgressComesBackAsItWas() {
        val progress = LearningProgress(
            quietDone = time,
            risesDone = time - 14_400_000,
            readFrom = time - 56 * 86_400_000L,
            lastRiseStart = time - 20_000_000,
            hasSteps = true,
            hasPulse = false,
            workMarks = listOf(time - 90_000_000, time - 3_000_000),
            open = listOf(
                OpenRise(time - 7_000_000, slopeMgdl = 14.0, factorSum = 3.24, runs = 3, tuning = 77, paused = false),
                OpenRise(time - 600_000, slopeMgdl = 9.5, paused = true)
            )
        )

        assertEquals(progress, LearningCodec.decodeProgress(LearningCodec.encodeProgress(progress)))
    }

    @Test
    fun theFactorOfARiseIsTheMeanOverItsLoopRuns() {
        assertEquals(1.08, OpenRise(time, 12.0, factorSum = 3.24, runs = 3).applied, 0.0001)
        assertEquals(1.0, OpenRise(time, 12.0).applied, 0.0001)
    }

    @Test
    fun aProgressThatCannotBeReadIsTheEmptyOne() {
        assertEquals(LearningProgress(), LearningCodec.decodeProgress(""))
        assertEquals(LearningProgress(), LearningCodec.decodeProgress("9\nP;1;2;3;4;1;1"))
        assertEquals(LearningProgress(), LearningCodec.decodeProgress("1\nP;x;2;3;4;1;1"))
    }
}
