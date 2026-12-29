package app.aaps.core.keys

import app.aaps.core.keys.interfaces.Preferences

/**
 * Which form of the AutoISF step settings is in use.
 *
 * - **The short form:** one switch ([BooleanKey.ApsAutoIsfStepsProtection]) for the sport guard, the
 *   longer SMB interval and the effort protection together, and a sensitivity
 *   ([IntKey.ApsAutoIsfStepsLevel]) for the step limits of the sport guard.
 * - **By hand:** each of the three rules has its own switch, and the sport guard its five step limits.
 *
 * [BooleanKey.ApsAutoIsfStepsByHand] picks the form. On a phone that never stored it, the form is
 * "by hand" as long as one of the three single rule switches is on. Such a phone ran a build from
 * before the short form, or it imported the settings of one. So an update changes no dosing: the
 * rules that ran before run on, with their own numbers. With no single rule on, a phone that never
 * stored the switch has the short form. That is the start of a new install.
 *
 * The morning wake gate is the same in both forms and is not asked here: its switch is on both
 * screens, so it can not tell an old setup from a new one.
 *
 * The settings screen and the loop both ask here, so they can not disagree.
 */
object AutoIsfStepsMode {

    /**
     * True: the single rules and their numbers are used. False: the short form.
     *
     * The switch is read with `get` first, and `getIfExists` only says whether it was ever stored.
     * The settings screen redraws a row when a value read with `get` changes, so a tap on the switch
     * shows the other form at once.
     */
    fun byHand(preferences: Preferences): Boolean =
        preferences.get(BooleanKey.ApsAutoIsfStepsByHand) ||
            (preferences.getIfExists(BooleanKey.ApsAutoIsfStepsByHand) == null && singleRuleOn(preferences))

    /** True when one of the three single rule switches of "by hand" is on, whatever the form in use. */
    fun singleRuleOn(preferences: Preferences): Boolean =
        preferences.get(BooleanKey.ApsAutoIsfStepsSportGuard) ||
            preferences.get(BooleanKey.ApsAutoIsfStepsSmbInterval) ||
            preferences.get(BooleanKey.ApsAutoIsfStepsEffortProtection)
}
