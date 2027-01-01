package app.aaps.plugins.aps.openAPSAutoISF.mealButtons

import app.aaps.plugins.aps.openAPSAutoISF.AutoIsfEasy
import kotlinx.coroutines.flow.Flow

/**
 * One QuickWizard button of AAPS, with the fields the meal buttons need.
 *
 * A meal button is a QuickWizard button that also sets the two steps of easy tuning for a time.
 * The user gives the bolus with the button. AAPS stores the time of the last use of each button.
 * The code here only reads that time. It calculates no dose and gives no dose.
 */
data class MealEntry(
    /** The id AAPS gave the button. A new name does not change it. */
    val guid: String,
    /** The text on the button. */
    val name: String,
    /** The kind of button: 0 wizard, 1 insulin, 2 carbs (`QuickWizardMode` of AAPS). */
    val mode: Int,
    /** The insulin of an insulin button, in U. */
    val insulin: Double,
    /** The carbs of a wizard button or a carbs button, in g. */
    val carbs: Int,
    /** The time of the last use, or 0 when there was no use. */
    val lastUsed: Long
)

/** The steps of easy tuning that one QuickWizard button sets. With [on] false it sets no steps. */
data class MealSteps(val on: Boolean, val rise: Int, val plateau: Int)

/** The settings of the meal buttons. */
data class MealButtonSettings(
    /** The steps of a button stay in force for this long after its use. */
    val minutes: Int = MealButtonRules.DEFAULT_MINUTES,
    /** A use at this time or before it does not count: the user ended it. */
    val ignoreBefore: Long = 0L,
    /** The steps of each button, by the id of the button. */
    val steps: Map<String, MealSteps> = emptyMap()
)

/** The meal button in force now. The loop takes these steps and not the steps of the sliders. */
data class MealHold(
    val guid: String,
    val name: String,
    val rise: Int,
    val plateau: Int,
    /** The time of the use. */
    val since: Long,
    /** The time from which the sliders apply again. */
    val until: Long
)

/** Says which meal button is in force. The rules keep no state. */
object MealButtonRules {

    const val MIN_MINUTES = 30
    const val MAX_MINUTES = 240
    const val DEFAULT_MINUTES = 120
    const val STEP_MINUTES = 30

    private const val MINUTE_MILLIS = 60_000L

    /**
     * A use time that is at most this far ahead of the clock still counts.
     *
     * A use time further ahead does not count. It shows that the clock of the phone went back after
     * the use. Then the real time of the use is not known.
     */
    const val FUTURE_MARGIN_MILLIS = 60_000L

    /**
     * The meal button in force at [now], or null.
     *
     * A button is in force when all of these are true:
     * - The button is switched on in [settings].
     * - The last use is after the last end by the user.
     * - The last use is less than the set minutes ago.
     *
     * When more than one button is in force, the button with the latest use counts.
     */
    fun hold(entries: List<MealEntry>, settings: MealButtonSettings, now: Long): MealHold? {
        val length = settings.minutes.coerceIn(MIN_MINUTES, MAX_MINUTES) * MINUTE_MILLIS
        val used = entries
            .filter { settings.steps[it.guid]?.on == true }
            .filter { it.lastUsed > 0L && it.lastUsed > settings.ignoreBefore }
            .filter { it.lastUsed <= now + FUTURE_MARGIN_MILLIS }
            .filter { now < it.lastUsed + length }
            .maxByOrNull { it.lastUsed }
            ?: return null
        val steps = settings.steps.getValue(used.guid)
        return MealHold(
            guid = used.guid,
            name = used.name,
            rise = steps.rise.coerceIn(AutoIsfEasy.MIN_STEP, AutoIsfEasy.MAX_STEP),
            plateau = steps.plateau.coerceIn(AutoIsfEasy.MIN_STEP, AutoIsfEasy.MAX_STEP),
            since = used.lastUsed,
            until = used.lastUsed + length
        )
    }

    /**
     * The latest use time that is too far ahead of [now], or null. Only buttons that are switched
     * on count. See [FUTURE_MARGIN_MILLIS].
     */
    fun futureUse(entries: List<MealEntry>, settings: MealButtonSettings, now: Long): Long? =
        entries
            .filter { settings.steps[it.guid]?.on == true }
            .map { it.lastUsed }
            .filter { it > now + FUTURE_MARGIN_MILLIS && it > settings.ignoreBefore }
            .maxOrNull()
}

/**
 * Changes the settings of the meal buttons into the text in the preferences, and back.
 *
 * The text is plain and starts with a version number. The code needs no library for it, and an
 * older build can tell that it does not know the format:
 * ```
 * 1
 * <minutes>;<ignoreBefore>
 * <guid>;<1 or 0>;<rise>;<plateau>
 * ```
 * The code drops a line or a value that it cannot read. A broken store must never stop the loop.
 * A button that the code cannot read sets no steps.
 */
object MealButtonCodec {

    private const val VERSION = "1"
    private const val FIELD = ';'
    private const val LINE = '\n'
    private const val STEP_FIELDS = 4

    fun encode(settings: MealButtonSettings): String {
        val head = listOf(settings.minutes.toString(), settings.ignoreBefore.toString()).joinToString(FIELD.toString())
        val buttons = settings.steps
            .filterKeys { storable(it) }
            .map { (guid, steps) ->
                listOf(guid, if (steps.on) "1" else "0", steps.rise.toString(), steps.plateau.toString()).joinToString(FIELD.toString())
            }
        return (listOf(VERSION, head) + buttons).joinToString(LINE.toString())
    }

    fun decode(text: String): MealButtonSettings {
        val lines = text.split(LINE)
        if (lines.firstOrNull() != VERSION) return MealButtonSettings()
        val head = lines.getOrNull(1)?.split(FIELD).orEmpty()
        return MealButtonSettings(
            minutes = head.getOrNull(0)?.toIntOrNull()
                ?.coerceIn(MealButtonRules.MIN_MINUTES, MealButtonRules.MAX_MINUTES)
                ?: MealButtonRules.DEFAULT_MINUTES,
            ignoreBefore = head.getOrNull(1)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
            steps = lines.drop(2).mapNotNull { decodeSteps(it) }.toMap()
        )
    }

    private fun decodeSteps(line: String): Pair<String, MealSteps>? {
        val f = line.split(FIELD)
        if (f.size != STEP_FIELDS || f[0].isEmpty()) return null
        val on = when (f[1]) {
            "1"  -> true
            "0"  -> false
            else -> return null
        }
        val rise = f[2].toIntOrNull() ?: return null
        val plateau = f[3].toIntOrNull() ?: return null
        return f[0] to MealSteps(
            on = on,
            rise = rise.coerceIn(AutoIsfEasy.MIN_STEP, AutoIsfEasy.MAX_STEP),
            plateau = plateau.coerceIn(AutoIsfEasy.MIN_STEP, AutoIsfEasy.MAX_STEP)
        )
    }

    /** The text cannot hold an id that has a sign of the format in it. AAPS makes no such id. */
    private fun storable(guid: String): Boolean = guid.isNotEmpty() && FIELD !in guid && LINE !in guid && '\r' !in guid
}

/** The things outside that the meal buttons read and write. A test gives a fake store. */
interface MealButtonStore {

    /** The QuickWizard buttons that AAPS stores now. Empty when the store cannot read them. */
    fun entries(): List<MealEntry>

    /** The settings of the meal buttons as text, see [MealButtonCodec]. Empty when nothing is set. */
    fun read(): String

    fun write(text: String)

    fun now(): Long

    /** Emits at the start, and after each change of the QuickWizard buttons or of the settings. */
    fun changes(): Flow<Unit>
}

/**
 * The meal buttons: their settings, and the button that is in force.
 *
 * The loop asks for [hold] at each run, through `AutoIsfValues`. The card on the AutoISF screen
 * reads and writes the settings. This class keeps nothing in memory, so a restart of the app
 * changes no answer.
 */
class MealButtons(private val store: MealButtonStore) {

    fun entries(): List<MealEntry> = store.entries()

    fun settings(): MealButtonSettings = MealButtonCodec.decode(store.read())

    /** The meal button in force now, or null. */
    fun hold(): MealHold? = MealButtonRules.hold(store.entries(), settings(), store.now())

    /** See [MealButtonStore.changes]. */
    fun changes(): Flow<Unit> = store.changes()

    /**
     * Ends the meal button in force. The sliders apply again from the next loop run. The function
     * writes nothing when no meal button is in force.
     */
    fun endNow() {
        val settings = settings()
        val now = store.now()
        val hold = MealButtonRules.hold(store.entries(), settings, now) ?: return
        // The use time can be a little ahead of the clock, see MealButtonRules.FUTURE_MARGIN_MILLIS.
        write(settings, settings.copy(ignoreBefore = maxOf(now, hold.since)))
    }

    /**
     * Makes sure that a use time ahead of the clock never counts.
     *
     * Such a use time shows that the clock of the phone went back. Without this function the
     * button would come into force when the clock gets to that time, long after the meal. The
     * loop calls this function at each run. Until the clock gets to that time, a new use does not
     * count.
     */
    fun dropFutureUse() {
        val settings = settings()
        val future = MealButtonRules.futureUse(store.entries(), settings, store.now()) ?: return
        write(settings, settings.copy(ignoreBefore = future))
    }

    /** Sets the time the steps of a button stay in force. The range limits a value outside it. */
    fun setMinutes(minutes: Int) {
        val settings = settings()
        write(settings, settings.copy(minutes = minutes.coerceIn(MealButtonRules.MIN_MINUTES, MealButtonRules.MAX_MINUTES)))
    }

    /** Sets the steps of the button [guid]. The table limits a step outside it. */
    fun setSteps(guid: String, steps: MealSteps) {
        val settings = settings()
        val inRange = steps.copy(
            rise = steps.rise.coerceIn(AutoIsfEasy.MIN_STEP, AutoIsfEasy.MAX_STEP),
            plateau = steps.plateau.coerceIn(AutoIsfEasy.MIN_STEP, AutoIsfEasy.MAX_STEP)
        )
        write(settings, settings.copy(steps = settings.steps + (guid to inRange)))
    }

    private fun write(old: MealButtonSettings, new: MealButtonSettings) {
        if (new != old) store.write(MealButtonCodec.encode(new))
    }
}
