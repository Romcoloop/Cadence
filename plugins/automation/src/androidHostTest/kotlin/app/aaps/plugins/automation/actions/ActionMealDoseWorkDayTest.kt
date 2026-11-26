package app.aaps.plugins.automation.actions

import app.aaps.core.keys.LongNonKey
import app.aaps.plugins.automation.AutomationStrings
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.skyscreamer.jsonassert.JSONAssert

private const val STRING_JSON = """{"data":{},"type":"ActionMealDoseWorkDay"}"""
private const val A_TIME = 1_795_000_000_000L

class ActionMealDoseWorkDayTest : ActionsTestBase() {

    private lateinit var sut: ActionMealDoseWorkDay

    @BeforeEach fun setUp() {

        sut = ActionMealDoseWorkDay(aapsLogger, text, { pumpEnactResultProvider() }, dateUtil, preferences)
    }

    @Test fun friendlyName() = runTest {
        assertThat(sut.friendlyName()).isEqualTo(AutomationStrings.meal_dose_work_day)
    }

    @Test fun shortDescriptionTest() = runTest {
        assertThat(sut.shortDescription()).isEqualTo("Work day for the meal dose")
    }

    @Test fun doActionStoresTheTime() = runTest {
        whenever(dateUtil.now()).thenReturn(A_TIME)
        val result = sut.doAction()
        assertThat(result.success).isTrue()
        assertThat(result.comment).isEqualTo("OK")
        verify(preferences).put(LongNonKey.ApsAutoIsfMealDoseWorkDayAt, A_TIME)
    }

    @Test fun hasDialogTest() = runTest {
        assertThat(sut.hasDialog()).isFalse()
    }

    @Test fun toJSONTest() = runTest {
        JSONAssert.assertEquals(STRING_JSON, sut.toJSON(), true)
    }

    @Test fun anAutomationIsRebuiltFromItsStoredForm() = runTest {
        assertThat(actionFactory.instantiate("ActionMealDoseWorkDay")).isInstanceOf(ActionMealDoseWorkDay::class.java)
    }
}
