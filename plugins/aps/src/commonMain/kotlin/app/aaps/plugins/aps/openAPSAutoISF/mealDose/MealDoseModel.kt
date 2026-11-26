package app.aaps.plugins.aps.openAPSAutoISF.mealDose

/**
 * The three main meals. Each has its own dose.
 *
 * [splitsDays]: the meal can have one dose for work days and one for days off. Breakfast cannot: it
 * is eaten before the phone can know that the user goes to work.
 */
enum class MealType(val code: Char, val splitsDays: Boolean) {

    Breakfast('B', false),
    Lunch('L', true),
    Dinner('D', true);

    companion object {

        /** Minute of the day from which the card marks lunch first. */
        const val LUNCH_FROM_MINUTE = 10 * 60 + 30

        /** Minute of the day from which the card marks dinner first. */
        const val DINNER_FROM_MINUTE = 15 * 60 + 30

        fun fromCode(code: Char): MealType? = entries.firstOrNull { it.code == code }

        /** The meal the clock points to. Only the first choice on the card: the user can pick another. */
        fun atMinuteOfDay(minute: Int): MealType = when {
            minute < LUNCH_FROM_MINUTE  -> Breakfast
            minute < DINNER_FROM_MINUTE -> Lunch
            else                        -> Dinner
        }
    }
}

/** How much the user eats, next to what is usual for this meal. [factor] scales the dose. */
enum class MealSize(val code: Char, val factor: Double) {

    Less('L', 0.7),
    Usual('U', 1.0),
    More('M', 1.3);

    companion object {

        fun fromCode(code: Char): MealSize? = entries.firstOrNull { it.code == code }
    }
}

/** The kind of day a meal is eaten on. Only used when the user keeps work days and days off apart. */
enum class MealDay(val code: Char) {

    /** Days are not kept apart for this meal. */
    Every('-'),
    Work('W'),
    Off('O');

    companion object {

        fun fromCode(code: Char): MealDay? = entries.firstOrNull { it.code == code }
    }
}

/** One dose of the settings: a meal, and for lunch and dinner also the dose of a day off. */
enum class DoseSlot(val type: MealType, val dayOff: Boolean) {

    Breakfast(MealType.Breakfast, false),
    Lunch(MealType.Lunch, false),
    LunchOff(MealType.Lunch, true),
    Dinner(MealType.Dinner, false),
    DinnerOff(MealType.Dinner, true);

    companion object {

        /** The dose for [type] on [day]. A day off has its own dose, every other day uses the first one. */
        fun of(type: MealType, day: MealDay): DoseSlot {
            val dayOff = type.splitsDays && day == MealDay.Off
            return entries.first { it.type == type && it.dayOff == dayOff }
        }
    }
}

/** Why a meal is not used to learn the dose. */
enum class MealExclusion(val code: Char) {

    None('-'),

    /** The user moved (sport guard) in the time of the meal. */
    Activity('A'),

    /** Another meal was started before the time of this one was over. */
    NextMeal('N'),

    /** Glucose readings or the profile are missing. */
    NoData('G'),

    /** The worked out insulin need makes no sense. */
    Implausible('I');

    companion object {

        fun fromCode(code: Char): MealExclusion? = entries.firstOrNull { it.code == code }
    }
}

/** What happened in the hours after a meal. Worked out once, when that time is over. */
data class MealResult(
    val exclusion: MealExclusion,
    /** Insulin the meal needed to bring glucose back to where it started, in U. 0 when not known. */
    val needUnits: Double,
    /** Boluses plus basal above (or below) the profile in the time of the meal, in U. */
    val insulinUnits: Double,
    val peakMgdl: Double,
    val lowestMgdl: Double,
    val endMgdl: Double,
    /** Minutes from the button to the highest glucose. Null when not known: a meal stored by an older build. */
    val peakMinutes: Int? = null
)

/** One meal the user started with the "Eating" button. */
data class MealRecord(
    /** Time of the "Eating" button. Also the id of the meal. */
    val start: Long,
    val type: MealType,
    val size: MealSize,
    /** The dose of the settings for a usual meal of this kind of day at that time, in U. 0 when none was set. */
    val baseDose: Double,
    /** The meal dose that was handed to the pump, in U. 0 when it was not given. */
    val given: Double,
    /** When the meal dose was handed to the pump. 0 when it was not given. */
    val givenAt: Long,
    /** Glucose at the button, in mg/dl. 0 when there was no fresh reading. */
    val startBgMgdl: Double,
    /** ISF of the profile at the button, in mg/dl per U. 0 when there was no profile. */
    val isfMgdl: Double,
    /** IOB at the button, in U. */
    val iobStart: Double,
    /** The step rules slowed the loop down in the time of the meal. */
    val activity: Boolean = false,
    /** Null until the time of the meal is over. */
    val result: MealResult? = null,
    /** The kind of day the meal was eaten on. [MealDay.Every] when days were not kept apart. */
    val day: MealDay = MealDay.Every
)

/** A meal dose the user confirmed, kept until glucose allows it or the time runs out. */
data class WaitingDose(
    val type: MealType,
    val size: MealSize,
    /** The dose to give, in U: already scaled by the size and limited. */
    val units: Double,
    /** Time of the "Eating" button, the [MealRecord.start] of its meal. */
    val since: Long,
    /** After this time the dose is dropped. */
    val until: Long
)

/** One glucose reading. */
data class GlucosePoint(val time: Long, val mgdl: Double)
