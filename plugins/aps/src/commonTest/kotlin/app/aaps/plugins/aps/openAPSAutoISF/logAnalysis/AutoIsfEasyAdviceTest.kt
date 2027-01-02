package app.aaps.plugins.aps.openAPSAutoISF.logAnalysis

import app.aaps.core.keys.IntKey
import app.aaps.plugins.aps.openAPSAutoISF.AutoIsfEasy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AutoIsfEasyAdviceTest {

    private fun lessAccel() = AutoIsfSuggestion(AutoIsfParam.BgAccelWeight, 0.15, 0.12, AutoIsfSuggestionReason.LowsAfterAcceDrivenSmb, 3, 4)
    private fun lessHighBg() = AutoIsfSuggestion(AutoIsfParam.HighBgWeight, 0.40, 0.32, AutoIsfSuggestionReason.LowsAfterBgDrivenSmb, 2, 4)
    private fun moreHighBg() = AutoIsfSuggestion(AutoIsfParam.HighBgWeight, 0.40, 0.44, AutoIsfSuggestionReason.HighsWithWeakBgIsf, 20, 30)

    @Test
    fun lowsAfterAFastRiseMoveRiseOneStepToTheLeft() {
        val steps = AutoIsfEasyAdvice.steps(listOf(lessAccel()), riseStep = 1, plateauStep = 0)
        assertEquals(1, steps.size)
        val step = steps.single()
        assertEquals(AutoIsfEasySlider.Rise, step.slider)
        assertEquals(1, step.from)
        assertEquals(0, step.to)
        assertEquals(AutoIsfSuggestionReason.LowsAfterAcceDrivenSmb, step.reason)
        assertEquals(3, step.events)
        assertEquals(4, step.ofEvents)
    }

    @Test
    fun lowsAtHighGlucoseMovePlateauOneStepToTheLeft() {
        val step = AutoIsfEasyAdvice.steps(listOf(lessHighBg()), riseStep = 0, plateauStep = -2).single()
        assertEquals(AutoIsfEasySlider.Plateau, step.slider)
        assertEquals(-2, step.from)
        assertEquals(-3, step.to)
    }

    @Test
    fun highsWithoutLowsMovePlateauOneStepToTheRight() {
        val step = AutoIsfEasyAdvice.steps(listOf(moreHighBg()), riseStep = 0, plateauStep = 0).single()
        assertEquals(AutoIsfEasySlider.Plateau, step.slider)
        assertEquals(0, step.from)
        assertEquals(1, step.to)
    }

    @Test
    fun itIsAlwaysOneStepHoweverBigTheChangeOfTheValue() {
        val halved = AutoIsfSuggestion(AutoIsfParam.BgAccelWeight, 0.30, 0.05, AutoIsfSuggestionReason.LowsAfterAcceDrivenSmb, 4, 4)
        assertEquals(2, AutoIsfEasyAdvice.steps(listOf(halved), riseStep = 3, plateauStep = 0).single().to)
    }

    @Test
    fun bothSlidersCanMoveAtOnce() {
        val steps = AutoIsfEasyAdvice.steps(listOf(lessAccel(), lessHighBg()), riseStep = 0, plateauStep = 0)
        assertEquals(listOf(AutoIsfEasySlider.Rise, AutoIsfEasySlider.Plateau), steps.map { it.slider })
        assertEquals(listOf(-1, -1), steps.map { it.to })
    }

    @Test
    fun aSliderAtItsEndDoesNotMoveFurther() {
        assertTrue(AutoIsfEasyAdvice.steps(listOf(lessAccel()), riseStep = AutoIsfEasy.MIN_STEP, plateauStep = 0).isEmpty())
        assertTrue(AutoIsfEasyAdvice.steps(listOf(moreHighBg()), riseStep = 0, plateauStep = AutoIsfEasy.MAX_STEP).isEmpty())
        // the other side of the same end is free
        assertEquals(3, AutoIsfEasyAdvice.steps(listOf(lessHighBg()), riseStep = 0, plateauStep = AutoIsfEasy.MAX_STEP).single().to)
    }

    @Test
    fun aLimitOrAnSmbValueGivesNoStep() {
        // "Rise" moves these three too, but the analysis follows only the weight of each slider
        val others = listOf(
            AutoIsfSuggestion(AutoIsfParam.AutoIsfMax, 1.4, 1.3, AutoIsfSuggestionReason.LowsAfterMaxLimitedSmb, 3, 4),
            AutoIsfSuggestion(AutoIsfParam.SmbRatioMax, 0.8, 0.7, AutoIsfSuggestionReason.LowsAfterMaxRatioSmb, 3, 4),
            AutoIsfSuggestion(AutoIsfParam.SmbRangeExtension, 2.0, 1.0, AutoIsfSuggestionReason.LowsAfterMaxBolusSmb, 3, 4)
        )
        assertTrue(AutoIsfEasyAdvice.steps(others, riseStep = 0, plateauStep = 0).isEmpty())
        assertTrue(AutoIsfEasyAdvice.steps(emptyList(), riseStep = 0, plateauStep = 0).isEmpty())
    }

    @Test
    fun aStepOutsideTheSliderCountsAsItsEnd() {
        val step = AutoIsfEasyAdvice.steps(listOf(lessAccel()), riseStep = 9, plateauStep = 0).single()
        assertEquals(AutoIsfEasy.MAX_STEP, step.from)
        assertEquals(AutoIsfEasy.MAX_STEP - 1, step.to)
    }

    @Test
    fun eachSliderStandsForTheValueItsStepsChange() {
        // one step of the slider must change the value the suggestion was about, in the same direction
        AutoIsfEasySlider.entries.forEach { slider ->
            val values = (AutoIsfEasy.MIN_STEP..AutoIsfEasy.MAX_STEP).map { step ->
                when (slider) {
                    AutoIsfEasySlider.Rise    -> AutoIsfEasy.double(slider.param.key, step, 0)
                    AutoIsfEasySlider.Plateau -> AutoIsfEasy.double(slider.param.key, 0, step)
                }!!
            }
            assertTrue(values.zipWithNext().all { (a, b) -> b > a }, "${slider.name}: $values")
        }
        assertEquals(IntKey.ApsAutoIsfEasyRise, AutoIsfEasySlider.Rise.key)
        assertEquals(IntKey.ApsAutoIsfEasyPlateau, AutoIsfEasySlider.Plateau.key)
    }
}
