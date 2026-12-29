package app.aaps.plugins.aps.openAPSAutoISF.steps

import app.aaps.core.data.model.SC
import app.aaps.core.interfaces.db.PersistenceLayer
import app.aaps.core.keys.AutoIsfStepsMode
import app.aaps.core.keys.BooleanKey
import app.aaps.core.keys.IntKey
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.shared.tests.TestBase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mock
import org.mockito.kotlin.any
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/**
 * The two forms of the step settings. The short form has one switch for the sport guard, the SMB
 * interval and the effort protection, and a sensitivity for the step limits. "By hand" has a switch
 * for every rule and the five step limits, as before the short form came.
 *
 * The most important rule: a phone that had a step rule on before the short form came keeps it, with
 * its own numbers, and nothing has to be stored for that.
 */
class AutoIsfStepsFormTest : TestBase() {

    @Mock lateinit var preferences: Preferences
    @Mock lateinit var persistenceLayer: PersistenceLayer
    @Mock lateinit var phone: PhoneStepCounter

    private lateinit var steps: AutoIsfSteps
    private val now = 1_700_000_000_000L
    private val watchName = "Test watch"

    @BeforeEach fun prepare() {
        steps = AutoIsfSteps(preferences, persistenceLayer, phone, aapsLogger) { 0 }
        whenever(phone.available).thenReturn(true)
        whenever(phone.deviceName).thenReturn("Test phone")
        whenever(preferences.get(BooleanKey.ApsAutoIsfStepsPhoneSource)).thenReturn(false)
    }

    /**
     * A walk from the watch: 548 steps in the last 5 minutes, 1672 in 30 minutes, 1890 in 60 minutes.
     * That is over the 30 minute limit of the high sensitivity (1400) and under the one of medium (2000).
     */
    private suspend fun walking() {
        val row = SC(
            duration = 180 * 60 * 1000L, timestamp = now - 60_000L,
            steps5min = 548, steps10min = 193, steps15min = 100,
            steps30min = 1672, steps60min = 1890, steps180min = 2245, device = watchName,
        )
        whenever(persistenceLayer.getStepsCountFromTimeToTime(any(), any())).thenReturn(listOf(row))
    }

    /** The three switches of "by hand", as an older build stored them. */
    private fun oldSwitches(sportGuard: Boolean = false, smbInterval: Boolean = false, effort: Boolean = false) {
        whenever(preferences.get(BooleanKey.ApsAutoIsfStepsSportGuard)).thenReturn(sportGuard)
        whenever(preferences.get(BooleanKey.ApsAutoIsfStepsSmbInterval)).thenReturn(smbInterval)
        whenever(preferences.get(BooleanKey.ApsAutoIsfStepsEffortProtection)).thenReturn(effort)
    }

    /** The five step limits of "by hand". */
    private fun oldLimits(guard30: Int) {
        whenever(preferences.get(IntKey.ApsAutoIsfStepsMildSteps60)).thenReturn(2500)
        whenever(preferences.get(IntKey.ApsAutoIsfStepsGuardSteps30)).thenReturn(guard30)
        whenever(preferences.get(IntKey.ApsAutoIsfStepsGuardSteps60)).thenReturn(4000)
        whenever(preferences.get(IntKey.ApsAutoIsfStepsLongSteps60)).thenReturn(6000)
        whenever(preferences.get(IntKey.ApsAutoIsfStepsLongSteps180)).thenReturn(7000)
    }

    /** The switch that picks the form. Null = never stored, the state of a phone before the short form. */
    private fun byHandStored(value: Boolean?) {
        whenever(preferences.getIfExists(BooleanKey.ApsAutoIsfStepsByHand)).thenReturn(value)
        whenever(preferences.get(BooleanKey.ApsAutoIsfStepsByHand)).thenReturn(value ?: false)
    }

    private fun shortForm(protection: Boolean, level: Int) {
        whenever(preferences.get(BooleanKey.ApsAutoIsfStepsProtection)).thenReturn(protection)
        whenever(preferences.get(IntKey.ApsAutoIsfStepsLevel)).thenReturn(level)
    }

    /** The switch of the short form as the phone stored it. Null = never stored. */
    private fun protectionStored(value: Boolean?) {
        whenever(preferences.getIfExists(BooleanKey.ApsAutoIsfStepsProtection)).thenReturn(value)
        whenever(preferences.get(BooleanKey.ApsAutoIsfStepsProtection)).thenReturn(value ?: false)
    }

    @Test
    fun `a new phone starts with the short form`() {
        byHandStored(null)
        oldSwitches()

        assertThat(AutoIsfStepsMode.byHand(preferences)).isFalse()
        assertThat(steps.rules().anyOn).isFalse()
    }

    @Test
    fun `a phone with an old rule on stays by hand without anything stored`() = runTest {
        byHandStored(null)
        oldSwitches(sportGuard = true)
        oldLimits(guard30 = 1500)
        // The short form would say: no protection. It must not be asked.
        shortForm(protection = false, level = StepLevels.LOW)
        walking()

        assertThat(AutoIsfStepsMode.byHand(preferences)).isTrue()
        val rules = steps.rules()
        assertThat(rules.sportGuard).isTrue()
        assertThat(rules.smbInterval).isFalse()
        assertThat(rules.effort).isFalse()
        assertThat(rules.limits.guard30).isEqualTo(1500)
        assertThat(rules.label).isEmpty()

        val result = steps.decide(now, 100.0, 0.0, 0L)
        assertThat(result.sportGuard).isTrue()
        assertThat(result.basalFactor).isEqualTo(0.0)
        // Only the sport guard was on before, so the two other rules stay off.
        assertThat(result.smbIntervalFloorMinutes).isEqualTo(0)
        assertThat(result.log).startsWith("steps (watch)")
    }

    @Test
    fun `each of the three old switches alone keeps the phone by hand`() {
        byHandStored(null)

        oldSwitches(sportGuard = true)
        assertThat(AutoIsfStepsMode.byHand(preferences)).isTrue()
        oldSwitches(smbInterval = true)
        assertThat(AutoIsfStepsMode.byHand(preferences)).isTrue()
        oldSwitches(effort = true)
        assertThat(AutoIsfStepsMode.byHand(preferences)).isTrue()
        oldSwitches()
        assertThat(AutoIsfStepsMode.byHand(preferences)).isFalse()
    }

    @Test
    fun `the morning gate alone does not pick a form`() {
        // Its switch is on both screens. A new phone that turns it on must stay in the short form.
        byHandStored(null)
        oldSwitches()
        whenever(preferences.get(BooleanKey.ApsAutoIsfStepsWakeGate)).thenReturn(true)

        assertThat(AutoIsfStepsMode.byHand(preferences)).isFalse()
        assertThat(steps.rules().anyOn).isFalse()
    }

    @Test
    fun `the short form turns the three rules on with one switch`() = runTest {
        byHandStored(null)
        oldSwitches()
        shortForm(protection = true, level = StepLevels.HIGH)
        walking()

        val rules = steps.rules()
        assertThat(rules.sportGuard).isTrue()
        assertThat(rules.smbInterval).isTrue()
        assertThat(rules.effort).isTrue()
        assertThat(rules.limits).isEqualTo(StepLevels.limits(StepLevels.HIGH))

        val result = steps.decide(now, 100.0, 0.0, 0L)
        // 1672 steps in 30 minutes are over the 1400 of the high sensitivity.
        assertThat(result.sportGuard).isTrue()
        assertThat(result.basalFactor).isEqualTo(0.0)
        // Still moving, and the last SMB is long ago: the longer SMB interval.
        assertThat(result.smbIntervalFloorMinutes).isEqualTo(StepsActivityRules.INTERVAL_WHILE_MOVING_MIN)
        assertThat(result.log).startsWith("activity protection high; steps (watch) 5m=548 10m=741")
    }

    @Test
    fun `the sensitivity decides when the sport guard starts`() = runTest {
        byHandStored(null)
        oldSwitches()
        walking()

        shortForm(protection = true, level = StepLevels.MEDIUM)
        val medium = steps.decide(now, 100.0, 0.0, 0L)
        // 1672 steps in 30 minutes are under the 2000 of medium: no sport guard ...
        assertThat(medium.sportGuard).isFalse()
        assertThat(medium.basalFactor).isEqualTo(1.0)
        // ... but the effort protection is one of the three rules, and it makes the SMB smaller.
        assertThat(medium.effortSmbFactor).isLessThan(1.0)
        assertThat(medium.log).startsWith("activity protection medium; ")

        shortForm(protection = true, level = StepLevels.LOW)
        val low = steps.decide(now, 100.0, 0.0, 0L)
        assertThat(low.sportGuard).isFalse()
        assertThat(low.basalFactor).isEqualTo(1.0)
    }

    @Test
    fun `the short form with its switch off does nothing`() = runTest {
        byHandStored(null)
        oldSwitches()
        shortForm(protection = false, level = StepLevels.HIGH)
        walking()

        assertThat(steps.rules().anyOn).isFalse()
        assertThat(steps.decide(now, 100.0, 0.0, 0L)).isEqualTo(StepsActivity.NONE)
    }

    @Test
    fun `a stored short form does not read the single switches`() = runTest {
        // The user turned "by hand" off. The old switches still hold what they held.
        byHandStored(false)
        oldSwitches(sportGuard = true, smbInterval = true, effort = true)
        oldLimits(guard30 = 500)
        shortForm(protection = false, level = StepLevels.MEDIUM)
        walking()

        assertThat(AutoIsfStepsMode.byHand(preferences)).isFalse()
        assertThat(steps.rules().anyOn).isFalse()
        assertThat(steps.decide(now, 100.0, 0.0, 0L)).isEqualTo(StepsActivity.NONE)
    }

    @Test
    fun `by hand does not read the one switch and the sensitivity`() = runTest {
        byHandStored(true)
        oldSwitches()
        shortForm(protection = true, level = StepLevels.HIGH)
        walking()

        assertThat(AutoIsfStepsMode.byHand(preferences)).isTrue()
        assertThat(steps.rules().anyOn).isFalse()
        assertThat(steps.decide(now, 100.0, 0.0, 0L)).isEqualTo(StepsActivity.NONE)
    }

    @Test
    fun `by hand uses the step limits of the settings`() = runTest {
        byHandStored(true)
        oldSwitches(sportGuard = true)
        shortForm(protection = true, level = StepLevels.HIGH)
        walking()

        // 1672 steps in 30 minutes: under the limit of 2000, over the limit of 1500.
        oldLimits(guard30 = 2000)
        assertThat(steps.decide(now, 100.0, 0.0, 0L).sportGuard).isFalse()
        oldLimits(guard30 = 1500)
        val result = steps.decide(now, 100.0, 0.0, 0L)
        assertThat(result.sportGuard).isTrue()
        assertThat(result.log).startsWith("steps (watch)")
    }

    @Test
    fun `the morning gate is the same in both forms`() = runTest {
        // 05:00, inside the gate of 3 to 10 o'clock. 20 steps in the last hour: asleep.
        val morning = AutoIsfSteps(preferences, persistenceLayer, phone, aapsLogger) { 5 * 60 }
        whenever(preferences.get(BooleanKey.ApsAutoIsfStepsWakeGate)).thenReturn(true)
        whenever(preferences.get(IntKey.ApsAutoIsfStepsWakeSteps)).thenReturn(150)
        whenever(preferences.get(IntKey.ApsAutoIsfStepsWakeStartHour)).thenReturn(3)
        whenever(preferences.get(IntKey.ApsAutoIsfStepsWakeEndHour)).thenReturn(10)
        val asleep = SC(
            duration = 180 * 60 * 1000L, timestamp = now - 60_000L,
            steps5min = 0, steps10min = 0, steps15min = 0,
            steps30min = 0, steps60min = 20, steps180min = 20, device = watchName,
        )
        whenever(persistenceLayer.getStepsCountFromTimeToTime(any(), any())).thenReturn(listOf(asleep))
        oldSwitches()
        shortForm(protection = false, level = StepLevels.MEDIUM)

        byHandStored(null)
        assertThat(morning.decide(now, 100.0, 0.0, 0L).wakeGateClosed).isTrue()
        byHandStored(true)
        assertThat(morning.decide(now, 100.0, 0.0, 0L).wakeGateClosed).isTrue()
    }

    @Test
    fun `the start stores by hand for a phone with an old rule on`() {
        byHandStored(null)
        protectionStored(null)
        oldSwitches(effort = true)

        steps.prepareForms()

        verify(preferences).put(BooleanKey.ApsAutoIsfStepsByHand, true)
    }

    @Test
    fun `the start turns the switch of the short form on for a phone with an old rule on`() {
        // It is not read while the rules are set by hand. When the user picks the short form later,
        // the activity rules stay on and do not all stop at that moment.
        byHandStored(null)
        protectionStored(null)
        oldSwitches(sportGuard = true)

        steps.prepareForms()

        verify(preferences).put(BooleanKey.ApsAutoIsfStepsProtection, true)
    }

    @Test
    fun `the start does not change a switch of the short form that was stored`() {
        byHandStored(null)
        protectionStored(false)
        oldSwitches(sportGuard = true)

        steps.prepareForms()

        verify(preferences).put(BooleanKey.ApsAutoIsfStepsByHand, true)
        verify(preferences, never()).put(BooleanKey.ApsAutoIsfStepsProtection, true)
        verify(preferences, never()).put(BooleanKey.ApsAutoIsfStepsProtection, false)
    }

    @Test
    fun `the start does the same for rules that were set by hand later`() {
        // The user picked "by hand" on this build and turned a rule on, and never used the short form.
        byHandStored(true)
        protectionStored(null)
        oldSwitches(smbInterval = true)

        steps.prepareForms()

        verify(preferences).put(BooleanKey.ApsAutoIsfStepsProtection, true)
        verify(preferences, never()).put(BooleanKey.ApsAutoIsfStepsByHand, true)
        verify(preferences, never()).put(BooleanKey.ApsAutoIsfStepsByHand, false)
    }

    @Test
    fun `the start stores nothing while no single rule is on`() {
        byHandStored(true)
        protectionStored(null)
        oldSwitches()

        steps.prepareForms()

        verifyNothingStored()
    }

    @Test
    fun `the start stores nothing for a new phone`() {
        byHandStored(null)
        protectionStored(null)
        oldSwitches()

        steps.prepareForms()

        verifyNothingStored()
    }

    @Test
    fun `the start does not change a stored short form`() {
        // The user picked the short form. The old switches still hold what they held.
        byHandStored(false)
        protectionStored(null)
        oldSwitches(sportGuard = true)

        steps.prepareForms()

        verifyNothingStored()
    }

    private fun verifyNothingStored() {
        verify(preferences, never()).put(BooleanKey.ApsAutoIsfStepsByHand, true)
        verify(preferences, never()).put(BooleanKey.ApsAutoIsfStepsByHand, false)
        verify(preferences, never()).put(BooleanKey.ApsAutoIsfStepsProtection, true)
        verify(preferences, never()).put(BooleanKey.ApsAutoIsfStepsProtection, false)
    }
}
