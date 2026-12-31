package app.aaps.plugins.aps.openAPSAutoISF

import app.aaps.core.keys.DoubleKey
import app.aaps.core.keys.IntKey
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AutoIsfEasyTest {

    private val steps = AutoIsfEasy.MIN_STEP..AutoIsfEasy.MAX_STEP

    @Test
    fun everyNumberOfTheLoopHasAValueAtEveryStep() {
        for (rise in steps) for (plateau in steps) {
            AutoIsfValues.DOUBLE_KEYS.forEach { key ->
                assertNotNull(AutoIsfEasy.double(key, rise, plateau), "${key.key} at rise $rise, plateau $plateau")
            }
        }
        AutoIsfValues.INT_KEYS.forEach { key -> assertNotNull(AutoIsfEasy.int(key), key.key) }
    }

    @Test
    fun theTableHasNoOtherKeysAndNoKeyTwice() {
        val tableKeys = AutoIsfEasy.rise.keys.toList() + AutoIsfEasy.plateau.keys.toList() + AutoIsfEasy.fixedDoubles.keys.toList()
        assertEquals(tableKeys.size, tableKeys.toSet().size, "a key is in two parts of the table")
        assertEquals(AutoIsfValues.DOUBLE_KEYS.toSet(), tableKeys.toSet())
        assertEquals(AutoIsfValues.INT_KEYS.toSet(), AutoIsfEasy.fixedInts.keys)
    }

    @Test
    fun aKeyThatIsNotAnAutoIsfNumberIsNotInTheTable() {
        assertNull(AutoIsfEasy.double(DoubleKey.ApsMaxBasal, 0, 0))
        assertNull(AutoIsfEasy.int(IntKey.ApsMaxSmbFrequency))
    }

    @Test
    fun everySliderHasNineSteps() {
        (AutoIsfEasy.rise.values + AutoIsfEasy.plateau.values).forEach { assertEquals(9, it.size) }
    }

    @Test
    fun everyValueIsInsideTheLimitsOfItsSetting() {
        for (rise in steps) for (plateau in steps) {
            AutoIsfValues.DOUBLE_KEYS.forEach { key ->
                val value = assertNotNull(AutoIsfEasy.double(key, rise, plateau))
                assertTrue(value >= key.min && value <= key.max, "${key.key} = $value is outside ${key.min}..${key.max}")
            }
        }
        AutoIsfValues.INT_KEYS.forEach { key ->
            val value = assertNotNull(AutoIsfEasy.int(key))
            assertTrue(value >= key.min && value <= key.max, "${key.key} = $value is outside ${key.min}..${key.max}")
        }
    }

    @Test
    fun aHarderStepNeverGivesLess() {
        (AutoIsfEasy.rise + AutoIsfEasy.plateau).forEach { (key, values) ->
            assertTrue(values.zipWithNext().all { (a, b) -> b >= a }, "${key.key}: $values")
        }
    }

    @Test
    fun noSliderMovesTheBrake() {
        for (rise in steps) for (plateau in steps) {
            assertEquals(0.10, AutoIsfEasy.double(DoubleKey.ApsAutoIsfBgBrakeWeight, rise, plateau))
        }
    }

    @Test
    fun stepMinusFourOfRiseHasTheSmbPartOfPlainAaps() {
        // half of the insulin needed, also far above target ...
        assertEquals(
            AutoIsfEasy.double(DoubleKey.ApsAutoIsfSmbDeliveryRatioMin, -4, 0),
            AutoIsfEasy.double(DoubleKey.ApsAutoIsfSmbDeliveryRatioMax, -4, 0)
        )
        assertEquals(0.5, AutoIsfEasy.double(DoubleKey.ApsAutoIsfSmbDeliveryRatioMax, -4, 0))
        // ... and one SMB of at most the minutes of basal that are set in AAPS
        assertEquals(1.0, AutoIsfEasy.double(DoubleKey.ApsAutoIsfSmbMaxRangeExtension, -4, 0))
    }

    @Test
    fun theUpperSmbShareIsNeverBelowTheShareAtTarget() {
        for (rise in steps) {
            val atTarget = assertNotNull(AutoIsfEasy.double(DoubleKey.ApsAutoIsfSmbDeliveryRatioMin, rise, 0))
            val above = assertNotNull(AutoIsfEasy.double(DoubleKey.ApsAutoIsfSmbDeliveryRatioMax, rise, 0))
            assertTrue(above >= atTarget, "rise $rise: $above is below $atTarget")
        }
    }

    @Test
    fun eachSliderMovesOnlyItsOwnValues() {
        // "Rise" does not touch the plateau values
        AutoIsfEasy.plateau.keys.forEach { key ->
            assertEquals(AutoIsfEasy.double(key, -4, 1), AutoIsfEasy.double(key, 4, 1), key.key)
        }
        // "Plateau" does not touch the rise values
        AutoIsfEasy.rise.keys.forEach { key ->
            assertEquals(AutoIsfEasy.double(key, 2, -4), AutoIsfEasy.double(key, 2, 4), key.key)
        }
        // no slider touches a fixed value
        AutoIsfEasy.fixedDoubles.keys.forEach { key ->
            assertEquals(AutoIsfEasy.double(key, -4, -4), AutoIsfEasy.double(key, 4, 4), key.key)
        }
    }

    @Test
    fun aStepOutsideTheSliderCountsAsItsEnd() {
        assertEquals(AutoIsfEasy.double(DoubleKey.ApsAutoIsfBgAccelWeight, 4, 0), AutoIsfEasy.double(DoubleKey.ApsAutoIsfBgAccelWeight, 99, 0))
        assertEquals(AutoIsfEasy.double(DoubleKey.ApsAutoIsfHighBgWeight, 0, -4), AutoIsfEasy.double(DoubleKey.ApsAutoIsfHighBgWeight, 0, -99))
    }

    @Test
    fun theAgreedNumbers() {
        // the ends and the middle of both sliders
        assertEquals(0.05, AutoIsfEasy.double(DoubleKey.ApsAutoIsfBgAccelWeight, -4, 0))
        assertEquals(0.15, AutoIsfEasy.double(DoubleKey.ApsAutoIsfBgAccelWeight, 0, 0))
        assertEquals(0.31, AutoIsfEasy.double(DoubleKey.ApsAutoIsfBgAccelWeight, 3, 0))
        assertEquals(0.40, AutoIsfEasy.double(DoubleKey.ApsAutoIsfBgAccelWeight, 4, 0))
        assertEquals(0.010, AutoIsfEasy.double(DoubleKey.ApsAutoIsfPpWeight, -4, 0))
        assertEquals(0.030, AutoIsfEasy.double(DoubleKey.ApsAutoIsfPpWeight, 0, 0))
        assertEquals(0.090, AutoIsfEasy.double(DoubleKey.ApsAutoIsfPpWeight, 4, 0))
        assertEquals(0.20, AutoIsfEasy.double(DoubleKey.ApsAutoIsfHighBgWeight, 0, -4))
        assertEquals(0.40, AutoIsfEasy.double(DoubleKey.ApsAutoIsfHighBgWeight, 0, 0))
        assertEquals(0.60, AutoIsfEasy.double(DoubleKey.ApsAutoIsfHighBgWeight, 0, 2))
        assertEquals(0.80, AutoIsfEasy.double(DoubleKey.ApsAutoIsfHighBgWeight, 0, 4))
        // the limit of the factors, the upper SMB share and the size of one SMB follow "Rise"
        assertEquals(1.4, AutoIsfEasy.double(DoubleKey.ApsAutoIsfMax, -4, 0))
        assertEquals(1.4, AutoIsfEasy.double(DoubleKey.ApsAutoIsfMax, 0, 0))
        assertEquals(1.5, AutoIsfEasy.double(DoubleKey.ApsAutoIsfMax, 2, 0))
        assertEquals(1.6, AutoIsfEasy.double(DoubleKey.ApsAutoIsfMax, 4, 0))
        assertEquals(0.5, AutoIsfEasy.double(DoubleKey.ApsAutoIsfSmbDeliveryRatioMax, -4, 0))
        assertEquals(0.65, AutoIsfEasy.double(DoubleKey.ApsAutoIsfSmbDeliveryRatioMax, -2, 0))
        assertEquals(0.8, AutoIsfEasy.double(DoubleKey.ApsAutoIsfSmbDeliveryRatioMax, 0, 0))
        assertEquals(0.8, AutoIsfEasy.double(DoubleKey.ApsAutoIsfSmbDeliveryRatioMax, 4, 0))
        assertEquals(1.0, AutoIsfEasy.double(DoubleKey.ApsAutoIsfSmbMaxRangeExtension, -4, 0))
        assertEquals(2.0, AutoIsfEasy.double(DoubleKey.ApsAutoIsfSmbMaxRangeExtension, -2, 0))
        assertEquals(3.0, AutoIsfEasy.double(DoubleKey.ApsAutoIsfSmbMaxRangeExtension, 0, 0))
        assertEquals(4.0, AutoIsfEasy.double(DoubleKey.ApsAutoIsfSmbMaxRangeExtension, 2, 0))
        assertEquals(5.0, AutoIsfEasy.double(DoubleKey.ApsAutoIsfSmbMaxRangeExtension, 4, 0))
        // the fixed values
        assertEquals(0.10, AutoIsfEasy.double(DoubleKey.ApsAutoIsfBgBrakeWeight, 0, 0))
        assertEquals(0.05, AutoIsfEasy.double(DoubleKey.ApsAutoIsfDuraWeight, 0, -4))
        assertEquals(0.05, AutoIsfEasy.double(DoubleKey.ApsAutoIsfDuraWeight, 0, 4))
        assertEquals(0.7, AutoIsfEasy.double(DoubleKey.ApsAutoIsfMin, 0, 0))
        assertEquals(0.3, AutoIsfEasy.double(DoubleKey.ApsAutoIsfLowBgWeight, 0, 0))
        assertEquals(0.0, AutoIsfEasy.double(DoubleKey.ApsAutoIsfBgBlendWeight, 0, 0))
        assertEquals(0.5, AutoIsfEasy.double(DoubleKey.ApsAutoIsfSmbDeliveryRatioMin, 0, 0))
        assertEquals(0.2, AutoIsfEasy.double(DoubleKey.ApsAutoIsfSmbDeliveryRatioBgRange, 0, 0))
        assertEquals(80, AutoIsfEasy.int(IntKey.ApsAutoIsfIobThPercent))
    }

    @Test
    fun theStepIsShownWithItsSign() {
        assertEquals("+2", AutoIsfEasy.stepText(2))
        assertEquals("0", AutoIsfEasy.stepText(0))
        assertEquals("-3", AutoIsfEasy.stepText(-3))
        assertEquals("+4", AutoIsfEasy.stepText(9))
    }
}
