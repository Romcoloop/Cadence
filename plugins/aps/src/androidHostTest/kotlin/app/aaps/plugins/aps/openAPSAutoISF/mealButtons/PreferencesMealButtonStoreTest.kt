package app.aaps.plugins.aps.openAPSAutoISF.mealButtons

import app.aaps.core.keys.StringNonKey
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.core.objects.wizard.QuickWizardEntryData
import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.buildJsonArray
import org.junit.jupiter.api.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/** The meal buttons read the QuickWizard buttons from the text AAPS stores, and keep their own text. */
internal class PreferencesMealButtonStoreTest {

    private val preferences = mock<Preferences>()
    private var now = 1_800_000_000_000L
    private val store = PreferencesMealButtonStore(preferences) { now }

    /** The text as AAPS writes it: the same writer as `QuickWizard.save`. */
    private fun quickWizardText(vararg entries: QuickWizardEntryData): String =
        buildJsonArray { entries.forEach { add(it.toJsonObject()) } }.toString()

    @Test
    fun `the buttons come from the text that AAPS stores`() {
        whenever(preferences.get(StringNonKey.QuickWizard)).thenReturn(
            quickWizardText(
                QuickWizardEntryData(guid = "g1", buttonText = "Small", mode = 1, insulin = 1.5, lastUsed = 111L),
                QuickWizardEntryData(guid = "g2", buttonText = "Lunch", mode = 0, carbs = 36)
            )
        )

        assertThat(store.entries()).containsExactly(
            MealEntry(guid = "g1", name = "Small", mode = 1, insulin = 1.5, carbs = 0, lastUsed = 111L),
            MealEntry(guid = "g2", name = "Lunch", mode = 0, insulin = 0.0, carbs = 36, lastUsed = 0L)
        ).inOrder()
    }

    @Test
    fun `a new text gives the new use time`() {
        whenever(preferences.get(StringNonKey.QuickWizard)).thenReturn(quickWizardText(QuickWizardEntryData(guid = "g1", lastUsed = 111L)))
        assertThat(store.entries().single().lastUsed).isEqualTo(111L)

        whenever(preferences.get(StringNonKey.QuickWizard)).thenReturn(quickWizardText(QuickWizardEntryData(guid = "g1", lastUsed = 222L)))
        assertThat(store.entries().single().lastUsed).isEqualTo(222L)
    }

    @Test
    fun `a text that is not a list of buttons gives no button`() {
        for (text in listOf("", "{}", "not json", "[1, \"a\", null]")) {
            whenever(preferences.get(StringNonKey.QuickWizard)).thenReturn(text)
            assertThat(store.entries()).isEmpty()
        }
    }

    @Test
    fun `a button without an id is not in the list`() {
        whenever(preferences.get(StringNonKey.QuickWizard)).thenReturn(
            quickWizardText(QuickWizardEntryData(guid = "", buttonText = "No id"), QuickWizardEntryData(guid = "g1", buttonText = "With id"))
        )

        assertThat(store.entries().map { it.name }).containsExactly("With id")
    }

    // A mock gives null where the type says a text always comes back. The loop must go on then.
    @Test
    fun `preferences that give nothing count as empty`() {
        assertThat(store.entries()).isEmpty()
        assertThat(store.read()).isEmpty()
        assertThat(MealButtons(store).hold()).isNull()
    }

    @Test
    fun `the settings have their own key`() {
        whenever(preferences.get(StringNonKey.ApsAutoIsfMealButtons)).thenReturn("1\n90;0")
        assertThat(store.read()).isEqualTo("1\n90;0")

        store.write("1\n60;0")
        verify(preferences).put(StringNonKey.ApsAutoIsfMealButtons, "1\n60;0")
    }

    @Test
    fun `a use that AAPS stored brings the button into force for the set time`() {
        whenever(preferences.get(StringNonKey.ApsAutoIsfMealButtons)).thenReturn(
            MealButtonCodec.encode(MealButtonSettings(minutes = 60, steps = mapOf("g1" to MealSteps(on = true, rise = 4, plateau = 2))))
        )
        whenever(preferences.get(StringNonKey.QuickWizard)).thenReturn(
            quickWizardText(QuickWizardEntryData(guid = "g1", buttonText = "Large", mode = 1, insulin = 3.0, lastUsed = now - 10 * MINUTE))
        )
        val mealButtons = MealButtons(store)

        assertThat(mealButtons.hold()).isEqualTo(
            MealHold(guid = "g1", name = "Large", rise = 4, plateau = 2, since = now - 10 * MINUTE, until = now + 50 * MINUTE)
        )

        now += 50 * MINUTE
        assertThat(mealButtons.hold()).isNull()
    }

    private companion object {

        const val MINUTE = 60_000L
    }
}
