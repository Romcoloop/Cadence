package app.aaps.plugins.aps.openAPSAutoISF.basalCheck

import app.aaps.plugins.aps.openAPSAutoISF.mealDose.GlucosePoint

/** The app as [BasalCheckEngine] sees it, with every answer set by the test. UTC is the time zone of the phone. */
class FakeBasalCheckPorts : BasalCheckPorts {

    override var enabled = true

    var time = 100 * BasalCheckRules.DAY_MS + 12 * BasalCheckRules.HOUR_MS

    /** The basal of the profile now for the hours 0 to 23. Null: no profile. */
    var basal: List<Double>? = List(24) { 0.80 }

    var glucose = listOf<GlucosePoint>()
    var bolusTimes = listOf<Long>()
    var mealTimes = listOf<Long>()

    /** The answer of [hourInsulin] for the hour that starts at the time it gets. */
    var insulin: (Long) -> HourInsulin? = { HourInsulin(0.0, 0.0, 0.0, 0.0, 45.0, listOf(0.80, 0.80, 0.80, 0.80)) }

    /** Every hour [hourInsulin] was asked for. */
    val askedHours = mutableListOf<Long>()

    /** How often the history was read. */
    var historyReads = 0

    override fun now(): Long = time

    override fun startOfDay(time: Long): Long = time - time % BasalCheckRules.DAY_MS

    override fun hourOfDay(time: Long): Int = ((time / BasalCheckRules.HOUR_MS) % 24).toInt()

    override suspend fun basalNow(): List<Double>? = basal

    override suspend fun glucoseBetween(from: Long, to: Long): List<GlucosePoint> {
        historyReads++
        return glucose.filter { it.time in from..to }
    }

    override suspend fun bolusTimesBetween(from: Long, to: Long): List<Long> {
        historyReads++
        return bolusTimes.filter { it in from..to }
    }

    override suspend fun mealTimesBetween(from: Long, to: Long): List<Long> {
        historyReads++
        return mealTimes.filter { it in from..to }
    }

    override suspend fun hourInsulin(start: Long): HourInsulin? {
        askedHours += start
        return insulin(start)
    }

    override fun debug(message: String) = Unit
}
