package app.aaps.plugins.aps.openAPSAutoISF

import app.aaps.core.data.aps.SMBDefaults
import app.aaps.core.data.model.UE
import app.aaps.core.data.ue.Action
import app.aaps.core.data.ue.Sources
import app.aaps.core.interfaces.aps.GlucoseStatusAutoIsf
import app.aaps.core.interfaces.aps.OapsProfileAutoIsf
import app.aaps.core.interfaces.bgQualityCheck.BgQualityCheck
import app.aaps.core.interfaces.constraints.ConstraintsChecker
import app.aaps.core.interfaces.db.PersistenceLayer
import app.aaps.core.interfaces.iob.GlucoseStatusProvider
import app.aaps.core.interfaces.plugin.EnforcedState
import app.aaps.core.keys.BooleanKey
import app.aaps.core.keys.DoubleKey
import app.aaps.core.keys.IntKey
import app.aaps.core.keys.StringNonKey
import app.aaps.core.keys.UnitDoubleKey
import app.aaps.core.objects.wizard.QuickWizardEntryData
import app.aaps.plugins.aps.openAPSAutoISF.logAnalysis.AutoIsfLogAnalysis
import app.aaps.plugins.aps.openAPSAutoISF.mealButtons.MealButtonCodec
import app.aaps.plugins.aps.openAPSAutoISF.mealButtons.MealButtonSettings
import app.aaps.plugins.aps.openAPSAutoISF.mealButtons.MealButtons
import app.aaps.plugins.aps.openAPSAutoISF.mealButtons.MealSteps
import app.aaps.plugins.aps.openAPSAutoISF.steps.PhoneStepCounter
import app.aaps.shared.tests.TestBaseWithProfile
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonArray
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mock
import org.mockito.kotlin.any
import org.mockito.kotlin.whenever

class OpenAPSAutoISFPluginTest : TestBaseWithProfile() {

    @Mock lateinit var constraintChecker: ConstraintsChecker
    @Mock lateinit var persistenceLayer: PersistenceLayer
    @Mock lateinit var glucoseStatusProvider: GlucoseStatusProvider
    @Mock lateinit var determineBasalSMB: DetermineBasalAutoISF
    @Mock lateinit var bgQualityCheck: BgQualityCheck
    @Mock lateinit var autoIsfLogAnalysis: AutoIsfLogAnalysis
    @Mock lateinit var phoneStepCounter: PhoneStepCounter
    private lateinit var openAPSAutoISFPlugin: OpenAPSAutoISFPlugin

    @BeforeEach fun prepare() {
        openAPSAutoISFPlugin = OpenAPSAutoISFPlugin(
            aapsLogger, rxBus, constraintChecker, rh, profileFunction, profileUtil, config, activePlugin,
            iobCobCalculator, hardLimits, preferences, dateUtil, processedTbrEbData, persistenceLayer, glucoseStatusProvider,
            bgQualityCheck, notificationManager, determineBasalSMB,
            GlucoseStatusCalculatorAutoIsf(aapsLogger, iobCobCalculator, dateUtil, decimalFormatter, deltaCalculator), { apsResultProvider() }, ch, smbSwitch,
            autoIsfLogAnalysis, phoneStepCounter
        )
    }

    @Test
    fun `engineering mode leaves the choice to the user`() {
        whenever(config.isEngineeringMode()).thenReturn(true)
        assertThat(openAPSAutoISFPlugin.enforcedState()).isNull()
    }

    @Test
    fun `engineering mode is enough in a release version`() {
        whenever(config.isEngineeringMode()).thenReturn(true)
        whenever(config.isDev()).thenReturn(false)
        assertThat(openAPSAutoISFPlugin.enforcedState()).isNull()
    }

    @Test
    fun `without engineering mode it is forced off`() {
        whenever(config.isEngineeringMode()).thenReturn(false)
        assertThat(openAPSAutoISFPlugin.enforcedState()).isEqualTo(EnforcedState.Disabled)
    }

    @Suppress("KotlinConstantConditions")
    @Test
    fun withinISFLimitsTest() {
        val autoIsfMin = 0.7
        val autoIsfMax = 1.2
        var sens = 1.1  // from Autosens
        val originSens = ""
        var ttSet = false
        var exerciseMode = false
        val targetBg = 120.0
        assertThat(openAPSAutoISFPlugin.withinISFlimits(1.7, autoIsfMin, autoIsfMax, sens, originSens, ttSet, exerciseMode, targetBg)).isEqualTo(1.2) // upper limit
        assertThat(openAPSAutoISFPlugin.withinISFlimits(0.5, autoIsfMin, autoIsfMax, sens, originSens, ttSet, exerciseMode, targetBg)).isEqualTo(0.7) // lower limit
        sens = 1.5  // from Autosens
        assertThat(openAPSAutoISFPlugin.withinISFlimits(1.7, autoIsfMin, autoIsfMax, sens, originSens, ttSet, exerciseMode, targetBg)).isEqualTo(1.5) // autosens 1.5 wins
        sens = 0.5  // from Autosens
        assertThat(openAPSAutoISFPlugin.withinISFlimits(0.5, autoIsfMin, autoIsfMax, sens, originSens, ttSet, exerciseMode, targetBg)).isEqualTo(0.5) // autosens 0.5 wins
        exerciseMode = true
        ttSet = true
        assertThat(openAPSAutoISFPlugin.withinISFlimits(0.5, autoIsfMin, autoIsfMax, sens, originSens, ttSet, exerciseMode, targetBg)).isEqualTo(0.35) // exercise mode
    }

    @Test
    fun determine_varSMBRatioTest() {
        whenever(preferences.get(DoubleKey.ApsAutoIsfSmbDeliveryRatio)).thenReturn(0.55)
        whenever(preferences.get(DoubleKey.ApsAutoIsfSmbDeliveryRatioMin)).thenReturn(0.4)
        whenever(preferences.get(DoubleKey.ApsAutoIsfSmbDeliveryRatioMax)).thenReturn(0.6)
        whenever(preferences.get(DoubleKey.ApsAutoIsfSmbDeliveryRatioBgRange)).thenReturn(20.0)
        //whenever(preferences.get(DoubleKey.ApsAutoIsfSmbMaxRangeExtension)).thenReturn(1.0)

        assertThat(openAPSAutoISFPlugin.determine_varSMBratio(100, 90.0, "fullLoop")).isEqualTo(0.55)
        assertThat(openAPSAutoISFPlugin.determine_varSMBratio(180, 90.0, "fullLoop")).isEqualTo(0.6)
        assertThat(openAPSAutoISFPlugin.determine_varSMBratio(100, 90.0, "enforced")).isEqualTo(0.5)
        assertThat(openAPSAutoISFPlugin.determine_varSMBratio(80, 90.0, "enforced")).isEqualTo(0.4)
        assertThat(openAPSAutoISFPlugin.determine_varSMBratio(180, 90.0, "enforced")).isEqualTo(0.6)
        whenever(preferences.get(DoubleKey.ApsAutoIsfSmbDeliveryRatioBgRange)).thenReturn(0.0)
        assertThat(openAPSAutoISFPlugin.determine_varSMBratio(180, 90.0, "enforced")).isEqualTo(0.55)
        // A stored value below 10 is mmol/L: 1.0 is a range of 18 mg/dL, not of 1 mg/dL (which would give 0.6 here).
        whenever(preferences.get(DoubleKey.ApsAutoIsfSmbDeliveryRatioBgRange)).thenReturn(1.0)
        assertThat(openAPSAutoISFPlugin.determine_varSMBratio(100, 90.0, "enforced")).isWithin(0.001).of(0.511)
        assertThat(openAPSAutoISFPlugin.determine_varSMBratio(110, 90.0, "enforced")).isEqualTo(0.6)
    }

    @Test
    fun `easy tuning takes the values from its table, not from the settings`() {
        whenever(preferences.get(BooleanKey.ApsAutoIsfEasyMode)).thenReturn(true)
        whenever(preferences.get(IntKey.ApsAutoIsfEasyRise)).thenReturn(0)
        whenever(preferences.get(IntKey.ApsAutoIsfEasyPlateau)).thenReturn(4)

        // No AutoISF setting is stubbed here: the mock would give 0.0 for each of them.
        // SMB delivery ratio: 0.5 at target, 0.8 from the BG range (0.2 mmol/l, about 4 mg/dl) above it.
        assertThat(openAPSAutoISFPlugin.determine_varSMBratio(90, 90.0, "AAPS")).isEqualTo(0.5)
        assertThat(openAPSAutoISFPlugin.determine_varSMBratio(180, 90.0, "AAPS")).isEqualTo(0.8)
        // higher_ISFrange_weight is 0.8 at plateau +4, and the curve gives 0.7 at this point
        assertThat(openAPSAutoISFPlugin.interpolate(230.0)).isWithin(1e-9).of(0.56)
        // the weights are used though the switch "Enable AutoISF weights" is off
        assertThat(openAPSAutoISFPlugin.autoIsfWeights).isTrue()
        // step 0 of "Rise": one SMB of up to three times the set minutes of basal
        assertThat(openAPSAutoISFPlugin.smbMaxRangeExtension).isEqualTo(3.0)
        assertThat(openAPSAutoISFPlugin.iobThresholdPercent).isEqualTo(80)
    }

    @Test
    fun `the slider Rise also moves the SMB share and the size of one SMB`() {
        whenever(preferences.get(BooleanKey.ApsAutoIsfEasyMode)).thenReturn(true)
        whenever(preferences.get(IntKey.ApsAutoIsfEasyPlateau)).thenReturn(0)

        // Step -4, a meal with very few carbs: the SMB part of plain AAPS.
        whenever(preferences.get(IntKey.ApsAutoIsfEasyRise)).thenReturn(-4)
        assertThat(openAPSAutoISFPlugin.determine_varSMBratio(90, 90.0, "AAPS")).isEqualTo(0.5)
        assertThat(openAPSAutoISFPlugin.determine_varSMBratio(180, 90.0, "AAPS")).isEqualTo(0.5)
        assertThat(openAPSAutoISFPlugin.smbMaxRangeExtension).isEqualTo(1.0)

        // Step +4, a sweet meal: the biggest share and the biggest SMB.
        whenever(preferences.get(IntKey.ApsAutoIsfEasyRise)).thenReturn(4)
        assertThat(openAPSAutoISFPlugin.determine_varSMBratio(90, 90.0, "AAPS")).isEqualTo(0.5)
        assertThat(openAPSAutoISFPlugin.determine_varSMBratio(180, 90.0, "AAPS")).isEqualTo(0.8)
        assertThat(openAPSAutoISFPlugin.smbMaxRangeExtension).isEqualTo(5.0)
    }

    @Test
    fun `with easy tuning off the settings are used`() {
        whenever(preferences.get(BooleanKey.ApsAutoIsfEasyMode)).thenReturn(false)
        whenever(preferences.get(DoubleKey.ApsAutoIsfSmbMaxRangeExtension)).thenReturn(5.0)
        whenever(preferences.get(IntKey.ApsAutoIsfIobThPercent)).thenReturn(90)

        assertThat(openAPSAutoISFPlugin.smbMaxRangeExtension).isEqualTo(5.0)
        assertThat(openAPSAutoISFPlugin.iobThresholdPercent).isEqualTo(90)
        assertThat(openAPSAutoISFPlugin.autoIsfWeights).isFalse()
    }

    /** The QuickWizard buttons as AAPS stores them: one insulin button with the id "meal". */
    private fun quickWizardUsed(minutesAgo: Long): String =
        buildJsonArray {
            add(QuickWizardEntryData(guid = "meal", buttonText = "Large", mode = 1, insulin = 3.0, lastUsed = now - minutesAgo * 60_000L).toJsonObject())
        }.toString()

    private fun mealButtonWithSteps(rise: Int, plateau: Int): String =
        MealButtonCodec.encode(MealButtonSettings(minutes = 120, steps = mapOf("meal" to MealSteps(on = true, rise = rise, plateau = plateau))))

    @Test
    fun `a meal button in force gives its steps and not the steps of the sliders`() {
        whenever(preferences.get(BooleanKey.ApsAutoIsfEasyMode)).thenReturn(true)
        whenever(preferences.get(IntKey.ApsAutoIsfEasyRise)).thenReturn(0)
        whenever(preferences.get(IntKey.ApsAutoIsfEasyPlateau)).thenReturn(0)
        whenever(preferences.get(StringNonKey.ApsAutoIsfMealButtons)).thenReturn(mealButtonWithSteps(rise = 4, plateau = 4))

        // The button was used 10 minutes ago: step +4 of "Rise" and of "Plateau".
        whenever(preferences.get(StringNonKey.QuickWizard)).thenReturn(quickWizardUsed(minutesAgo = 10))
        assertThat(openAPSAutoISFPlugin.smbMaxRangeExtension).isEqualTo(5.0)
        assertThat(openAPSAutoISFPlugin.determine_varSMBratio(180, 90.0, "AAPS")).isEqualTo(0.8)
        // higher_ISFrange_weight is 0.8 at plateau +4, and the curve gives 0.7 at this point
        assertThat(openAPSAutoISFPlugin.interpolate(230.0)).isWithin(1e-9).of(0.56)
        // The values that no slider moves stay the same.
        assertThat(openAPSAutoISFPlugin.iobThresholdPercent).isEqualTo(80)

        // The set time ended: step 0 of the two sliders again.
        whenever(preferences.get(StringNonKey.QuickWizard)).thenReturn(quickWizardUsed(minutesAgo = 120))
        assertThat(openAPSAutoISFPlugin.smbMaxRangeExtension).isEqualTo(3.0)
        // higher_ISFrange_weight is 0.4 at plateau 0
        assertThat(openAPSAutoISFPlugin.interpolate(230.0)).isWithin(1e-9).of(0.28)
    }

    @Test
    fun `a meal button can also make the loop milder than the sliders`() {
        whenever(preferences.get(BooleanKey.ApsAutoIsfEasyMode)).thenReturn(true)
        whenever(preferences.get(IntKey.ApsAutoIsfEasyRise)).thenReturn(4)
        whenever(preferences.get(IntKey.ApsAutoIsfEasyPlateau)).thenReturn(0)
        whenever(preferences.get(StringNonKey.ApsAutoIsfMealButtons)).thenReturn(mealButtonWithSteps(rise = -4, plateau = 0))
        whenever(preferences.get(StringNonKey.QuickWizard)).thenReturn(quickWizardUsed(minutesAgo = 10))

        assertThat(openAPSAutoISFPlugin.smbMaxRangeExtension).isEqualTo(1.0)
    }

    @Test
    fun `a meal button does nothing while easy tuning is off`() {
        whenever(preferences.get(BooleanKey.ApsAutoIsfEasyMode)).thenReturn(false)
        whenever(preferences.get(DoubleKey.ApsAutoIsfSmbMaxRangeExtension)).thenReturn(2.0)
        whenever(preferences.get(StringNonKey.ApsAutoIsfMealButtons)).thenReturn(mealButtonWithSteps(rise = 4, plateau = 4))
        whenever(preferences.get(StringNonKey.QuickWizard)).thenReturn(quickWizardUsed(minutesAgo = 10))

        assertThat(openAPSAutoISFPlugin.smbMaxRangeExtension).isEqualTo(2.0)
    }

    private fun insulinDialogWithSteps(rise: Int, plateau: Int): String =
        MealButtonCodec.encode(MealButtonSettings(steps = mapOf(MealButtons.INSULIN_DIALOG_ID to MealSteps(on = true, rise = rise, plateau = plateau))))

    private fun bolusEntry(minutesAgo: Long, source: Sources) =
        UE(timestamp = now - minutesAgo * 60_000L, action = Action.BOLUS, source = source, note = "", values = emptyList())

    @Test
    fun `a bolus from the Insulin dialog gives its steps after the read of the database`() = runTest {
        whenever(preferences.get(BooleanKey.ApsAutoIsfEasyMode)).thenReturn(true)
        whenever(preferences.get(IntKey.ApsAutoIsfEasyRise)).thenReturn(0)
        whenever(preferences.get(IntKey.ApsAutoIsfEasyPlateau)).thenReturn(0)
        whenever(preferences.get(StringNonKey.ApsAutoIsfMealButtons)).thenReturn(insulinDialogWithSteps(rise = 4, plateau = 4))
        whenever(persistenceLayer.getUserEntryFilteredDataFromTime(any())).thenReturn(
            // The bolus from the QuickWizard button is the later one, but it is not from the Insulin dialog.
            listOf(bolusEntry(minutesAgo = 5, source = Sources.QuickWizard), bolusEntry(minutesAgo = 10, source = Sources.InsulinDialog))
        )

        // The loop reads the database at the start of a run. Before that read the sliders apply.
        assertThat(openAPSAutoISFPlugin.smbMaxRangeExtension).isEqualTo(3.0)

        assertThat(openAPSAutoISFPlugin.mealButtons.refresh()).isTrue()

        assertThat(openAPSAutoISFPlugin.smbMaxRangeExtension).isEqualTo(5.0)
        // higher_ISFrange_weight is 0.8 at plateau +4, and the curve gives 0.7 at this point.
        assertThat(openAPSAutoISFPlugin.interpolate(230.0)).isWithin(1e-9).of(0.56)
    }

    @Test
    fun `a bolus from another place does not start the steps of the Insulin dialog`() = runTest {
        whenever(preferences.get(BooleanKey.ApsAutoIsfEasyMode)).thenReturn(true)
        whenever(preferences.get(IntKey.ApsAutoIsfEasyRise)).thenReturn(0)
        whenever(preferences.get(StringNonKey.ApsAutoIsfMealButtons)).thenReturn(insulinDialogWithSteps(rise = 4, plateau = 4))
        whenever(persistenceLayer.getUserEntryFilteredDataFromTime(any())).thenReturn(
            listOf(bolusEntry(minutesAgo = 5, source = Sources.QuickWizard), bolusEntry(minutesAgo = 10, source = Sources.Wear))
        )

        assertThat(openAPSAutoISFPlugin.mealButtons.refresh()).isTrue()

        assertThat(openAPSAutoISFPlugin.smbMaxRangeExtension).isEqualTo(3.0)
    }

    @Test
    fun `a database that cannot be read leaves the sliders in force`() = runTest {
        whenever(preferences.get(BooleanKey.ApsAutoIsfEasyMode)).thenReturn(true)
        whenever(preferences.get(IntKey.ApsAutoIsfEasyRise)).thenReturn(0)
        whenever(preferences.get(StringNonKey.ApsAutoIsfMealButtons)).thenReturn(insulinDialogWithSteps(rise = 4, plateau = 4))
        whenever(persistenceLayer.getUserEntryFilteredDataFromTime(any())).thenThrow(IllegalStateException("no database"))

        assertThat(openAPSAutoISFPlugin.mealButtons.refresh()).isFalse()

        assertThat(openAPSAutoISFPlugin.smbMaxRangeExtension).isEqualTo(3.0)
    }

    @Test
    fun `a meal button that is switched off does nothing`() {
        whenever(preferences.get(BooleanKey.ApsAutoIsfEasyMode)).thenReturn(true)
        whenever(preferences.get(IntKey.ApsAutoIsfEasyRise)).thenReturn(0)
        whenever(preferences.get(StringNonKey.ApsAutoIsfMealButtons))
            .thenReturn(MealButtonCodec.encode(MealButtonSettings(steps = mapOf("meal" to MealSteps(on = false, rise = 4, plateau = 4)))))
        whenever(preferences.get(StringNonKey.QuickWizard)).thenReturn(quickWizardUsed(minutesAgo = 10))

        assertThat(openAPSAutoISFPlugin.smbMaxRangeExtension).isEqualTo(3.0)
    }

    @Test
    fun interpolateTest() {
        whenever(preferences.get(DoubleKey.ApsAutoIsfLowBgWeight)).thenReturn(10.0)
        whenever(preferences.get(DoubleKey.ApsAutoIsfHighBgWeight)).thenReturn(1.0)
        assertThat(openAPSAutoISFPlugin.interpolate(45.0)).isEqualTo(-5.0)
        assertThat(openAPSAutoISFPlugin.interpolate(55.0)).isEqualTo(-5.0)
        assertThat(openAPSAutoISFPlugin.interpolate(100.0)).isEqualTo(0.0)
        assertThat(openAPSAutoISFPlugin.interpolate(130.0)).isEqualTo(0.25)
        assertThat(openAPSAutoISFPlugin.interpolate(230.0)).isEqualTo(0.7)
    }

    @Test
    fun loop_smbTest() {
        val profile = OapsProfileAutoIsf(
            dia = 0.0, // not used
            min_5m_carbimpact = 0.0, // not used
            max_iob = 10.0,
            max_daily_basal = 0.5,
            max_basal = 0.0,
            min_bg = 90.0,
            max_bg = 90.0,
            target_bg = 90.0,
            carb_ratio = 10.0,
            sens = 100.0,
            autosens_adjust_targets = false, // not used
            max_daily_safety_multiplier = preferences.get(DoubleKey.ApsMaxDailyMultiplier),
            current_basal_safety_multiplier = preferences.get(DoubleKey.ApsMaxCurrentBasalMultiplier),
            lgsThreshold = profileUtil.convertToMgdlDetect(preferences.get(UnitDoubleKey.ApsLgsThreshold)).toInt(),
            high_temptarget_raises_sensitivity = false,
            low_temptarget_lowers_sensitivity = preferences.get(BooleanKey.ApsAutoIsfLowTtLowersSens), // was false,
            sensitivity_raises_target = preferences.get(BooleanKey.ApsSensitivityRaisesTarget),
            resistance_lowers_target = preferences.get(BooleanKey.ApsResistanceLowersTarget),
            adv_target_adjustments = SMBDefaults.adv_target_adjustments,
            exercise_mode = SMBDefaults.exercise_mode,
            half_basal_exercise_target = preferences.get(IntKey.ApsAutoIsfHalfBasalExerciseTarget),
            maxCOB = SMBDefaults.maxCOB,
            skip_neutral_temps = false,
            remainingCarbsCap = SMBDefaults.remainingCarbsCap,
            enableUAM = false,
            A52_risk_enable = SMBDefaults.A52_risk_enable,
            SMBInterval = preferences.get(IntKey.ApsMaxSmbFrequency),
            enableSMB_with_COB = true,
            enableSMB_with_temptarget = true,
            allowSMB_with_high_temptarget = false,
            enableSMB_always = true,
            enableSMB_after_carbs = true,
            maxSMBBasalMinutes = preferences.get(IntKey.ApsMaxMinutesOfBasalToLimitSmb),
            maxUAMSMBBasalMinutes = preferences.get(IntKey.ApsUamMaxMinutesOfBasalToLimitSmb),
            bolus_increment = 0.1,
            carbsReqThreshold = preferences.get(IntKey.ApsCarbsRequestThreshold),
            current_basal = ch.fromPump(activePlugin.activePump.baseBasalRate),
            temptargetSet = true,
            autosens_max = preferences.get(DoubleKey.AutosensMax),
            out_units = "mg/dl",
            variable_sens = 111.1,
            autoISF_version = "3.0",
            enable_autoISF = true,
            autoISF_max = 1.5,
            autoISF_min = 0.7,
            bgAccel_ISF_weight = 0.0,
            bgBrake_ISF_weight = 0.0,
            pp_ISF_weight = 0.0,
            lower_ISFrange_weight = 0.0,
            higher_ISFrange_weight = 0.0,
            dura_ISF_weight = 0.0,
            smb_delivery_ratio = 0.5,
            smb_delivery_ratio_min = 0.6,
            smb_delivery_ratio_max = 1.0,
            smb_delivery_ratio_bg_range = 0.0,
            smb_max_range_extension = 1.0,
            enableSMB_EvenOn_OddOff_always = true,
            iob_threshold_percent = 100,
            profile_percentage = 100
        )
        assertThat(openAPSAutoISFPlugin.loop_smb(false, profile, 11.0, false, 11.1)).isEqualTo("AAPS")
        whenever(preferences.get(BooleanKey.ApsAutoIsfSmbOnEvenTarget)).thenReturn(true)
        assertThat(openAPSAutoISFPlugin.loop_smb(true, profile, 11.0, false, 11.1)).isEqualTo("fullLoop")
        assertThat(openAPSAutoISFPlugin.loop_smb(true, profile, 11.0, true, 10.1)).isEqualTo("iobTH")
        profile.target_bg = 122.0
        assertThat(openAPSAutoISFPlugin.loop_smb(true, profile, 11.0, false, 11.1)).isEqualTo("enforced")
        profile.target_bg = 91.8    //5.1
        profile.out_units = "mmol/L"
        assertThat(openAPSAutoISFPlugin.loop_smb(true, profile, 11.0, false, 11.1)).isEqualTo("blocked")
        profile.target_bg = 149.4   //8.3
        assertThat(openAPSAutoISFPlugin.loop_smb(true, profile, 11.0, false, 11.1)).isEqualTo("blocked")
        profile.target_bg = 147.6   //8.2
        assertThat(openAPSAutoISFPlugin.loop_smb(true, profile, 11.0, false, 11.1)).isEqualTo("enforced")
        profile.target_bg = 145.8   //8.1
        assertThat(openAPSAutoISFPlugin.loop_smb(true, profile, 11.0, false, 11.1)).isEqualTo("blocked")
        profile.target_bg = 144.0   //8.0
        assertThat(openAPSAutoISFPlugin.loop_smb(true, profile, 11.0, false, 11.1)).isEqualTo("enforced")
        whenever(preferences.get(BooleanKey.ApsAutoIsfSmbOnEvenTarget)).thenReturn(false)
        assertThat(openAPSAutoISFPlugin.loop_smb(true, profile, 11.0, false, 11.1)).isEqualTo("AAPS")
    }

    @Test
    fun autoISFTest() = kotlinx.coroutines.runBlocking {
        // TODO get profile
        val profile = profileFunction.getProfile(now) ?: return@runBlocking

        val oapsProfile = OapsProfileAutoIsf(
            dia = 0.0, // not used
            min_5m_carbimpact = 0.0, // not used
            max_iob = 10.0,
            max_daily_basal = 0.5,
            max_basal = 0.0,
            min_bg = 91.0,
            max_bg = 91.0,
            target_bg = 91.0,
            carb_ratio = 10.0,
            sens = 100.0,
            autosens_adjust_targets = false, // not used
            max_daily_safety_multiplier = preferences.get(DoubleKey.ApsMaxDailyMultiplier),
            current_basal_safety_multiplier = preferences.get(DoubleKey.ApsMaxCurrentBasalMultiplier),
            lgsThreshold = profileUtil.convertToMgdlDetect(preferences.get(UnitDoubleKey.ApsLgsThreshold)).toInt(),
            high_temptarget_raises_sensitivity = false,
            low_temptarget_lowers_sensitivity = preferences.get(BooleanKey.ApsAutoIsfLowTtLowersSens), // was false,
            sensitivity_raises_target = preferences.get(BooleanKey.ApsSensitivityRaisesTarget),
            resistance_lowers_target = preferences.get(BooleanKey.ApsResistanceLowersTarget),
            adv_target_adjustments = SMBDefaults.adv_target_adjustments,
            exercise_mode = SMBDefaults.exercise_mode,
            half_basal_exercise_target = preferences.get(IntKey.ApsAutoIsfHalfBasalExerciseTarget),
            maxCOB = SMBDefaults.maxCOB,
            skip_neutral_temps = false,
            remainingCarbsCap = SMBDefaults.remainingCarbsCap,
            enableUAM = false,
            A52_risk_enable = SMBDefaults.A52_risk_enable,
            SMBInterval = preferences.get(IntKey.ApsMaxSmbFrequency),
            enableSMB_with_COB = true,
            enableSMB_with_temptarget = true,
            allowSMB_with_high_temptarget = false,
            enableSMB_always = true,
            enableSMB_after_carbs = true,
            maxSMBBasalMinutes = preferences.get(IntKey.ApsMaxMinutesOfBasalToLimitSmb),
            maxUAMSMBBasalMinutes = preferences.get(IntKey.ApsUamMaxMinutesOfBasalToLimitSmb),
            bolus_increment = 0.1,
            carbsReqThreshold = preferences.get(IntKey.ApsCarbsRequestThreshold),
            current_basal = ch.fromPump(activePlugin.activePump.baseBasalRate),
            temptargetSet = true,
            autosens_max = preferences.get(DoubleKey.AutosensMax),
            out_units = "mg/dl",
            variable_sens = 47.11,
            autoISF_version = "3.0",
            enable_autoISF = false,
            autoISF_max = 1.5,
            autoISF_min = 0.7,
            bgAccel_ISF_weight = 0.0,
            bgBrake_ISF_weight = 0.0,
            pp_ISF_weight = 0.0,
            lower_ISFrange_weight = 0.0,
            higher_ISFrange_weight = 0.0,
            dura_ISF_weight = 0.0,
            smb_delivery_ratio = 0.5,
            smb_delivery_ratio_min = 0.6,
            smb_delivery_ratio_max = 1.0,
            smb_delivery_ratio_bg_range = 0.0,
            smb_max_range_extension = 1.0,
            enableSMB_EvenOn_OddOff_always = true,
            iob_threshold_percent = 100,
            profile_percentage = 100
        )
        assertThat(openAPSAutoISFPlugin.autoISF(profile)).isEqualTo(47.11)                             // inactive
        whenever(oapsProfile.enable_autoISF).thenReturn(true)
        val glucoseStatus = glucoseStatusProvider.glucoseStatusData as GlucoseStatusAutoIsf
        whenever(glucoseStatus.corrSqu).thenReturn(0.4711)
        assertThat(openAPSAutoISFPlugin.autoISF(profile)).isEqualTo(47.11)                             // bad parabola
        whenever(preferences.get(BooleanKey.ApsAutoIsfHighTtRaisesSens)).thenReturn(true)
        whenever(preferences.get(IntKey.ApsAutoIsfHalfBasalExerciseTarget)).thenReturn(160)
        assertThat(openAPSAutoISFPlugin.autoISF(profile)).isEqualTo(47.11 * 2.0)                       // exercise mode w/o AutoISF
        whenever(glucoseStatus.corrSqu).thenReturn(0.95)
        whenever(glucoseStatus.glucose).thenReturn(90.0)
        whenever(glucoseStatus.a0).thenReturn(90.3)
        whenever(glucoseStatus.a1).thenReturn(2.0)
        whenever(glucoseStatus.a2).thenReturn(3.0)
        whenever(glucoseStatus.bgAcceleration).thenReturn(2.0 * glucoseStatus.a2)
        whenever(preferences.get(DoubleKey.ApsAutoIsfBgAccelWeight)).thenReturn(2.0)
        assertThat(openAPSAutoISFPlugin.autoISF(profile)).isEqualTo(47.11 * 2.0 * 2.0)                 // acce_ISF + exercise mode
        whenever(preferences.get(BooleanKey.ApsAutoIsfHighTtRaisesSens)).thenReturn(false)
        assertThat(openAPSAutoISFPlugin.autoISF(profile)).isEqualTo(47.11 * 2.0)                       // acce_ISF w/o exercise mode
        whenever(preferences.get(DoubleKey.ApsAutoIsfLowBgWeight)).thenReturn(2.0)
        assertThat(openAPSAutoISFPlugin.autoISF(profile)).isEqualTo(47.11 * 1.0)                       // bg_ISF strengthened by acce_ISF

    }
}
