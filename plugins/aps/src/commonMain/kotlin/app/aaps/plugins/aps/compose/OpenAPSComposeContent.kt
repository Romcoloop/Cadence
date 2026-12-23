package app.aaps.plugins.aps.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aaps.core.interfaces.aps.APS
import app.aaps.core.interfaces.resources.TextResolver
import app.aaps.core.interfaces.rx.bus.RxBus
import app.aaps.core.interfaces.utils.DateUtil
import app.aaps.core.ui.compose.ComposablePluginContent
import app.aaps.core.ui.compose.ToolbarConfig
import app.aaps.plugins.aps.openAPSAutoISF.EasyTuning
import app.aaps.plugins.aps.openAPSAutoISF.EasyTuningCard
import app.aaps.plugins.aps.openAPSAutoISF.EasyTuningViewModel
import app.aaps.plugins.aps.openAPSAutoISF.basalCheck.BasalCheck
import app.aaps.plugins.aps.openAPSAutoISF.basalCheck.BasalCheckCard
import app.aaps.plugins.aps.openAPSAutoISF.basalCheck.BasalCheckViewModel
import app.aaps.plugins.aps.openAPSAutoISF.learning.Learning
import app.aaps.plugins.aps.openAPSAutoISF.learning.LearningCard
import app.aaps.plugins.aps.openAPSAutoISF.learning.LearningViewModel
import app.aaps.plugins.aps.openAPSAutoISF.logAnalysis.AutoIsfLogAnalysis
import app.aaps.plugins.aps.openAPSAutoISF.logAnalysis.AutoIsfLogAnalysisCard
import app.aaps.plugins.aps.openAPSAutoISF.logAnalysis.AutoIsfLogAnalysisViewModel
import app.aaps.plugins.aps.openAPSAutoISF.mealDose.MealDose
import app.aaps.plugins.aps.openAPSAutoISF.mealDose.MealDoseCard
import app.aaps.plugins.aps.openAPSAutoISF.mealDose.MealDoseViewModel

class OpenAPSComposeContent(
    private val apsPlugin: APS,
    private val rxBus: RxBus,
    private val rh: TextResolver,
    private val dateUtil: DateUtil,
    /** Only AutoISF has it. Null hides the log analysis card. */
    private val logAnalysis: AutoIsfLogAnalysis? = null,
    /** Only AutoISF has it. Null hides the meal dose card. */
    private val mealDose: MealDose? = null,
    /** Only AutoISF has it. Null hides the basal check card. */
    private val basalCheck: BasalCheck? = null,
    /** Only AutoISF has it. Null hides the learning card. */
    private val learning: Learning? = null,
    /** Only AutoISF has it. Null hides the card with the two sliders of easy tuning. */
    private val easyTuning: EasyTuning? = null
) : ComposablePluginContent {

    @Composable
    override fun Render(
        setToolbarConfig: (ToolbarConfig) -> Unit,
        onNavigateBack: () -> Unit,
        onSettings: (() -> Unit)?
    ) {
        val scope = rememberCoroutineScope()
        val viewModel = remember {
            OpenAPSViewModel(
                apsPlugin = apsPlugin,
                rxBus = rxBus,
                rh = rh,
                dateUtil = dateUtil,
                scope = scope
            )
        }

        val state = viewModel.uiState.collectAsStateWithLifecycle()

        val logViewModel = logAnalysis?.let { analysis ->
            remember { AutoIsfLogAnalysisViewModel(analysis = analysis, rh = rh, scope = scope) }
        }
        val logState = logViewModel?.uiState?.collectAsStateWithLifecycle()

        val mealViewModel = mealDose?.let { dose ->
            remember { MealDoseViewModel(mealDose = dose, rxBus = rxBus, rh = rh, scope = scope) }
        }
        val mealState = mealViewModel?.uiState?.collectAsStateWithLifecycle()

        val basalViewModel = basalCheck?.let { check ->
            remember { BasalCheckViewModel(basalCheck = check, rh = rh, scope = scope) }
        }
        val basalState = basalViewModel?.uiState?.collectAsStateWithLifecycle()

        val learningViewModel = learning?.let { learned ->
            remember { LearningViewModel(learning = learned, rxBus = rxBus, rh = rh, scope = scope) }
        }
        val learningState = learningViewModel?.uiState?.collectAsStateWithLifecycle()

        val easyViewModel = easyTuning?.let { easy ->
            remember { EasyTuningViewModel(easyTuning = easy, scope = scope) }
        }
        val easyState = easyViewModel?.uiState?.collectAsStateWithLifecycle()

        val hasEasyCard = easyViewModel != null && easyState != null
        val hasMealCard = mealViewModel != null && mealState != null
        val hasLogCard = logViewModel != null && logState != null
        val hasBasalCard = basalViewModel != null && basalState != null
        val hasLearningCard = learningState != null

        OpenAPSScreen(
            state = state.value,
            onRefresh = viewModel::onRefresh,
            header = if (hasEasyCard || hasMealCard || hasLogCard || hasBasalCard || hasLearningCard) {
                {
                    // The sliders are first: they are moved before a meal and after a walk, and the
                    // QuickLaunch tile of the main screen opens this screen for them.
                    if (easyViewModel != null && easyState != null) {
                        EasyTuningCard(
                            state = easyState.value,
                            onStep = easyViewModel::onStep,
                            onReset = easyViewModel::onReset
                        )
                    }
                    // The meal dose card is next: its button is used at every meal.
                    if (mealViewModel != null && mealState != null) {
                        MealDoseCard(
                            state = mealState.value,
                            onType = mealViewModel::onType,
                            onSize = mealViewModel::onSize,
                            onDay = mealViewModel::onDay,
                            onEating = mealViewModel::onEatingClick,
                            onCancelWaiting = mealViewModel::onCancelWaiting,
                            onApplyClick = mealViewModel::onApplyClick,
                            onUndoClick = mealViewModel::onUndoClick,
                            onConfirm = mealViewModel::onConfirm,
                            onDismiss = mealViewModel::onDismiss
                        )
                    }
                    if (logViewModel != null && logState != null) {
                        AutoIsfLogAnalysisCard(
                            state = logState.value,
                            onHoursChange = logViewModel::onHoursChange,
                            onAnalyze = logViewModel::onAnalyze,
                            onApplyClick = logViewModel::onApplyClick,
                            onStepClick = logViewModel::onStepClick,
                            onApplyConfirm = logViewModel::onApplyConfirm,
                            onApplyDismiss = logViewModel::onApplyDismiss
                        )
                    }
                    // The learning works by itself. Its card only shows what it does.
                    if (learningState != null) {
                        LearningCard(state = learningState.value)
                    }
                    // The basal check is last: it is looked at once in a while, not every day.
                    if (basalViewModel != null && basalState != null) {
                        BasalCheckCard(
                            state = basalState.value,
                            onCheck = basalViewModel::onCheck
                        )
                    }
                }
            } else null
        )
    }
}
