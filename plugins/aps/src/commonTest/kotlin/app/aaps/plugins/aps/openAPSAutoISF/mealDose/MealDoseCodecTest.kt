package app.aaps.plugins.aps.openAPSAutoISF.mealDose

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MealDoseCodecTest {

    private val open = MealRecord(
        start = 1_795_000_000_000L,
        type = MealType.Lunch,
        size = MealSize.More,
        baseDose = 2.2,
        given = 2.85,
        givenAt = 1_795_000_060_000L,
        startBgMgdl = 111.6,
        isfMgdl = 43.2,
        iobStart = -0.35,
        activity = true
    )
    private val done = open.copy(
        start = 1_794_900_000_000L,
        type = MealType.Dinner,
        size = MealSize.Usual,
        activity = false,
        result = MealResult(MealExclusion.NextMeal, 6.125, 5.4, 201.0, 64.0, 132.0)
    )

    @Test
    fun mealsComeBackAsTheyWereStored() {
        val text = MealDoseCodec.encodeRecords(listOf(open, done))
        assertEquals(listOf(open, done), MealDoseCodec.decodeRecords(text))
    }

    @Test
    fun everyMealTypeSizeDayAndExclusionComesBack() {
        val records = MealType.entries.flatMap { type ->
            MealSize.entries.flatMap { size ->
                MealDay.entries.flatMap { day ->
                    MealExclusion.entries.map { exclusion ->
                        done.copy(type = type, size = size, day = day, result = done.result?.copy(exclusion = exclusion))
                    }
                }
            }
        }
        assertEquals(records, MealDoseCodec.decodeRecords(MealDoseCodec.encodeRecords(records)))
        assertEquals(listOf(open.copy(day = MealDay.Work)), MealDoseCodec.decodeRecords(MealDoseCodec.encodeRecords(listOf(open.copy(day = MealDay.Work)))))
    }

    @Test
    fun theMinutesToTheHighestGlucoseComeBack() {
        val withMinutes = done.copy(result = done.result?.copy(peakMinutes = 75))
        val atOnce = done.copy(start = done.start + 1, result = done.result?.copy(peakMinutes = 0))
        val text = MealDoseCodec.encodeRecords(listOf(withMinutes, atOnce, done))
        assertEquals(listOf(withMinutes, atOnce, done), MealDoseCodec.decodeRecords(text))
        // they are one more field at the end, and a meal without them is stored as before
        assertTrue(text.split("\n")[1].endsWith(";132.000;75"))
        assertTrue(text.split("\n")[3].endsWith(";132.000"))
    }

    @Test
    fun minutesThatCannotBeReadAreNotKnown() {
        val line = "1794900000000;D;U;-;2.200;2.850;1795000060000;111.600;43.200;-0.350;0;D;N;6.125;5.400;201.000;64.000;132.000"
        assertEquals(listOf(done), MealDoseCodec.decodeRecords("2\n$line"))
        assertEquals(listOf(done), MealDoseCodec.decodeRecords("2\n$line;x"))
        assertEquals(listOf(done), MealDoseCodec.decodeRecords("2\n$line;-5"))
        assertEquals(listOf(done), MealDoseCodec.decodeRecords("2\n$line;"))
    }

    @Test
    fun mealsOfABuildBeforeTheKindsOfDayAreStillRead() {
        val version1 = "1\n" +
            "1795000000000;L;M;2.200;2.850;1795000060000;111.600;43.200;-0.350;1;O\n" +
            "1794900000000;D;U;2.200;2.850;1795000060000;111.600;43.200;-0.350;0;D;N;6.125;5.400;201.000;64.000;132.000"
        assertEquals(listOf(open, done), MealDoseCodec.decodeRecords(version1))
        assertEquals(MealDay.Every, MealDoseCodec.decodeRecords(version1).first().day)
    }

    @Test
    fun noMealsIsAnEmptyText() {
        assertEquals("", MealDoseCodec.encodeRecords(emptyList()))
        assertEquals(emptyList(), MealDoseCodec.decodeRecords(""))
    }

    @Test
    fun aBrokenLineIsDroppedAndTheOthersAreKept() {
        val lines = MealDoseCodec.encodeRecords(listOf(open, done)).split("\n").toMutableList()
        lines.add(2, "this;is;not;a;meal")
        lines.add("1795000000000;L;U;-;abc;0;0;0;0;0;0;O")
        lines.add("1795000000000;Q;U;-;2.000;0;0;0;0;0;0;O")
        lines.add("1795000000000;L;U;X;2.000;0;0;0;0;0;0;O")
        lines.add("1795000000000;L;U;-;2.000;0;0;0;0;0;0;D;-;1.000")
        // a line of version 1 in a text of version 2
        lines.add("1795000000000;L;U;2.000;0;0;0;0;0;0;O")
        assertEquals(listOf(open, done), MealDoseCodec.decodeRecords(lines.joinToString("\n")))
    }

    @Test
    fun anUnknownVersionGivesNoMeals() {
        val text = MealDoseCodec.encodeRecords(listOf(open, done))
        assertEquals(emptyList(), MealDoseCodec.decodeRecords("3" + text.drop(1)))
        assertEquals(emptyList(), MealDoseCodec.decodeRecords("garbage"))
    }

    @Test
    fun aWaitingDoseComesBackAsItWasStored() {
        val waiting = WaitingDose(MealType.Breakfast, MealSize.Less, 1.4, 1_795_000_000_000L, 1_795_003_600_000L)
        assertEquals(waiting, MealDoseCodec.decodeWaiting(MealDoseCodec.encodeWaiting(waiting)))
        assertEquals("", MealDoseCodec.encodeWaiting(null))
        assertNull(MealDoseCodec.decodeWaiting(""))
    }

    @Test
    fun aWaitingDoseThatCannotBeReadIsNoDose() {
        assertNull(MealDoseCodec.decodeWaiting("garbage"))
        assertNull(MealDoseCodec.decodeWaiting("2;B;U;1.400;1;2"))
        assertNull(MealDoseCodec.decodeWaiting("1;X;U;1.400;1;2"))
        assertNull(MealDoseCodec.decodeWaiting("1;B;U;abc;1;2"))
        assertNull(MealDoseCodec.decodeWaiting("1;B;U;0.000;1;2"))
        assertNull(MealDoseCodec.decodeWaiting("1;B;U;-2.000;1;2"))
        assertNull(MealDoseCodec.decodeWaiting("1;B;U;NaN;1;2"))
        assertNull(MealDoseCodec.decodeWaiting("1;B;U;Infinity;1;2"))
        assertNull(MealDoseCodec.decodeWaiting("1;B;U;1.400;1"))
        assertNull(MealDoseCodec.decodeWaiting("1;B;U;1.400;1;2;3"))
    }

    @Test
    fun theDosesBeforeApplyComeBack() {
        val all = mapOf(DoseSlot.Breakfast to 1.5, DoseSlot.Lunch to 2.2, DoseSlot.LunchOff to 1.1, DoseSlot.Dinner to 0.0, DoseSlot.DinnerOff to 3.05)
        assertEquals(all, MealDoseCodec.decodeUndo(MealDoseCodec.encodeUndo(all)))
        val one = mapOf(DoseSlot.LunchOff to 2.2)
        assertEquals(one, MealDoseCodec.decodeUndo(MealDoseCodec.encodeUndo(one)))
        assertEquals("", MealDoseCodec.encodeUndo(emptyMap()))
        assertTrue(MealDoseCodec.decodeUndo("").isEmpty())
        assertTrue(MealDoseCodec.decodeUndo("garbage").isEmpty())
        assertTrue(MealDoseCodec.decodeUndo("2;1.000;2.000;3.000").isEmpty())
        assertEquals(mapOf(DoseSlot.Lunch to 2.2), MealDoseCodec.decodeUndo("2;-1.000;2.200;;;"))
    }

    @Test
    fun theDosesBeforeApplyOfABuildBeforeTheKindsOfDayAreStillRead() {
        assertEquals(mapOf(DoseSlot.Breakfast to 1.5, DoseSlot.Dinner to 3.0), MealDoseCodec.decodeUndo("1;1.500;;3.000"))
        assertTrue(MealDoseCodec.decodeUndo("1;1.500;;3.000;;").isEmpty())
    }

    @Test
    fun numbersHaveThreeDecimalsAndADot() {
        assertEquals("2.200", MealDoseCodec.number(2.2))
        assertEquals("-1.500", MealDoseCodec.number(-1.5))
        assertEquals("0.000", MealDoseCodec.number(0.0001))
        assertEquals("-0.001", MealDoseCodec.number(-0.0006))
        assertEquals("12345.679", MealDoseCodec.number(12345.6789))
        assertEquals("0.000", MealDoseCodec.number(Double.NaN))
        assertEquals("0.000", MealDoseCodec.number(Double.POSITIVE_INFINITY))
    }
}
