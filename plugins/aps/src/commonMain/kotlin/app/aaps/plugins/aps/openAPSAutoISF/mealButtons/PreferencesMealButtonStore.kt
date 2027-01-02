package app.aaps.plugins.aps.openAPSAutoISF.mealButtons

import app.aaps.core.keys.StringNonKey
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.core.objects.wizard.QuickWizardEntryData
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlin.concurrent.Volatile

/**
 * The store of the meal buttons in the app: the preferences of AAPS, and a clock.
 *
 * AAPS keeps the QuickWizard buttons in [StringNonKey.QuickWizard], with the time of the last use
 * of each button. This class reads that preference and never writes it. It reads the text with the
 * reader of AAPS, `QuickWizardEntryData.fromJsonObject`, so a new field of AAPS cannot break it.
 *
 * A preference that the class cannot read counts as empty. Then no meal button is in force, and
 * the sliders apply.
 */
class PreferencesMealButtonStore(
    private val preferences: Preferences,
    private val clock: () -> Long
) : MealButtonStore {

    /** The text of the QuickWizard buttons at the last read, and the buttons in it. */
    private class Parsed(val text: String, val entries: List<MealEntry>)

    /** The loop asks many times in one run. The text is the same each time, so one read of it is enough. */
    @Volatile private var parsed = Parsed("", emptyList())

    override fun now(): Long = clock()

    override fun entries(): List<MealEntry> {
        val text = text(StringNonKey.QuickWizard)
        val last = parsed
        if (last.text == text) return last.entries
        val entries = parse(text)
        parsed = Parsed(text, entries)
        return entries
    }

    override fun read(): String = text(StringNonKey.ApsAutoIsfMealButtons)

    override fun write(text: String) {
        preferences.put(StringNonKey.ApsAutoIsfMealButtons, text)
    }

    override fun changes(): Flow<Unit> =
        combine(
            preferences.observe(StringNonKey.QuickWizard),
            preferences.observe(StringNonKey.ApsAutoIsfMealButtons)
        ) { _, _ -> }

    /** The text of [key], or an empty text when the preferences give none. */
    private fun text(key: StringNonKey): String {
        val stored: String? = runCatching { preferences.get(key) }.getOrNull()
        return stored ?: ""
    }

    private fun parse(text: String): List<MealEntry> =
        runCatching {
            (Json.parseToJsonElement(text) as JsonArray)
                .mapNotNull { element -> (element as? JsonObject)?.let { QuickWizardEntryData.fromJsonObject(it) } }
                // AAPS finds a button by its id. A button without an id cannot have steps.
                .filter { it.guid.isNotEmpty() }
                .map { MealEntry(it.guid, it.buttonText, it.mode, it.insulin, it.carbs, it.lastUsed) }
        }.getOrDefault(emptyList())
}
