package app.aaps.plugins.automation.actions

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Work
import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.navigation.ElementType
import app.aaps.core.interfaces.pump.PumpEnactResult
import app.aaps.core.interfaces.resources.TextResolver
import app.aaps.core.interfaces.utils.DateUtil
import app.aaps.core.keys.LongNonKey
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.core.keys.interfaces.TextRef
import app.aaps.core.ui.CoreUiStrings
import app.aaps.plugins.automation.AutomationStrings
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Cadence: tells the meal dose of AutoISF that today is a work day.
 *
 * The meal dose can have one dose for work days and one for days off. It cannot know by itself which
 * day it is, so the user makes a rule: a trigger that is true at work (the place, the Wi-Fi of the
 * office, a Bluetooth device) and this action. The action only stores the time. The day of that time
 * counts as a work day until midnight, see `MealDoseRules.day` in the APS module.
 *
 * It gives no insulin and changes no setting.
 */
class ActionMealDoseWorkDay(
    aapsLogger: AAPSLogger,
    rh: TextResolver,
    pumpEnactResultProvider: () -> PumpEnactResult,
    private val dateUtil: DateUtil,
    private val preferences: Preferences
) : Action(aapsLogger, rh, pumpEnactResultProvider) {

    override fun friendlyName(): TextRef = AutomationStrings.meal_dose_work_day
    override fun shortDescription(): String = rh.gs(AutomationStrings.meal_dose_work_day)
    override fun composeIcon() = Icons.Filled.Work
    override fun elementType() = ElementType.AUTOMATION

    override fun isValid(): Boolean = true

    override suspend fun doAction(): PumpEnactResult {
        preferences.put(LongNonKey.ApsAutoIsfMealDoseWorkDayAt, dateUtil.now())
        return pumpEnactResultProvider().success(true).comment(CoreUiStrings.ok)
    }

    override fun toJSON(): String {
        return buildJsonObject {
            put("type", this@ActionMealDoseWorkDay::class.simpleName)
            put("data", buildJsonObject { })
        }.toString()
    }

    override fun fromJSON(data: String): Action = this

    override fun hasDialog(): Boolean = false
}
