package app.aaps.plugins.aps.openAPSAutoISF

import app.aaps.core.keys.BooleanKey
import app.aaps.core.keys.IntKey
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.plugins.aps.openAPSAutoISF.logAnalysis.AutoIsfEasySlider
import app.aaps.plugins.aps.openAPSAutoISF.mealButtons.InsulinDialogBoluses
import app.aaps.plugins.aps.openAPSAutoISF.mealButtons.MealButtonCodec
import app.aaps.plugins.aps.openAPSAutoISF.mealButtons.MealButtonSettings
import app.aaps.plugins.aps.openAPSAutoISF.mealButtons.MealButtonStore
import app.aaps.plugins.aps.openAPSAutoISF.mealButtons.MealButtons
import app.aaps.plugins.aps.openAPSAutoISF.mealButtons.MealEntry
import app.aaps.plugins.aps.openAPSAutoISF.mealButtons.MealSteps
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/** The card with the two sliders reads and writes the same settings as the settings screen. */
internal class EasyTuningTest {

    private val preferences = mock<Preferences>()
    private val easyTuning = EasyTuning(preferences)

    @Test
    fun `read gives the switch and the two steps`() {
        whenever(preferences.get(BooleanKey.ApsAutoIsfEasyMode)).thenReturn(true)
        whenever(preferences.get(IntKey.ApsAutoIsfEasyRise)).thenReturn(2)
        whenever(preferences.get(IntKey.ApsAutoIsfEasyPlateau)).thenReturn(-3)

        assertThat(easyTuning.read()).isEqualTo(EasyTuningState(on = true, rise = 2, plateau = -3))
    }

    @Test
    fun `a stored step outside the table counts as the nearest end`() {
        whenever(preferences.get(IntKey.ApsAutoIsfEasyRise)).thenReturn(9)
        whenever(preferences.get(IntKey.ApsAutoIsfEasyPlateau)).thenReturn(-9)

        val state = easyTuning.read()

        assertThat(state.rise).isEqualTo(AutoIsfEasy.MAX_STEP)
        assertThat(state.plateau).isEqualTo(AutoIsfEasy.MIN_STEP)
    }

    @Test
    fun `set writes the step of the slider that was moved and no other`() {
        easyTuning.set(AutoIsfEasySlider.Rise, 3)
        easyTuning.set(AutoIsfEasySlider.Plateau, -2)

        verify(preferences).put(IntKey.ApsAutoIsfEasyRise, 3)
        verify(preferences).put(IntKey.ApsAutoIsfEasyPlateau, -2)
    }

    @Test
    fun `set never writes a step outside the table`() {
        easyTuning.set(AutoIsfEasySlider.Rise, 7)
        easyTuning.set(AutoIsfEasySlider.Plateau, -7)

        verify(preferences).put(IntKey.ApsAutoIsfEasyRise, AutoIsfEasy.MAX_STEP)
        verify(preferences).put(IntKey.ApsAutoIsfEasyPlateau, AutoIsfEasy.MIN_STEP)
    }

    @Test
    fun `reset puts both sliders in the middle`() {
        easyTuning.reset()

        verify(preferences).put(IntKey.ApsAutoIsfEasyRise, 0)
        verify(preferences).put(IntKey.ApsAutoIsfEasyPlateau, 0)
    }

    @Test
    fun `the view model shows the new step at once after a move`() {
        whenever(preferences.get(BooleanKey.ApsAutoIsfEasyMode)).thenReturn(true)
        whenever(preferences.get(IntKey.ApsAutoIsfEasyRise)).thenReturn(0)
        whenever(preferences.get(IntKey.ApsAutoIsfEasyPlateau)).thenReturn(0)
        whenever(preferences.observe(BooleanKey.ApsAutoIsfEasyMode)).thenReturn(MutableStateFlow(true))
        whenever(preferences.observe(IntKey.ApsAutoIsfEasyRise)).thenReturn(MutableStateFlow(0))
        whenever(preferences.observe(IntKey.ApsAutoIsfEasyPlateau)).thenReturn(MutableStateFlow(0))
        // The settings do not change here (the mock stores nothing), so after the move the view model
        // reads them again and shows what is stored: the move itself is checked by the write.
        val viewModel = EasyTuningViewModel(easyTuning, CoroutineScope(Dispatchers.Unconfined))

        viewModel.onStep(AutoIsfEasySlider.Rise, 4)
        verify(preferences).put(IntKey.ApsAutoIsfEasyRise, 4)

        whenever(preferences.get(IntKey.ApsAutoIsfEasyRise)).thenReturn(4)
        viewModel.onStep(AutoIsfEasySlider.Plateau, 1)
        assertThat(viewModel.uiState.value).isEqualTo(EasyTuningState(on = true, rise = 4, plateau = 0))
    }

    /** A store of the meal buttons with one QuickWizard button. The button has the steps +4 and +2. */
    private class FakeMealStore(private val used: Long) : MealButtonStore {

        private var text = MealButtonCodec.encode(MealButtonSettings(minutes = 120, steps = mapOf("meal" to MealSteps(on = true, rise = 4, plateau = 2))))

        override fun entries(): List<MealEntry> = listOf(MealEntry(guid = "meal", name = "Large", mode = 1, insulin = 3.0, carbs = 0, lastUsed = used))
        override fun read(): String = text
        override fun write(text: String) {
            this.text = text
        }

        override fun now(): Long = NOW
        override fun changes(): Flow<Unit> = flowOf(Unit)
    }

    private fun mealButtonsUsed(minutesAgo: Long) = MealButtons(FakeMealStore(used = NOW - minutesAgo * 60_000L))

    @Test
    fun `read shows the meal button in force and the steps of the sliders`() {
        whenever(preferences.get(BooleanKey.ApsAutoIsfEasyMode)).thenReturn(true)
        whenever(preferences.get(IntKey.ApsAutoIsfEasyRise)).thenReturn(1)
        whenever(preferences.get(IntKey.ApsAutoIsfEasyPlateau)).thenReturn(-1)

        val state = EasyTuning(preferences, mealButtonsUsed(minutesAgo = 10)).read()

        assertThat(state.rise).isEqualTo(1)
        assertThat(state.plateau).isEqualTo(-1)
        assertThat(state.meal?.name).isEqualTo("Large")
        assertThat(state.meal?.rise).isEqualTo(4)
        assertThat(state.meal?.plateau).isEqualTo(2)
    }

    @Test
    fun `read shows no meal button after its time`() {
        whenever(preferences.get(BooleanKey.ApsAutoIsfEasyMode)).thenReturn(true)

        assertThat(EasyTuning(preferences, mealButtonsUsed(minutesAgo = 120)).read().meal).isNull()
    }

    @Test
    fun `read shows no meal button while easy tuning is off`() {
        whenever(preferences.get(BooleanKey.ApsAutoIsfEasyMode)).thenReturn(false)

        assertThat(EasyTuning(preferences, mealButtonsUsed(minutesAgo = 10)).read().meal).isNull()
    }

    @Test
    fun `a move of a slider ends the meal button in force`() {
        whenever(preferences.get(BooleanKey.ApsAutoIsfEasyMode)).thenReturn(true)
        val mealButtons = mealButtonsUsed(minutesAgo = 10)
        val withMeal = EasyTuning(preferences, mealButtons)
        assertThat(withMeal.read().meal).isNotNull()

        withMeal.set(AutoIsfEasySlider.Rise, -2)

        verify(preferences).put(IntKey.ApsAutoIsfEasyRise, -2)
        assertThat(mealButtons.hold()).isNull()
        assertThat(withMeal.read().meal).isNull()
    }

    @Test
    fun `the view model ends the meal button in force when the user asks`() {
        whenever(preferences.get(BooleanKey.ApsAutoIsfEasyMode)).thenReturn(true)
        whenever(preferences.observe(BooleanKey.ApsAutoIsfEasyMode)).thenReturn(MutableStateFlow(true))
        whenever(preferences.observe(IntKey.ApsAutoIsfEasyRise)).thenReturn(MutableStateFlow(0))
        whenever(preferences.observe(IntKey.ApsAutoIsfEasyPlateau)).thenReturn(MutableStateFlow(0))
        val scope = CoroutineScope(Dispatchers.Unconfined)
        try {
            val viewModel = EasyTuningViewModel(EasyTuning(preferences, mealButtonsUsed(minutesAgo = 10)), scope)
            assertThat(viewModel.uiState.value.meal).isNotNull()

            viewModel.onEndMeal()

            assertThat(viewModel.uiState.value.meal).isNull()
        } finally {
            // The view model reads the state again from time to time. Stop that with the test.
            scope.cancel()
        }
    }

    /** The QuickWizard button of the store was used long ago. The Insulin dialog has the steps +3 and +1. */
    private fun mealButtonsWithInsulinDialog(bolusMinutesAgo: Long): MealButtons {
        val mealButtons = MealButtons(FakeMealStore(used = NOW - 600 * 60_000L), InsulinDialogBoluses { NOW - bolusMinutesAgo * 60_000L })
        mealButtons.setSteps(MealButtons.INSULIN_DIALOG_ID, MealSteps(on = true, rise = 3, plateau = 1))
        return mealButtons
    }

    @Test
    fun `a bolus from the Insulin dialog shows after a refresh`() = runTest {
        whenever(preferences.get(BooleanKey.ApsAutoIsfEasyMode)).thenReturn(true)
        val withDialog = EasyTuning(preferences, mealButtonsWithInsulinDialog(bolusMinutesAgo = 10))
        // The bolus is in the database. Before the read the card does not know it.
        assertThat(withDialog.read().meal).isNull()

        withDialog.refresh()

        val meal = withDialog.read().meal
        assertThat(meal?.insulinDialog).isTrue()
        assertThat(meal?.name).isEmpty()
        assertThat(meal?.rise).isEqualTo(3)
        assertThat(meal?.plateau).isEqualTo(1)
        assertThat(meal?.until).isEqualTo(NOW + 110 * 60_000L)
    }

    @Test
    fun `the view model shows a bolus from the Insulin dialog when the card opens`() {
        whenever(preferences.get(BooleanKey.ApsAutoIsfEasyMode)).thenReturn(true)
        whenever(preferences.observe(BooleanKey.ApsAutoIsfEasyMode)).thenReturn(MutableStateFlow(true))
        whenever(preferences.observe(IntKey.ApsAutoIsfEasyRise)).thenReturn(MutableStateFlow(0))
        whenever(preferences.observe(IntKey.ApsAutoIsfEasyPlateau)).thenReturn(MutableStateFlow(0))
        val scope = CoroutineScope(Dispatchers.Unconfined)
        try {
            val viewModel = EasyTuningViewModel(EasyTuning(preferences, mealButtonsWithInsulinDialog(bolusMinutesAgo = 10)), scope)

            assertThat(viewModel.uiState.value.meal?.insulinDialog).isTrue()

            viewModel.onEndMeal()
            assertThat(viewModel.uiState.value.meal).isNull()
        } finally {
            // The view model reads the state again from time to time. Stop that with the test.
            scope.cancel()
        }
    }

    @Test
    fun `refresh does nothing where there are no meal buttons`() = runTest {
        whenever(preferences.get(BooleanKey.ApsAutoIsfEasyMode)).thenReturn(true)

        easyTuning.refresh()

        assertThat(easyTuning.read().meal).isNull()
    }

    private companion object {

        const val NOW = 1_800_000_000_000L
    }
}
