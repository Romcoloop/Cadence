package app.aaps.plugins.aps.openAPSAutoISF

import app.aaps.core.keys.BooleanKey
import app.aaps.core.keys.DoubleKey
import app.aaps.core.keys.IntKey
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.plugins.aps.openAPSAutoISF.mealButtons.MealButtons
import app.aaps.plugins.aps.openAPSAutoISF.mealButtons.MealHold

/**
 * The 15 AutoISF and SMB delivery numbers as the loop uses them.
 *
 * With easy tuning ([BooleanKey.ApsAutoIsfEasyMode]) on they come from the table in [AutoIsfEasy]
 * and the two sliders. The settings are not read then, and nothing is written to them. With easy
 * tuning off the settings are used, so the switch off means "exactly as before".
 *
 * While a meal button is in force, its two steps replace the steps of the sliders, see
 * [MealButtons]. The sliders keep their steps, and they apply again when the meal button ends.
 */
class AutoIsfValues(
    private val preferences: Preferences,
    /** Null where there are no meal buttons. Then the steps are always the steps of the sliders. */
    private val mealButtons: MealButtons? = null
) {

    /** Easy tuning is on. In Simple mode it is always off, like the other AutoISF settings. */
    val easy: Boolean get() = preferences.get(BooleanKey.ApsAutoIsfEasyMode)

    /**
     * The meal button in force now, or null. A meal button counts only while easy tuning is on,
     * because only then the loop reads steps.
     */
    val mealHold: MealHold? get() = if (easy) mealButtons?.hold() else null

    /** The step of "Rise" that the loop uses now, from [AutoIsfEasy.MIN_STEP] to [AutoIsfEasy.MAX_STEP]. */
    val riseStep: Int get() = mealHold?.rise ?: sliderRiseStep

    /** The step of "Plateau" that the loop uses now, from [AutoIsfEasy.MIN_STEP] to [AutoIsfEasy.MAX_STEP]. */
    val plateauStep: Int get() = mealHold?.plateau ?: sliderPlateauStep

    /** The step of the slider "Rise". A meal button does not change it. */
    val sliderRiseStep: Int get() = preferences.get(IntKey.ApsAutoIsfEasyRise)

    /** The step of the slider "Plateau". A meal button does not change it. */
    val sliderPlateauStep: Int get() = preferences.get(IntKey.ApsAutoIsfEasyPlateau)

    /**
     * The AutoISF weights are used. Easy tuning needs them, so it does not wait for the switch
     * [BooleanKey.ApsUseAutoIsfWeights]: that switch is off by default, and with it off the
     * sliders would do nothing.
     */
    val weightsOn: Boolean get() = easy || preferences.get(BooleanKey.ApsUseAutoIsfWeights)

    /** The value of [key] the loop uses now. */
    fun get(key: DoubleKey): Double {
        if (!easy) return preferences.get(key)
        // One question to the meal buttons for the two steps, so that the two are of the same moment.
        val hold = mealButtons?.hold()
        val fromTable = AutoIsfEasy.double(key, hold?.rise ?: sliderRiseStep, hold?.plateau ?: sliderPlateauStep)
        return fromTable ?: preferences.get(key)
    }

    /** The value of [key] the loop uses now. */
    fun get(key: IntKey): Int {
        val fromTable = if (easy) AutoIsfEasy.int(key) else null
        return fromTable ?: preferences.get(key)
    }

    companion object {

        /** The 14 decimal numbers, in the order of the settings screens. */
        val DOUBLE_KEYS: List<DoubleKey> = listOf(
            DoubleKey.ApsAutoIsfMin,
            DoubleKey.ApsAutoIsfMax,
            DoubleKey.ApsAutoIsfBgAccelWeight,
            DoubleKey.ApsAutoIsfBgBrakeWeight,
            DoubleKey.ApsAutoIsfLowBgWeight,
            DoubleKey.ApsAutoIsfHighBgWeight,
            DoubleKey.ApsAutoIsfPpWeight,
            DoubleKey.ApsAutoIsfBgBlendWeight,
            DoubleKey.ApsAutoIsfDuraWeight,
            DoubleKey.ApsAutoIsfSmbDeliveryRatio,
            DoubleKey.ApsAutoIsfSmbDeliveryRatioMin,
            DoubleKey.ApsAutoIsfSmbDeliveryRatioMax,
            DoubleKey.ApsAutoIsfSmbDeliveryRatioBgRange,
            DoubleKey.ApsAutoIsfSmbMaxRangeExtension
        )

        /** The one whole number. */
        val INT_KEYS: List<IntKey> = listOf(IntKey.ApsAutoIsfIobThPercent)
    }
}
