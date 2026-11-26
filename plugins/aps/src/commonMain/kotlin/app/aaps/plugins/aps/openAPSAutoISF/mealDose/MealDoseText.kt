package app.aaps.plugins.aps.openAPSAutoISF.mealDose

import app.aaps.core.keys.interfaces.TextRef
import app.aaps.plugins.aps.ApsStrings

/** The name of the meal as the user reads it. */
internal fun MealType.title(): TextRef = when (this) {
    MealType.Breakfast -> ApsStrings.autoisf_meal_breakfast
    MealType.Lunch     -> ApsStrings.autoisf_meal_lunch
    MealType.Dinner    -> ApsStrings.autoisf_meal_dinner
}

/** The name of the size as the user reads it. */
internal fun MealSize.title(): TextRef = when (this) {
    MealSize.Less  -> ApsStrings.autoisf_meal_size_less
    MealSize.Usual -> ApsStrings.autoisf_meal_size_usual
    MealSize.More  -> ApsStrings.autoisf_meal_size_more
}

/** The name of the kind of day as the user reads it. Null for [MealDay.Every]: then there is nothing to name. */
internal fun MealDay.title(): TextRef? = when (this) {
    MealDay.Every -> null
    MealDay.Work  -> ApsStrings.autoisf_meal_day_work
    MealDay.Off   -> ApsStrings.autoisf_meal_day_off
}

/** Why a dose waits, as a full sentence. Null for [MealHold.None]. */
internal fun MealHold.sentence(): TextRef? = when (this) {
    MealHold.None          -> null
    MealHold.NoGlucose     -> ApsStrings.autoisf_meal_hold_no_glucose
    MealHold.BelowTarget   -> ApsStrings.autoisf_meal_hold_below_target
    MealHold.Falling       -> ApsStrings.autoisf_meal_hold_falling
    MealHold.Moving        -> ApsStrings.autoisf_meal_hold_moving
    MealHold.LoopNotClosed -> ApsStrings.autoisf_meal_hold_loop
    MealHold.PumpBusy      -> ApsStrings.autoisf_meal_hold_pump
}

/** Why a meal is not used for a suggestion. Null for [MealExclusion.None]. */
internal fun MealExclusion.reason(): TextRef? = when (this) {
    MealExclusion.None        -> null
    MealExclusion.Activity    -> ApsStrings.autoisf_meal_excluded_activity
    MealExclusion.NextMeal    -> ApsStrings.autoisf_meal_excluded_next_meal
    MealExclusion.NoData      -> ApsStrings.autoisf_meal_excluded_no_data
    MealExclusion.Implausible -> ApsStrings.autoisf_meal_excluded_implausible
}
