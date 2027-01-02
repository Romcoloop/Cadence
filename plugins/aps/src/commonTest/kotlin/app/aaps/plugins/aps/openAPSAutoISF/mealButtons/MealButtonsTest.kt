package app.aaps.plugins.aps.openAPSAutoISF.mealButtons

import app.aaps.plugins.aps.openAPSAutoISF.AutoIsfEasy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The rules, the stored text and the class of the meal buttons, with a fake store. */
class MealButtonsTest {

    private class FakeStore(
        var list: List<MealEntry> = emptyList(),
        var text: String = "",
        var time: Long = NOW
    ) : MealButtonStore {

        var writes = 0

        override fun entries(): List<MealEntry> = list
        override fun read(): String = text
        override fun write(text: String) {
            this.text = text
            writes++
        }

        override fun now(): Long = time
        override fun changes(): Flow<Unit> = emptyFlow()
    }

    private fun entry(guid: String, lastUsed: Long, name: String = guid) =
        MealEntry(guid = guid, name = name, mode = 1, insulin = 3.0, carbs = 0, lastUsed = lastUsed)

    private fun on(rise: Int, plateau: Int) = MealSteps(on = true, rise = rise, plateau = plateau)

    private fun settings(vararg steps: Pair<String, MealSteps>, minutes: Int = 120, ignoreBefore: Long = 0L) =
        MealButtonSettings(minutes = minutes, ignoreBefore = ignoreBefore, steps = steps.toMap())

    // ---------- the rules ----------

    @Test
    fun noButtonIsInForceWhenNoneIsSwitchedOn() {
        val entries = listOf(entry("a", NOW - 10 * MINUTE))

        assertNull(MealButtonRules.hold(entries, MealButtonSettings(), NOW))
        assertNull(MealButtonRules.hold(entries, settings("a" to MealSteps(on = false, rise = 4, plateau = 2)), NOW))
    }

    @Test
    fun aButtonUsedInsideTheTimeIsInForceWithItsSteps() {
        val used = NOW - 10 * MINUTE

        val hold = MealButtonRules.hold(listOf(entry("a", used, name = "Large")), settings("a" to on(4, 2)), NOW)

        assertEquals(MealHold(guid = "a", name = "Large", rise = 4, plateau = 2, since = used, until = used + 120 * MINUTE), hold)
    }

    @Test
    fun aButtonIsInForceUntilTheTimeEndsAndNotAfter() {
        val used = NOW - 120 * MINUTE
        val entries = listOf(entry("a", used))
        val set = settings("a" to on(4, 2))

        assertNotNull(MealButtonRules.hold(entries, set, NOW - 1))
        assertNull(MealButtonRules.hold(entries, set, NOW))
        assertNull(MealButtonRules.hold(entries, set, NOW + 60 * MINUTE))
    }

    @Test
    fun aButtonWithNoUseIsNotInForce() {
        assertNull(MealButtonRules.hold(listOf(entry("a", 0L)), settings("a" to on(4, 2)), NOW))
        // Also not at the start of time, where a use time of 0 is "less than the minutes ago".
        assertNull(MealButtonRules.hold(listOf(entry("a", 0L)), settings("a" to on(4, 2)), 10 * MINUTE))
    }

    @Test
    fun theButtonWithTheLatestUseCounts() {
        val entries = listOf(entry("small", NOW - 50 * MINUTE), entry("large", NOW - 5 * MINUTE), entry("medium", NOW - 20 * MINUTE))
        val set = settings("small" to on(-1, 0), "large" to on(4, 2), "medium" to on(1, 1))

        assertEquals("large", MealButtonRules.hold(entries, set, NOW)?.guid)
    }

    @Test
    fun aButtonThatIsSwitchedOffDoesNotHideAnOlderUse() {
        val entries = listOf(entry("on", NOW - 50 * MINUTE), entry("off", NOW - 5 * MINUTE))
        val set = settings("on" to on(2, 1), "off" to MealSteps(on = false, rise = 4, plateau = 4))

        assertEquals("on", MealButtonRules.hold(entries, set, NOW)?.guid)
    }

    @Test
    fun aUseBeforeTheEndByTheUserDoesNotCount() {
        val used = NOW - 30 * MINUTE
        val entries = listOf(entry("a", used))

        assertNull(MealButtonRules.hold(entries, settings("a" to on(4, 2), ignoreBefore = used), NOW))
        assertNull(MealButtonRules.hold(entries, settings("a" to on(4, 2), ignoreBefore = NOW - MINUTE), NOW))
        assertNotNull(MealButtonRules.hold(entries, settings("a" to on(4, 2), ignoreBefore = used - 1), NOW))
    }

    @Test
    fun aUseTimeFarAheadOfTheClockDoesNotCount() {
        val set = settings("a" to on(4, 2))

        assertNotNull(MealButtonRules.hold(listOf(entry("a", NOW + MealButtonRules.FUTURE_MARGIN_MILLIS)), set, NOW))
        assertNull(MealButtonRules.hold(listOf(entry("a", NOW + MealButtonRules.FUTURE_MARGIN_MILLIS + 1)), set, NOW))
        assertNull(MealButtonRules.hold(listOf(entry("a", NOW + 180 * MINUTE)), set, NOW))
    }

    @Test
    fun stepsOfAButtonThatAapsDoesNotHaveDoNotCount() {
        assertNull(MealButtonRules.hold(listOf(entry("other", NOW - MINUTE)), settings("gone" to on(4, 2)), NOW))
        assertNull(MealButtonRules.hold(emptyList(), settings("gone" to on(4, 2)), NOW))
    }

    @Test
    fun theTableLimitsStepsOutsideIt() {
        val hold = MealButtonRules.hold(listOf(entry("a", NOW - MINUTE)), settings("a" to on(9, -9)), NOW)

        assertEquals(AutoIsfEasy.MAX_STEP, hold?.rise)
        assertEquals(AutoIsfEasy.MIN_STEP, hold?.plateau)
    }

    @Test
    fun theRangeLimitsMinutesOutsideIt() {
        val used = NOW - MINUTE
        val entries = listOf(entry("a", used))

        assertEquals(used + MealButtonRules.MAX_MINUTES * MINUTE, MealButtonRules.hold(entries, settings("a" to on(1, 1), minutes = 100_000), NOW)?.until)
        assertEquals(used + MealButtonRules.MIN_MINUTES * MINUTE, MealButtonRules.hold(entries, settings("a" to on(1, 1), minutes = 0), NOW)?.until)
    }

    @Test
    fun futureUseIsTheLatestUseTimeTooFarAhead() {
        val set = settings("a" to on(1, 1), "b" to on(1, 1), "off" to MealSteps(on = false, rise = 0, plateau = 0))
        val entries = listOf(entry("a", NOW + 90 * MINUTE), entry("b", NOW + 180 * MINUTE), entry("off", NOW + 300 * MINUTE))

        assertEquals(NOW + 180 * MINUTE, MealButtonRules.futureUse(entries, set, NOW))
        assertNull(MealButtonRules.futureUse(listOf(entry("a", NOW + MealButtonRules.FUTURE_MARGIN_MILLIS)), set, NOW))
        assertNull(MealButtonRules.futureUse(listOf(entry("a", NOW - MINUTE)), set, NOW))
        // A use time that already does not count is not found again.
        assertNull(MealButtonRules.futureUse(entries, set.copy(ignoreBefore = NOW + 180 * MINUTE), NOW))
    }

    // ---------- the stored text ----------

    @Test
    fun theTextGivesTheSameSettingsBack() {
        val set = settings("a-1" to on(4, 2), "b-2" to MealSteps(on = false, rise = -3, plateau = 0), minutes = 90, ignoreBefore = 1_700_000_000_000L)

        assertEquals(set, MealButtonCodec.decode(MealButtonCodec.encode(set)))
    }

    @Test
    fun theTextOfTheDefaultsGivesTheDefaultsBack() {
        assertEquals(MealButtonSettings(), MealButtonCodec.decode(MealButtonCodec.encode(MealButtonSettings())))
    }

    @Test
    fun anEmptyTextGivesTheDefaults() {
        assertEquals(MealButtonSettings(), MealButtonCodec.decode(""))
    }

    @Test
    fun aTextOfAnotherVersionGivesTheDefaults() {
        assertEquals(MealButtonSettings(), MealButtonCodec.decode("2\n90;0\na;1;4;2"))
        assertEquals(MealButtonSettings(), MealButtonCodec.decode("{\"minutes\":90}"))
    }

    @Test
    fun aBrokenLineIsDroppedAndTheOtherLinesStay() {
        val text = listOf("1", "90;5", "a;1;4;2", "b;1;four;2", "c;2;1;1", "d;1;1", ";1;1;1", "e;0;-2;3;9", "f;0;-2;3").joinToString("\n")

        val decoded = MealButtonCodec.decode(text)

        assertEquals(90, decoded.minutes)
        assertEquals(5L, decoded.ignoreBefore)
        assertEquals(mapOf("a" to on(4, 2), "f" to MealSteps(on = false, rise = -2, plateau = 3)), decoded.steps)
    }

    @Test
    fun aBrokenHeadGivesTheDefaultsForItAndKeepsTheButtons() {
        val decoded = MealButtonCodec.decode("1\nlong;soon\na;1;4;2")

        assertEquals(MealButtonRules.DEFAULT_MINUTES, decoded.minutes)
        assertEquals(0L, decoded.ignoreBefore)
        assertEquals(mapOf("a" to on(4, 2)), decoded.steps)
    }

    @Test
    fun valuesOutsideTheirRangeAreLimitedAtTheRead() {
        val decoded = MealButtonCodec.decode("1\n5;-7\na;1;9;-9")

        assertEquals(MealButtonRules.MIN_MINUTES, decoded.minutes)
        assertEquals(0L, decoded.ignoreBefore)
        assertEquals(on(AutoIsfEasy.MAX_STEP, AutoIsfEasy.MIN_STEP), decoded.steps["a"])
    }

    @Test
    fun anIdWithASignOfTheFormatIsNotStored() {
        val set = settings("good" to on(1, 1), "bad;id" to on(2, 2), "bad\nid" to on(3, 3), "" to on(4, 4))

        assertEquals(mapOf("good" to on(1, 1)), MealButtonCodec.decode(MealButtonCodec.encode(set)).steps)
    }

    // ---------- the class ----------

    @Test
    fun theClassReadsTheSettingsAndTheButtonsFromTheStore() {
        val store = FakeStore(list = listOf(entry("a", NOW - MINUTE)), text = MealButtonCodec.encode(settings("a" to on(4, 2), minutes = 60)))
        val mealButtons = MealButtons(store)

        assertEquals(60, mealButtons.settings().minutes)
        assertEquals(listOf(entry("a", NOW - MINUTE)), mealButtons.entries())
        assertEquals("a", mealButtons.hold()?.guid)
    }

    @Test
    fun anEmptyStoreHasNoButtonInForce() {
        assertNull(MealButtons(FakeStore()).hold())
    }

    @Test
    fun endNowEndsTheButtonInForce() {
        val store = FakeStore(list = listOf(entry("a", NOW - 10 * MINUTE)), text = MealButtonCodec.encode(settings("a" to on(4, 2))))
        val mealButtons = MealButtons(store)

        mealButtons.endNow()

        assertNull(mealButtons.hold())
        assertEquals(1, store.writes)
        // The steps of the button stay as they are.
        assertEquals(on(4, 2), mealButtons.settings().steps["a"])
    }

    @Test
    fun endNowWritesNothingWhenNoButtonIsInForce() {
        val store = FakeStore(list = listOf(entry("a", NOW - 200 * MINUTE)), text = MealButtonCodec.encode(settings("a" to on(4, 2))))

        MealButtons(store).endNow()

        assertEquals(0, store.writes)
    }

    @Test
    fun aNewUseAfterTheEndCountsAgain() {
        val store = FakeStore(list = listOf(entry("a", NOW - 10 * MINUTE)), text = MealButtonCodec.encode(settings("a" to on(4, 2))))
        val mealButtons = MealButtons(store)
        mealButtons.endNow()

        store.time = NOW + 30 * MINUTE
        store.list = listOf(entry("a", NOW + 30 * MINUTE))

        assertEquals("a", mealButtons.hold()?.guid)
    }

    @Test
    fun endNowAlsoEndsAUseALittleAheadOfTheClock() {
        val store = FakeStore(list = listOf(entry("a", NOW + 30_000L)), text = MealButtonCodec.encode(settings("a" to on(4, 2))))
        val mealButtons = MealButtons(store)
        assertNotNull(mealButtons.hold())

        mealButtons.endNow()

        assertNull(mealButtons.hold())
        store.time = NOW + 31_000L
        assertNull(mealButtons.hold())
    }

    @Test
    fun withoutTheCheckAUseTimeAheadOfTheClockComesIntoForceLater() {
        val store = FakeStore(list = listOf(entry("a", NOW + 180 * MINUTE)), text = MealButtonCodec.encode(settings("a" to on(4, 2))))
        val mealButtons = MealButtons(store)
        assertNull(mealButtons.hold())

        store.time = NOW + 181 * MINUTE

        assertNotNull(mealButtons.hold())
    }

    @Test
    fun dropFutureUseMakesSureThatAUseTimeAheadOfTheClockNeverCounts() {
        val store = FakeStore(list = listOf(entry("a", NOW + 180 * MINUTE)), text = MealButtonCodec.encode(settings("a" to on(4, 2))))
        val mealButtons = MealButtons(store)

        mealButtons.dropFutureUse()

        assertEquals(1, store.writes)
        assertNull(mealButtons.hold())
        store.time = NOW + 181 * MINUTE
        assertNull(mealButtons.hold())
        // A use after the clock got to that time counts again.
        store.time = NOW + 200 * MINUTE
        store.list = listOf(entry("a", NOW + 200 * MINUTE))
        assertNotNull(mealButtons.hold())
    }

    @Test
    fun dropFutureUseWritesNothingWhenNoUseTimeIsAhead() {
        val store = FakeStore(list = listOf(entry("a", NOW - 10 * MINUTE)), text = MealButtonCodec.encode(settings("a" to on(4, 2))))
        val mealButtons = MealButtons(store)

        mealButtons.dropFutureUse()

        assertEquals(0, store.writes)
        assertNotNull(mealButtons.hold())
    }

    @Test
    fun setMinutesLimitsTheValueAndKeepsTheSteps() {
        val store = FakeStore(text = MealButtonCodec.encode(settings("a" to on(4, 2))))
        val mealButtons = MealButtons(store)

        mealButtons.setMinutes(1_000)
        assertEquals(MealButtonRules.MAX_MINUTES, mealButtons.settings().minutes)
        mealButtons.setMinutes(1)
        assertEquals(MealButtonRules.MIN_MINUTES, mealButtons.settings().minutes)
        mealButtons.setMinutes(90)
        assertEquals(90, mealButtons.settings().minutes)

        assertEquals(on(4, 2), mealButtons.settings().steps["a"])
    }

    @Test
    fun setStepsStoresTheStepsOfOneButtonAndLimitsThem() {
        val store = FakeStore(text = MealButtonCodec.encode(settings("a" to on(4, 2))))
        val mealButtons = MealButtons(store)

        mealButtons.setSteps("b", MealSteps(on = true, rise = 9, plateau = -9))
        mealButtons.setSteps("a", MealSteps(on = false, rise = 4, plateau = 2))

        assertEquals(
            mapOf("a" to MealSteps(on = false, rise = 4, plateau = 2), "b" to on(AutoIsfEasy.MAX_STEP, AutoIsfEasy.MIN_STEP)),
            mealButtons.settings().steps
        )
    }

    @Test
    fun aSettingThatDoesNotChangeIsNotWritten() {
        val store = FakeStore(text = MealButtonCodec.encode(settings("a" to on(4, 2), minutes = 90)))
        val mealButtons = MealButtons(store)

        mealButtons.setMinutes(90)
        mealButtons.setSteps("a", on(4, 2))

        assertEquals(0, store.writes)
    }

    @Test
    fun newStepsOfTheButtonInForceApplyAtOnce() {
        val store = FakeStore(list = listOf(entry("a", NOW - 10 * MINUTE)), text = MealButtonCodec.encode(settings("a" to on(4, 2))))
        val mealButtons = MealButtons(store)

        mealButtons.setSteps("a", on(1, -1))
        assertEquals(1, mealButtons.hold()?.rise)
        assertEquals(-1, mealButtons.hold()?.plateau)

        mealButtons.setSteps("a", MealSteps(on = false, rise = 1, plateau = -1))
        assertNull(mealButtons.hold())
    }

    // ---------- the Insulin dialog ----------

    /** Answers with [time], counts the calls and keeps the last "from". With [fails] it throws. */
    private class FakeInsulinDialog(var time: Long? = null, var fails: Boolean = false) : InsulinDialogBoluses {

        var calls = 0
        var lastFrom = 0L

        override suspend fun latest(from: Long): Long? {
            calls++
            lastFrom = from
            if (fails) throw IllegalStateException("no database")
            return time
        }
    }

    /** The text of the settings with the Insulin dialog switched on, and with [others]. */
    private fun insulinDialogOn(rise: Int, plateau: Int, vararg others: Pair<String, MealSteps>) =
        MealButtonCodec.encode(settings(MealButtons.INSULIN_DIALOG_ID to on(rise, plateau), *others))

    @Test
    fun withoutTheInsulinDialogTheListHasOnlyTheQuickWizardButtons() {
        val mealButtons = MealButtons(FakeStore(list = listOf(entry("a", 0L))))

        assertEquals(listOf("a"), mealButtons.entries().map { it.guid })
    }

    @Test
    fun theInsulinDialogIsTheFirstLineAlsoWithNoQuickWizardButton() {
        val alone = MealButtons(FakeStore(), FakeInsulinDialog())
        val withButton = MealButtons(FakeStore(list = listOf(entry("a", 0L))), FakeInsulinDialog())

        assertEquals(listOf(MealButtons.INSULIN_DIALOG_ID), alone.entries().map { it.guid })
        assertEquals(listOf(MealButtons.INSULIN_DIALOG_ID, "a"), withButton.entries().map { it.guid })
        assertEquals(listOf(true, false), withButton.entries().map { it.insulinDialog })
        assertEquals(0L, alone.entries().first().lastUsed)
    }

    @Test
    fun aBolusFromTheInsulinDialogIsInForceAfterARefresh() = runTest {
        val used = NOW - 10 * MINUTE
        val mealButtons = MealButtons(FakeStore(text = insulinDialogOn(3, 1)), FakeInsulinDialog(time = used))

        // The time of the bolus is in the database. Before the read the class does not know it.
        assertNull(mealButtons.hold())

        assertTrue(mealButtons.refresh())

        assertEquals(
            MealHold(guid = MealButtons.INSULIN_DIALOG_ID, name = "", rise = 3, plateau = 1, since = used, until = used + 120 * MINUTE, insulinDialog = true),
            mealButtons.hold()
        )
    }

    @Test
    fun theInsulinDialogThatIsSwitchedOffSetsNoSteps() = runTest {
        val off = MealButtonCodec.encode(settings(MealButtons.INSULIN_DIALOG_ID to MealSteps(on = false, rise = 3, plateau = 1)))
        val switchedOff = MealButtons(FakeStore(text = off), FakeInsulinDialog(time = NOW - 10 * MINUTE))
        val neverSet = MealButtons(FakeStore(), FakeInsulinDialog(time = NOW - 10 * MINUTE))

        switchedOff.refresh()
        neverSet.refresh()

        assertNull(switchedOff.hold())
        assertNull(neverSet.hold())
    }

    @Test
    fun aBolusFromTheInsulinDialogEndsWithTheSetTime() = runTest {
        val store = FakeStore(text = insulinDialogOn(3, 1))
        val mealButtons = MealButtons(store, FakeInsulinDialog(time = NOW - 120 * MINUTE))
        mealButtons.refresh()

        store.time = NOW - 1
        assertNotNull(mealButtons.hold())
        store.time = NOW
        assertNull(mealButtons.hold())
    }

    @Test
    fun theLatestUseCountsBetweenTheInsulinDialogAndAQuickWizardButton() = runTest {
        val store = FakeStore(list = listOf(entry("a", NOW - 30 * MINUTE)), text = insulinDialogOn(3, 1, "a" to on(4, 2)))
        val mealButtons = MealButtons(store, FakeInsulinDialog(time = NOW - 10 * MINUTE))
        mealButtons.refresh()

        // The bolus from the dialog is the later one.
        assertEquals(MealButtons.INSULIN_DIALOG_ID, mealButtons.hold()?.guid)
        assertEquals(3, mealButtons.hold()?.rise)

        // Then the user uses the QuickWizard button.
        store.list = listOf(entry("a", NOW - 5 * MINUTE))
        assertEquals("a", mealButtons.hold()?.guid)
        assertEquals(4, mealButtons.hold()?.rise)
    }

    @Test
    fun endNowEndsABolusFromTheInsulinDialogAndALaterBolusCountsAgain() = runTest {
        val store = FakeStore(text = insulinDialogOn(3, 1))
        val dialog = FakeInsulinDialog(time = NOW - 10 * MINUTE)
        val mealButtons = MealButtons(store, dialog)
        mealButtons.refresh()

        mealButtons.endNow()
        assertNull(mealButtons.hold())
        // The same bolus stays ended after the next read.
        mealButtons.refresh()
        assertNull(mealButtons.hold())

        store.time = NOW + 20 * MINUTE
        dialog.time = NOW + 15 * MINUTE
        mealButtons.refresh()
        assertEquals(NOW + 15 * MINUTE, mealButtons.hold()?.since)
    }

    @Test
    fun refreshAsksOnlyForTheTimeThatCanStillCount() = runTest {
        val dialog = FakeInsulinDialog()
        val mealButtons = MealButtons(FakeStore(), dialog)

        mealButtons.refresh()

        assertEquals(1, dialog.calls)
        assertEquals(NOW - MealButtonRules.MAX_MINUTES * MINUTE, dialog.lastFrom)
    }

    @Test
    fun whenNoBolusIsLeftInTheTimeTheOldOneIsForgotten() = runTest {
        val dialog = FakeInsulinDialog(time = NOW - 10 * MINUTE)
        val mealButtons = MealButtons(FakeStore(text = insulinDialogOn(3, 1)), dialog)
        mealButtons.refresh()
        assertNotNull(mealButtons.hold())

        // The database has no such bolus any more.
        dialog.time = null
        assertTrue(mealButtons.refresh())

        assertNull(mealButtons.hold())
        assertEquals(0L, mealButtons.entries().first().lastUsed)
    }

    @Test
    fun aReadThatFailsKeepsTheLastKnownBolusAndSaysSo() = runTest {
        val dialog = FakeInsulinDialog(time = NOW - 10 * MINUTE)
        val mealButtons = MealButtons(FakeStore(text = insulinDialogOn(3, 1)), dialog)
        mealButtons.refresh()

        dialog.fails = true
        assertFalse(mealButtons.refresh())

        assertEquals(NOW - 10 * MINUTE, mealButtons.hold()?.since)
    }

    @Test
    fun aReadThatFailsAtTheStartLeavesNoButtonInForce() = runTest {
        val mealButtons = MealButtons(FakeStore(text = insulinDialogOn(3, 1)), FakeInsulinDialog(time = NOW - 10 * MINUTE, fails = true))

        assertFalse(mealButtons.refresh())

        assertNull(mealButtons.hold())
    }

    @Test
    fun refreshWithoutTheInsulinDialogDoesNothing() = runTest {
        assertTrue(MealButtons(FakeStore()).refresh())
    }

    @Test
    fun dropFutureUseAlsoCoversABolusTimeAheadOfTheClock() = runTest {
        val store = FakeStore(text = insulinDialogOn(3, 1))
        val mealButtons = MealButtons(store, FakeInsulinDialog(time = NOW + 60 * MINUTE))
        mealButtons.refresh()
        assertNull(mealButtons.hold())

        mealButtons.dropFutureUse()

        // The clock gets to that time. The bolus must not come into force then.
        store.time = NOW + 61 * MINUTE
        assertNull(mealButtons.hold())
    }

    @Test
    fun theStepsOfTheInsulinDialogAreStoredLikeTheStepsOfAButton() {
        val store = FakeStore()

        MealButtons(store, FakeInsulinDialog()).setSteps(MealButtons.INSULIN_DIALOG_ID, on(2, -1))

        assertEquals(on(2, -1), MealButtonCodec.decode(store.text).steps[MealButtons.INSULIN_DIALOG_ID])
        assertEquals(on(2, -1), MealButtons(store, FakeInsulinDialog()).settings().steps[MealButtons.INSULIN_DIALOG_ID])
    }

    private companion object {

        const val MINUTE = 60_000L

        /** A fixed time far from 0, so that "the minutes ago" never goes below 0. */
        const val NOW = 1_800_000_000_000L
    }
}
