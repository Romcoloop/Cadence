package app.aaps.plugins.aps.openAPSAutoISF.learning

/**
 * What is known about a moment, so that moments like it can be found in the past.
 *
 * A value that is not known is null. It is then left out when two moments are compared, so a phone
 * without a watch still learns from the time of the day and the kind of day.
 */
data class Situation(
    /** Minute of the day, 0 to 1439, in the time zone of the phone. */
    val minuteOfDay: Int,
    /** True on a work day, see [LearningRules.workDay]. */
    val workDay: Boolean,
    /** Steps in the 3 hours before the moment. */
    val steps3h: Int? = null,
    /** Steps in the 24 hours before the moment. Movement makes insulin work better for about a day. */
    val steps24h: Int? = null,
    /** Minutes with a high heart rate and few steps in the 3 hours before: a bike, weights, or stress. */
    val effortMinutes: Int? = null,
    /** The resting heart rate of the last night minus the usual one, in beats per minute. */
    val restingPulse: Double? = null
)

/**
 * A part of the week the card shows on one line: a kind of day and four hours of the day.
 *
 * The model does not work in these parts. It looks for moments like now, see [LearningRules.likeness].
 * The parts only say where the model is used: each part must first show, on the past of the user, that
 * the model is better than no change.
 */
data class Bucket(
    val workDay: Boolean,
    /** 0 to 5: the hours 0 to 4, 4 to 8, and so on. */
    val block: Int
) {

    companion object {

        const val BLOCK_MINUTES = 240
        const val BLOCKS = 24 * 60 / BLOCK_MINUTES

        fun of(situation: Situation): Bucket = Bucket(situation.workDay, (situation.minuteOfDay / BLOCK_MINUTES).coerceIn(0, BLOCKS - 1))
    }
}

/** How a rise of glucose ended. The order is from "too much insulin" to "too little". */
enum class RiseEnd(val code: Char) {

    /** Glucose went low after the rise. */
    Low('L'),

    /** Glucose came close to low after the rise. */
    NearLow('N'),
    Fine('F'),

    /** Glucose came back, but it was high for a long time. */
    LongHigh('H'),

    /** Glucose was still high at the end, and the insulin that was left could not bring it down. */
    StillHigh('S');

    companion object {

        fun fromCode(code: Char): RiseEnd? = entries.firstOrNull { it.code == code }
    }
}

/** One rise of glucose in the past and how it ended. */
data class RiseSample(
    /** The time the rise was seen. Also the id of the rise. */
    val start: Long,
    val situation: Situation,
    /** How much glucose went up in the 15 minutes that showed the rise, in mg/dl. */
    val slopeMgdl: Double,
    /** The size of the meal when the "Eating" button was used near the rise: L, U or M. Null: not used. */
    val mealSize: Char? = null,
    /** The learning factor that worked in the rise. 1.0 when learning did nothing. */
    val applied: Double = 1.0,
    /** The AutoISF numbers of that time, see [LearningRules.tuning]. 0 when not known. */
    val tuning: Int = 0,
    val end: RiseEnd,
    val peakMgdl: Double,
    val lowestMgdl: Double
) {

    /** The factor that would have been right for this rise, see [LearningRules.rightFactor]. */
    val label: Double get() = LearningRules.rightFactor(applied, end)
}

/** One hour of the past in which no meal worked, and what it says about basal. */
data class QuietSample(
    /** Start of the hour. */
    val start: Long,
    val situation: Situation,
    /** The insulin the hour needed, as a part of the basal of the profile. 1.0: the profile was right. */
    val ratio: Double,
    /** How much the hour counts, above 0 and up to [LearningRules.LOW_HOUR_WEIGHT]. */
    val weight: Double
)

/** How good the model was on the past: each sample was guessed from the samples before its day. */
data class Score(
    /** Samples that were guessed. */
    val count: Int = 0,
    /** Guesses that were closer to what was right than "no change". */
    val better: Int = 0,
    /** Guesses that were further away than "no change". */
    val worse: Int = 0,
    /** The sum of how far the guesses were away, and the same for "no change". */
    val errorModel: Double = 0.0,
    val errorNoChange: Double = 0.0
) {

    /** True when the model was better than no change. */
    val good: Boolean get() = better > worse && errorModel < errorNoChange

    operator fun plus(other: Score): Score =
        Score(count + other.count, better + other.better, worse + other.worse, errorModel + other.errorModel, errorNoChange + other.errorNoChange)
}

/** How good the model was on the rises of the past, for each part of the week. */
data class RiseScores(
    /** Over every rise that was guessed. This is what the card shows. */
    val all: Map<Bucket, Score> = emptyMap(),
    /**
     * Only over the rises for which the model asked for stronger SMBs. This is what opens a part of
     * the week for stronger SMBs: being right about weaker SMBs says nothing about stronger ones.
     */
    val stronger: Map<Bucket, Score> = emptyMap(),
    /** Only over the rises for which the model asked for weaker SMBs. This opens a part for weaker SMBs. */
    val weaker: Map<Bucket, Score> = emptyMap()
)

/** Why learning changes dosing now, or why it does not. */
enum class Why {

    /** Learning changes dosing. */
    Used,

    /** The switch in the settings is off. */
    SwitchOff,

    /** The model says "no change" for this moment. */
    NoChange,

    /** Too few moments like this one in the past. */
    TooFew,

    /** This part of the week has too few samples yet. */
    PartTooSmall,

    /** The model was not better than no change on the past. */
    NotBetter,

    /** Glucose went low after a rise in this part of the week in the last days. */
    AfterLow,

    /** The AutoISF numbers were changed, and there are too few rises with the new ones. */
    TuningChanged,

    /** The basal part never raises basal. More is only shown. */
    OnlyShown,

    /** A temp target runs, or the step rules are slowing the loop down. */
    Paused,

    /** The loop run cannot give an SMB: SMBs are off, the target is odd, or the IOB is over its limit. */
    NoSmb,

    /** AutoISF is at its own limit already, so the factor has no room. */
    AtLimit,

    /** Autosens sees now that more insulin is needed. What happens now comes before what the past says. */
    Resistance,

    /** Glucose is well above the target. Basal is not lowered then. */
    GlucoseHigh,

    /** No fresh glucose readings. */
    NoData
}

/** What the model says about the strength of SMBs in a rise. */
data class SmbAnswer(
    /** The factor to use, 1.0 = no change. */
    val factor: Double = 1.0,
    /** What the model would say without the limits of [why]. */
    val estimate: Double = 1.0,
    /** Rises like this one in the past. */
    val similar: Int = 0,
    val why: Why = Why.TooFew
)

/** What the model says about basal in a quiet time. */
data class BasalAnswer(
    /** The factor to use, never above 1.0. */
    val factor: Double = 1.0,
    /** What the model thinks the time needs. Above 1.0 is possible, and is only shown. */
    val estimate: Double = 1.0,
    /** Hours like this one in the past. */
    val similar: Int = 0,
    val why: Why = Why.TooFew
)

/** One part of the week on the card. */
data class PartRow(
    val bucket: Bucket,
    /** Samples of the last weeks in this part. */
    val count: Int,
    /** What the samples of this part say on average, newer ones count more. */
    val typical: Double,
    val score: Score,
    /**
     * [Why.Used] when learning may change dosing in this part: stronger SMBs for a part of rises,
     * less basal for a part of quiet hours.
     */
    val why: Why,
    /** Samples that are still missing, when [why] is [Why.PartTooSmall] or [Why.TuningChanged]. */
    val missing: Int = 0,
    /** Only for a part of rises: true when learning may make SMBs weaker in this part. */
    val weakerOpen: Boolean = false
)

/** What learning did in the newest loop run. */
data class LearningNow(
    val time: Long = 0L,
    /** A rise of glucose is going on. */
    val rising: Boolean = false,
    val smb: SmbAnswer = SmbAnswer(),
    /** Null while a rise is going on or a meal still works: the basal part only works in quiet times. */
    val basal: BasalAnswer? = null,
    val situation: Situation? = null
)

/** Everything the card shows. */
data class LearningState(
    val smbOn: Boolean = false,
    val basalOn: Boolean = false,
    /** The highest factor for SMBs the user allows. */
    val smbMax: Double = 1.0,
    /** Days of the past that are read, and all days that will be read. Equal when the model is ready. */
    val daysRead: Int = 0,
    val daysToRead: Int = 0,
    val rises: Int = 0,
    val quietHours: Int = 0,
    /** When the model was last built. 0: not yet. */
    val builtAt: Long = 0L,
    val riseRows: List<PartRow> = emptyList(),
    val quietRows: List<PartRow> = emptyList(),
    val riseScore: Score = Score(),
    val quietScore: Score = Score(),
    /** False: no steps, or no heart rate, were found in the last weeks. */
    val hasSteps: Boolean = false,
    val hasPulse: Boolean = false,
    val now: LearningNow? = null
)
