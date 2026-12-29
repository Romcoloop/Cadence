package app.aaps.plugins.aps.openAPSAutoISF.steps

import app.aaps.core.keys.IntKey
import app.aaps.core.keys.KeysStringsValues
import app.aaps.core.keys.interfaces.TextRef
import app.aaps.plugins.aps.openAPSAutoISF.steps.ActivityAfterglow.Level
import app.aaps.plugins.aps.openAPSAutoISF.steps.ActivityAfterglow.Limits
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The short form of the step settings: one switch for three rules, and a sensitivity in place of the
 * five step limits of the sport guard.
 */
class StepLevelsTest {

    private val all = listOf(StepLevels.LOW, StepLevels.MEDIUM, StepLevels.HIGH)

    private fun w(s5: Int = 0, s10: Int = 0, s15: Int = 0, s30: Int = 0, s60: Int = 0, s180: Int = 0) =
        StepWindows(s5, s10, s15, s30, s60, s180, timestamp = 0L)

    /** The five numbers of [limits], in a fixed order. */
    private fun numbers(limits: Limits) = listOf(limits.mild60, limits.guard30, limits.guard60, limits.long60, limits.long180)

    @Test
    fun `the sensitivities are the values of the settings key`() {
        assertEquals(IntKey.ApsAutoIsfStepsLevel.min, StepLevels.LOW)
        assertEquals(IntKey.ApsAutoIsfStepsLevel.max, StepLevels.HIGH)
        assertEquals(IntKey.ApsAutoIsfStepsLevel.defaultValue, StepLevels.MEDIUM)
        assertEquals(all, IntKey.ApsAutoIsfStepsLevel.entries.keys.toList())
    }

    @Test
    fun `the label of each sensitivity shows the 30 minute limit that the loop uses`() {
        // The user picks from these labels. A number changed in the table and not in the label would
        // show a limit that the loop does not use.
        for (level in all) {
            val label = IntKey.ApsAutoIsfStepsLevel.entries.getValue(level)
            assertTrue(label is TextRef.Named, "the label of sensitivity $level must be a named string")
            val text = assertNotNull(KeysStringsValues.textOf(label.name, null), "no English text for ${label.name}")
            val limit = StepLevels.limits(level).guard30
            assertTrue(text.contains(limit.toString()), "'$text' must show $limit, the 30 minute limit of sensitivity $level")
        }
    }

    @Test
    fun `medium has the defaults of the five step limits`() {
        assertEquals(Limits.DEFAULT, StepLevels.limits(StepLevels.MEDIUM))
    }

    @Test
    fun `the step limits of the three sensitivities`() {
        // Written out once more, so that a changed number in the table is a choice and not a slip.
        assertEquals(Limits(mild60 = 3500, guard30 = 3000, guard60 = 6000, long60 = 9000, long180 = 10000), StepLevels.limits(StepLevels.LOW))
        assertEquals(Limits(mild60 = 2500, guard30 = 2000, guard60 = 4000, long60 = 6000, long180 = 7000), StepLevels.limits(StepLevels.MEDIUM))
        assertEquals(Limits(mild60 = 1800, guard30 = 1400, guard60 = 2800, long60 = 4200, long180 = 5000), StepLevels.limits(StepLevels.HIGH))
    }

    @Test
    fun `a higher sensitivity needs fewer steps for every limit`() {
        val low = numbers(StepLevels.limits(StepLevels.LOW))
        val medium = numbers(StepLevels.limits(StepLevels.MEDIUM))
        val high = numbers(StepLevels.limits(StepLevels.HIGH))
        for (i in low.indices) {
            assertTrue(low[i] > medium[i], "limit $i: low ${low[i]} must be above medium ${medium[i]}")
            assertTrue(medium[i] > high[i], "limit $i: medium ${medium[i]} must be above high ${high[i]}")
        }
    }

    @Test
    fun `every limit is inside the range of its settings key`() {
        for (level in all) {
            val l = StepLevels.limits(level)
            assertTrue(l.mild60 in IntKey.ApsAutoIsfStepsMildSteps60.min..IntKey.ApsAutoIsfStepsMildSteps60.max, "mild60 of $level")
            assertTrue(l.guard30 in IntKey.ApsAutoIsfStepsGuardSteps30.min..IntKey.ApsAutoIsfStepsGuardSteps30.max, "guard30 of $level")
            assertTrue(l.guard60 in IntKey.ApsAutoIsfStepsGuardSteps60.min..IntKey.ApsAutoIsfStepsGuardSteps60.max, "guard60 of $level")
            assertTrue(l.long60 in IntKey.ApsAutoIsfStepsLongSteps60.min..IntKey.ApsAutoIsfStepsLongSteps60.max, "long60 of $level")
            assertTrue(l.long180 in IntKey.ApsAutoIsfStepsLongSteps180.min..IntKey.ApsAutoIsfStepsLongSteps180.max, "long180 of $level")
        }
    }

    @Test
    fun `the levels of the sport guard stay in order at every sensitivity`() {
        for (level in all) {
            val l = StepLevels.limits(level)
            // In 60 minutes: mild before guard before long.
            assertTrue(l.mild60 < l.guard60 && l.guard60 < l.long60, "60 minute limits of $level")
            // The same level needs more steps in the longer time.
            assertTrue(l.guard30 < l.guard60, "guard limits of $level")
            assertTrue(l.long60 < l.long180, "long limits of $level")
        }
    }

    @Test
    fun `a number that is not a sensitivity gives medium`() {
        assertEquals(Limits.DEFAULT, StepLevels.limits(-1))
        assertEquals(Limits.DEFAULT, StepLevels.limits(3))
        assertEquals("medium", StepLevels.name(7))
    }

    @Test
    fun `the same walk starts the guard sooner with a higher sensitivity`() {
        // 1500 steps in the last 30 minutes, about 15 minutes of brisk walking.
        val shortWalk = w(s30 = 1500, s60 = 1500, s180 = 1500)
        assertEquals(Level.GUARD, ActivityAfterglow.classify(shortWalk, StepLevels.limits(StepLevels.HIGH)))
        assertEquals(Level.NONE, ActivityAfterglow.classify(shortWalk, StepLevels.limits(StepLevels.MEDIUM)))
        assertEquals(Level.NONE, ActivityAfterglow.classify(shortWalk, StepLevels.limits(StepLevels.LOW)))

        // 2500 steps in the last 30 minutes.
        val walk = w(s30 = 2500, s60 = 2500, s180 = 2500)
        assertEquals(Level.GUARD, ActivityAfterglow.classify(walk, StepLevels.limits(StepLevels.HIGH)))
        assertEquals(Level.GUARD, ActivityAfterglow.classify(walk, StepLevels.limits(StepLevels.MEDIUM)))
        assertEquals(Level.NONE, ActivityAfterglow.classify(walk, StepLevels.limits(StepLevels.LOW)))

        // 6500 steps in the last hour: long with high and medium, guard with low.
        val longWalk = w(s30 = 3300, s60 = 6500, s180 = 6500)
        assertEquals(Level.LONG, ActivityAfterglow.classify(longWalk, StepLevels.limits(StepLevels.HIGH)))
        assertEquals(Level.LONG, ActivityAfterglow.classify(longWalk, StepLevels.limits(StepLevels.MEDIUM)))
        assertEquals(Level.GUARD, ActivityAfterglow.classify(longWalk, StepLevels.limits(StepLevels.LOW)))
    }

    @Test
    fun `the fast start is the same at every sensitivity`() {
        val burst = w(s5 = 400, s10 = 800)
        for (level in all) assertEquals(Level.GUARD, ActivityAfterglow.classify(burst, StepLevels.limits(level)), "sensitivity $level")
    }

    @Test
    fun `the one switch turns the three rules on together`() {
        val on = StepLevels.shortForm(protection = true, level = StepLevels.HIGH)
        assertTrue(on.sportGuard)
        assertTrue(on.smbInterval)
        assertTrue(on.effort)
        assertTrue(on.anyOn)
        assertEquals(StepLevels.limits(StepLevels.HIGH), on.limits)
        assertEquals("activity protection high", on.label)
    }

    @Test
    fun `with the one switch off no rule is on and the log has no label`() {
        for (level in all) {
            val off = StepLevels.shortForm(protection = false, level = level)
            assertFalse(off.sportGuard)
            assertFalse(off.smbInterval)
            assertFalse(off.effort)
            assertFalse(off.anyOn)
            assertEquals("", off.label)
        }
    }
}
