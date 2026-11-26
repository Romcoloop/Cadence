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
    private const val FIELD = ';'
    private const val LINE = '\n'
    private const val OPEN = "O"
    private const val DONE = "D"

    /** Fields of a meal that is still open, and of one that has its result. */
    private const val OPEN_FIELDS = 11
    private const val DONE_FIELDS = 17

    fun encodeRecords(records: List<MealRecord>): String =
        if (records.isEmpty()) ""
        else (listOf(VERSION) + records.map { encodeRecord(it) }).joinToString(LINE.toString())

    fun decodeRecords(text: String): List<MealRecord> {
        val lines = text.split(LINE)
        if (lines.firstOrNull() != VERSION) return emptyList()
        return lines.drop(1).mapNotNull { decodeRecord(it) }
    }

    private fun encodeRecord(r: MealRecord): String {
        val fields = mutableListOf(
            r.start.toString(),
            r.type.code.toString(),
            r.size.code.toString(),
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
        else fields.addAll(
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
        return fields.joinToString(FIELD.toString())
    }

    private fun decodeRecord(line: String): MealRecord? {
        val f = line.split(FIELD)
        if (f.size < OPEN_FIELDS) return null
        val result = when (f[10]) {
            OPEN -> null

            DONE -> {
                if (f.size < DONE_FIELDS) return null
                MealResult(
                    exclusion = f[11].singleOrNull()?.let { MealExclusion.fromCode(it) } ?: return null,
                    needUnits = f[12].toDoubleOrNull() ?: return null,
                    insulinUnits = f[13].toDoubleOrNull() ?: return null,
                    peakMgdl = f[14].toDoubleOrNull() ?: return null,
                    lowestMgdl = f[15].toDoubleOrNull() ?: return null,
                    endMgdl = f[16].toDoubleOrNull() ?: return null
                )
            }

            else -> return null
        }
        return MealRecord(
            start = f[0].toLongOrNull() ?: return null,
            type = f[1].singleOrNull()?.let { MealType.fromCode(it) } ?: return null,
            size = f[2].singleOrNull()?.let { MealSize.fromCode(it) } ?: return null,
            baseDose = f[3].toDoubleOrNull() ?: return null,
            given = f[4].toDoubleOrNull() ?: return null,
            givenAt = f[5].toLongOrNull() ?: return null,
            startBgMgdl = f[6].toDoubleOrNull() ?: return null,
            isfMgdl = f[7].toDoubleOrNull() ?: return null,
            iobStart = f[8].toDoubleOrNull() ?: return null,
            activity = f[9] == "1",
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

    /** The dose each meal had before its last "Apply", so it can be put back. */
    fun encodeUndo(previous: Map<MealType, Double>): String =
        if (previous.isEmpty()) ""
        else (listOf(VERSION) + MealType.entries.map { type -> previous[type]?.let { number(it) } ?: "" }).joinToString(FIELD.toString())

    fun decodeUndo(text: String): Map<MealType, Double> {
        val f = text.split(FIELD)
        if (f.size != MealType.entries.size + 1 || f[0] != VERSION) return emptyMap()
        return MealType.entries.mapIndexedNotNull { index, type ->
            f[index + 1].toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }?.let { type to it }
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
