package app.aaps.plugins.aps.openAPSAutoISF.mealDose

import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Turns the meal dose data into the text kept in the preferences, and back.
 *
 * Plain text with a version number in front, so no library is needed and an older build can tell
 * that it does not know the format. A line or a value that cannot be read is dropped: a broken
 * store must never stop the loop, and it must never turn into a dose.
 */
object MealDoseCodec {

    private const val VERSION = "1"

    /** Meals and the doses before "Apply" since work days and days off can be kept apart. */
    private const val VERSION_WITH_DAYS = "2"
    private const val FIELD = ';'
    private const val LINE = '\n'
    private const val OPEN = "O"
    private const val DONE = "D"

    /**
     * Fields of a meal that is still open, and of one that has its result. A result can have one
     * more field after these: the minutes to the highest glucose.
     */
    private const val OPEN_FIELDS = 12
    private const val DONE_FIELDS = 18

    /** Where the kind of day sits in a meal. Version 1 does not have this field. */
    private const val DAY_FIELD = 3

    fun encodeRecords(records: List<MealRecord>): String =
        if (records.isEmpty()) ""
        else (listOf(VERSION_WITH_DAYS) + records.map { encodeRecord(it) }).joinToString(LINE.toString())

    /** Reads version 2, and version 1 from a build before the kinds of day: those meals are of "every day". */
    fun decodeRecords(text: String): List<MealRecord> {
        val lines = text.split(LINE)
        val withDay = when (lines.firstOrNull()) {
            VERSION_WITH_DAYS -> true
            VERSION           -> false
            else              -> return emptyList()
        }
        return lines.drop(1).mapNotNull { decodeRecord(it, withDay) }
    }

    private fun encodeRecord(r: MealRecord): String {
        val fields = mutableListOf(
            r.start.toString(),
            r.type.code.toString(),
            r.size.code.toString(),
            r.day.code.toString(),
            number(r.baseDose),
            number(r.given),
            r.givenAt.toString(),
            number(r.startBgMgdl),
            number(r.isfMgdl),
            number(r.iobStart),
            if (r.activity) "1" else "0"
        )
        val result = r.result
        if (result == null) fields.add(OPEN)
        else {
            fields.addAll(
                listOf(
                    DONE,
                    result.exclusion.code.toString(),
                    number(result.needUnits),
                    number(result.insulinUnits),
                    number(result.peakMgdl),
                    number(result.lowestMgdl),
                    number(result.endMgdl)
                )
            )
            // One more field at the end, only when it is known. A build from before it reads the
            // fields it knows and leaves this one alone, so the version stays the same.
            result.peakMinutes?.let { fields.add(it.toString()) }
        }
        return fields.joinToString(FIELD.toString())
    }

    private fun decodeRecord(line: String, withDay: Boolean): MealRecord? {
        val read = line.split(FIELD)
        // A line of version 1 gets the field it does not have, so both versions are read the same way.
        val f = if (withDay || read.size < DAY_FIELD) read else read.take(DAY_FIELD) + MealDay.Every.code.toString() + read.drop(DAY_FIELD)
        if (f.size < OPEN_FIELDS) return null
        val result = when (f[11]) {
            OPEN -> null

            DONE -> {
                if (f.size < DONE_FIELDS) return null
                MealResult(
                    exclusion = f[12].singleOrNull()?.let { MealExclusion.fromCode(it) } ?: return null,
                    needUnits = f[13].toDoubleOrNull() ?: return null,
                    insulinUnits = f[14].toDoubleOrNull() ?: return null,
                    peakMgdl = f[15].toDoubleOrNull() ?: return null,
                    lowestMgdl = f[16].toDoubleOrNull() ?: return null,
                    endMgdl = f[17].toDoubleOrNull() ?: return null,
                    peakMinutes = f.getOrNull(DONE_FIELDS)?.toIntOrNull()?.takeIf { it >= 0 }
                )
            }

            else -> return null
        }
        return MealRecord(
            start = f[0].toLongOrNull() ?: return null,
            type = f[1].singleOrNull()?.let { MealType.fromCode(it) } ?: return null,
            size = f[2].singleOrNull()?.let { MealSize.fromCode(it) } ?: return null,
            day = f[DAY_FIELD].singleOrNull()?.let { MealDay.fromCode(it) } ?: return null,
            baseDose = f[4].toDoubleOrNull() ?: return null,
            given = f[5].toDoubleOrNull() ?: return null,
            givenAt = f[6].toLongOrNull() ?: return null,
            startBgMgdl = f[7].toDoubleOrNull() ?: return null,
            isfMgdl = f[8].toDoubleOrNull() ?: return null,
            iobStart = f[9].toDoubleOrNull() ?: return null,
            activity = f[10] == "1",
            result = result
        )
    }

    fun encodeWaiting(waiting: WaitingDose?): String =
        if (waiting == null) ""
        else listOf(
            VERSION,
            waiting.type.code.toString(),
            waiting.size.code.toString(),
            number(waiting.units),
            waiting.since.toString(),
            waiting.until.toString()
        ).joinToString(FIELD.toString())

    /** Null for no dose, and for a text that cannot be read: then nothing waits and nothing is given. */
    fun decodeWaiting(text: String): WaitingDose? {
        val f = text.split(FIELD)
        if (f.size != 6 || f[0] != VERSION) return null
        val units = f[3].toDoubleOrNull() ?: return null
        if (!units.isFinite() || units <= 0.0) return null
        return WaitingDose(
            type = f[1].singleOrNull()?.let { MealType.fromCode(it) } ?: return null,
            size = f[2].singleOrNull()?.let { MealSize.fromCode(it) } ?: return null,
            units = units,
            since = f[4].toLongOrNull() ?: return null,
            until = f[5].toLongOrNull() ?: return null
        )
    }

    /** The dose each slot of the settings had before its last "Apply", so it can be put back. */
    fun encodeUndo(previous: Map<DoseSlot, Double>): String =
        if (previous.isEmpty()) ""
        else (listOf(VERSION_WITH_DAYS) + DoseSlot.entries.map { slot -> previous[slot]?.let { number(it) } ?: "" }).joinToString(FIELD.toString())

    /** Reads version 2, and version 1 from a build before the kinds of day: one dose for each meal. */
    fun decodeUndo(text: String): Map<DoseSlot, Double> {
        val f = text.split(FIELD)
        val slots = when (f[0]) {
            VERSION_WITH_DAYS -> DoseSlot.entries
            VERSION           -> listOf(DoseSlot.Breakfast, DoseSlot.Lunch, DoseSlot.Dinner)
            else              -> return emptyMap()
        }
        if (f.size != slots.size + 1) return emptyMap()
        return slots.mapIndexedNotNull { index, slot ->
            f[index + 1].toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }?.let { slot to it }
        }.toMap()
    }

    /**
     * A number with three decimals and a dot, the same on every platform and in every language.
     * `toString()` is not used: it switches to the form `1.0E-4` for small values.
     */
    internal fun number(value: Double): String {
        if (!value.isFinite()) return "0.000"
        val thousandths = (value * 1000.0).roundToLong()
        val whole = abs(thousandths) / 1000
        val rest = (abs(thousandths) % 1000).toString().padStart(3, '0')
        return (if (thousandths < 0) "-" else "") + whole + "." + rest
    }
}
