package app.aaps.plugins.aps.openAPSAutoISF.mealButtons

import app.aaps.core.data.ue.Action
import app.aaps.core.data.ue.Sources
import app.aaps.core.interfaces.db.PersistenceLayer

/**
 * Finds the boluses of the Insulin dialog in the user entries of AAPS.
 *
 * AAPS writes a user entry for each bolus that the user confirms. The entry says where the bolus
 * came from. A bolus from the Insulin dialog has the action `BOLUS` and the source `InsulinDialog`.
 * That is true for a bolus that the pump gives, and for a bolus that the dialog only records.
 * AAPS writes the entry when the user confirms, before the pump gives the bolus.
 *
 * A bolus from a QuickWizard button, from the wizard or from the watch has another source, so it
 * does not count here. This class reads the entries and never writes them.
 */
class UserEntryInsulinDialogBoluses(private val persistenceLayer: PersistenceLayer) : InsulinDialogBoluses {

    override suspend fun latest(from: Long): Long? =
        // The filtered read leaves out the entries of the loop. They are many, and none is a bolus from a dialog.
        persistenceLayer.getUserEntryFilteredDataFromTime(from)
            .filter { it.action == Action.BOLUS && it.source == Sources.InsulinDialog }
            .maxOfOrNull { it.timestamp }
}
