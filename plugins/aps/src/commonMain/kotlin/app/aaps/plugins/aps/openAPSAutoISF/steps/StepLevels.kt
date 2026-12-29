package app.aaps.plugins.aps.openAPSAutoISF.steps

/**
 * Which step rules a run uses, and with which step limits for the sport guard.
 *
 * The morning wake gate is not here: it has its own switch and numbers in both forms of the settings.
 */
data class StepRules(
    val sportGuard: Boolean,
    val smbInterval: Boolean,
    val effort: Boolean,
    /** The step sums that start the levels of the sport guard. */
    val limits: ActivityAfterglow.Limits,
    /** For the log: the short form and its sensitivity. Empty when every rule is set by hand. */
    val label: String = "",
) {

    val anyOn: Boolean get() = sportGuard || smbInterval || effort
}

/**
 * The short form of the step settings: one switch for the three rules and a sensitivity in place of
 * the five step limits of the sport guard.
 *
 * This table is the only place where a sensitivity becomes numbers. [MEDIUM] has the defaults of the
 * five settings, so "medium" is what the single settings give when nobody changed them. A test keeps
 * the two in step.
 *
 * A higher sensitivity needs fewer steps, so the sport guard starts after a shorter walk and holds
 * insulin back more often. A lower one needs more steps. The fast start (400 steps in 5 minutes and
 * 800 in 10) and the two other rules are the same at every sensitivity.
 *
 * The numbers are a careful start and not a tested dosing: low is about 1.5 times medium, high about
 * 0.7 times.
 */
object StepLevels {

    const val LOW = 0
    const val MEDIUM = 1
    const val HIGH = 2

    private val low = ActivityAfterglow.Limits(mild60 = 3500, guard30 = 3000, guard60 = 6000, long60 = 9000, long180 = 10000)
    private val high = ActivityAfterglow.Limits(mild60 = 1800, guard30 = 1400, guard60 = 2800, long60 = 4200, long180 = 5000)

    /** The step limits of a sensitivity. A number that is not a sensitivity gives [MEDIUM]. */
    fun limits(level: Int): ActivityAfterglow.Limits = when (level) {
        LOW  -> low
        HIGH -> high
        else -> ActivityAfterglow.Limits.DEFAULT
    }

    /** The word for the log. */
    fun name(level: Int): String = when (level) {
        LOW  -> "low"
        HIGH -> "high"
        else -> "medium"
    }

    /**
     * The rules of the short form.
     *
     * @param protection the one switch: on = the sport guard, the longer SMB interval and the effort
     * protection together
     * @param level the sensitivity, [LOW], [MEDIUM] or [HIGH]
     */
    fun shortForm(protection: Boolean, level: Int): StepRules = StepRules(
        sportGuard = protection,
        smbInterval = protection,
        effort = protection,
        limits = limits(level),
        label = if (protection) "activity protection ${name(level)}" else "",
    )
}
