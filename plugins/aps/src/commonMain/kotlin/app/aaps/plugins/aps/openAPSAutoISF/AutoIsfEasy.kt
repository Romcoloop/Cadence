package app.aaps.plugins.aps.openAPSAutoISF

import app.aaps.core.keys.DoubleKey
import app.aaps.core.keys.IntKey

/**
 * Easy tuning: two sliders instead of the 15 AutoISF and SMB delivery numbers.
 *
 * Each slider has nine steps, from [MIN_STEP] (milder) to [MAX_STEP] (harder). Step 0 is the middle.
 * - "Rise" is a scale for the kind of meal. It says how hard the loop acts while BG climbs, and how
 *   big its SMBs can be. Step -4 is for a meal with very few carbs, step 0 for a usual mixed meal,
 *   step +4 for a sweet meal.
 * - "Plateau" says how hard the loop acts while BG stays high.
 *
 * This table is the only place where a step becomes a number. The low side, the brake and the other
 * SMB delivery values are fixed: no slider reaches them.
 *
 * The numbers are a start and not a tested dosing. Three steps of "Rise" hold the scale:
 * - Step -4 has the SMB part of plain AAPS: half of the insulin needed, and an SMB of at most the
 *   minutes of basal that are set in AAPS (`smb_max_range_extension` 1).
 * - Step 0 has the weights it always had. Its SMB can be three times the set minutes of basal.
 * - Step +4 is the author's own full setup (`pp_ISF_weight` 0.09, `autoISF_max` 1.6,
 *   `smb_max_range_extension` 5) with an acceleration weight above it (0.40 against 0.30). 5 is the
 *   highest value the setting allows.
 */
object AutoIsfEasy {

    const val MIN_STEP = -4
    const val MAX_STEP = 4

    /**
     * Slider "Rise": one value for each step, from -4 to +4.
     *
     * A harder step never gives less of any of these values. The size of one SMB grows by the same
     * amount with each step.
     */
    val rise: Map<DoubleKey, List<Double>> = mapOf(
        // Each step adds about 30 % to the step before it.
        DoubleKey.ApsAutoIsfBgAccelWeight to listOf(0.05, 0.07, 0.09, 0.12, 0.15, 0.19, 0.24, 0.31, 0.40),
        DoubleKey.ApsAutoIsfPpWeight to listOf(0.010, 0.015, 0.020, 0.025, 0.030, 0.040, 0.050, 0.070, 0.090),
        // The limit of every factor, also of the one "Plateau" moves. Up to step 0 it stays where it
        // was. Above step 0 it grows, so that a sweet meal can make ISF up to 60 % stronger.
        DoubleKey.ApsAutoIsfMax to listOf(1.4, 1.4, 1.4, 1.4, 1.4, 1.45, 1.5, 1.55, 1.6),
        // From the BG range above target on, the SMB gives this share of the insulin needed. At
        // step -4 it is the share at target (0.5), so the SMB part is the one of plain AAPS.
        DoubleKey.ApsAutoIsfSmbDeliveryRatioMax to listOf(0.50, 0.58, 0.65, 0.73, 0.80, 0.80, 0.80, 0.80, 0.80),
        // One SMB is at most this many times the minutes of basal that are set in AAPS ("max minutes
        // of basal to limit SMB", 30 by default): from 30 minutes of basal at step -4 to 150 at +4.
        DoubleKey.ApsAutoIsfSmbMaxRangeExtension to listOf(1.0, 1.5, 2.0, 2.5, 3.0, 3.5, 4.0, 4.5, 5.0)
    )

    /**
     * Slider "Plateau": one value for each step, from -4 to +4.
     *
     * It moves only the weight for the height of BG. Up to step 0 a step is 0.05, above it 0.10: the
     * middle stays a careful start. Step +2 is the value of the author's own setup. The factor can
     * not go above the limit `autoISF_max`, and that limit follows the slider "Rise".
     */
    val plateau: Map<DoubleKey, List<Double>> = mapOf(
        DoubleKey.ApsAutoIsfHighBgWeight to listOf(0.20, 0.25, 0.30, 0.35, 0.40, 0.50, 0.60, 0.70, 0.80)
    )

    /** The same for every step. */
    val fixedDoubles: Map<DoubleKey, Double> = mapOf(
        DoubleKey.ApsAutoIsfMin to 0.7,
        DoubleKey.ApsAutoIsfLowBgWeight to 0.3,
        // The brake holds the dose back when the rise slows down. No slider makes it weaker: a
        // harder step of "Rise" gives bigger SMBs, and they need the brake most.
        DoubleKey.ApsAutoIsfBgBrakeWeight to 0.10,
        // The weight for how long BG stays flat and high. It is not on the slider: the loop takes the
        // strongest factor, and on a plateau that is nearly always the height of BG. 0.05 is a little
        // above the author's own setup (0.03).
        DoubleKey.ApsAutoIsfDuraWeight to 0.05,
        DoubleKey.ApsAutoIsfBgBlendWeight to 0.0,
        // Not used while the BG range below is above 0. It is here so that every key has a value.
        DoubleKey.ApsAutoIsfSmbDeliveryRatio to 0.5,
        // At target and below it the SMB gives this share of the insulin needed. The share from the
        // BG range above target on is on the slider "Rise".
        DoubleKey.ApsAutoIsfSmbDeliveryRatioMin to 0.5,
        // In mmol/l: the plugin takes a value below 10 as mmol/l. A short range gives the full
        // share early, when a meal starts.
        DoubleKey.ApsAutoIsfSmbDeliveryRatioBgRange to 0.2
    )

    /** The same for every step. */
    val fixedInts: Map<IntKey, Int> = mapOf(
        IntKey.ApsAutoIsfIobThPercent to 80
    )

    /** The value of [key] for the two slider steps, or null when the table does not have the key. */
    fun double(key: DoubleKey, riseStep: Int, plateauStep: Int): Double? =
        rise[key]?.get(index(riseStep))
            ?: plateau[key]?.get(index(plateauStep))
            ?: fixedDoubles[key]

    /** The value of [key], or null when the table does not have the key. */
    fun int(key: IntKey): Int? = fixedInts[key]

    /** A step as the log shows it: "+2", "0", "-3". */
    fun stepText(step: Int): String {
        val inRange = step.coerceIn(MIN_STEP, MAX_STEP)
        return if (inRange > 0) "+$inRange" else inRange.toString()
    }

    /** A step outside -4..+4 counts as the nearest end. */
    private fun index(step: Int): Int = step.coerceIn(MIN_STEP, MAX_STEP) - MIN_STEP
}
