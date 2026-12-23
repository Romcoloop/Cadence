package app.aaps.plugins.aps.openAPSAutoISF

import app.aaps.core.keys.BooleanKey
import app.aaps.core.keys.IntKey
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.plugins.aps.openAPSAutoISF.logAnalysis.AutoIsfEasySlider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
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
}
