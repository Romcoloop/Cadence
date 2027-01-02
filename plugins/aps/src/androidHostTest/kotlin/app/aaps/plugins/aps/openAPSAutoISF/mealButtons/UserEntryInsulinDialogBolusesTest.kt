package app.aaps.plugins.aps.openAPSAutoISF.mealButtons

import app.aaps.core.data.model.UE
import app.aaps.core.data.ue.Action
import app.aaps.core.data.ue.Sources
import app.aaps.core.interfaces.db.PersistenceLayer
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/** The read of the boluses of the Insulin dialog from the user entries of AAPS. */
internal class UserEntryInsulinDialogBolusesTest {

    private val persistenceLayer = mock<PersistenceLayer>()
    private val boluses = UserEntryInsulinDialogBoluses(persistenceLayer)

    private fun entry(time: Long, action: Action = Action.BOLUS, source: Sources = Sources.InsulinDialog) =
        UE(timestamp = time, action = action, source = source, note = "", values = emptyList())

    @Test
    fun `the latest bolus of the Insulin dialog counts`() = runTest {
        whenever(persistenceLayer.getUserEntryFilteredDataFromTime(FROM))
            .thenReturn(listOf(entry(FROM + 20), entry(FROM + 30), entry(FROM + 10)))

        assertThat(boluses.latest(FROM)).isEqualTo(FROM + 30)
    }

    @Test
    fun `a bolus from another place does not count`() = runTest {
        whenever(persistenceLayer.getUserEntryFilteredDataFromTime(FROM)).thenReturn(
            listOf(
                entry(FROM + 60, source = Sources.QuickWizard),
                entry(FROM + 50, source = Sources.WizardDialog),
                entry(FROM + 40, source = Sources.Wear),
                entry(FROM + 30, source = Sources.SMS),
                entry(FROM + 10)
            )
        )

        assertThat(boluses.latest(FROM)).isEqualTo(FROM + 10)
    }

    @Test
    fun `an entry of the Insulin dialog that is not a bolus does not count`() = runTest {
        // The Insulin dialog can also set a temporary target, with no insulin.
        whenever(persistenceLayer.getUserEntryFilteredDataFromTime(FROM))
            .thenReturn(listOf(entry(FROM + 50, action = Action.TT), entry(FROM + 40, action = Action.CARBS)))

        assertThat(boluses.latest(FROM)).isNull()
    }

    @Test
    fun `no entry gives no bolus`() = runTest {
        whenever(persistenceLayer.getUserEntryFilteredDataFromTime(FROM)).thenReturn(emptyList())

        assertThat(boluses.latest(FROM)).isNull()
    }

    @Test
    fun `the read asks the database for the time it got`() = runTest {
        whenever(persistenceLayer.getUserEntryFilteredDataFromTime(FROM)).thenReturn(emptyList())

        boluses.latest(FROM)

        verify(persistenceLayer).getUserEntryFilteredDataFromTime(FROM)
    }

    private companion object {

        const val FROM = 1_800_000_000_000L
    }
}
