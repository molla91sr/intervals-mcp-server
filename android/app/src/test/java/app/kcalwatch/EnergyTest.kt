package app.kcalwatch

import app.kcalwatch.core.Calories
import app.kcalwatch.core.DaySnapshot
import app.kcalwatch.core.DayView
import app.kcalwatch.core.EnergyRules
import app.kcalwatch.core.FoodEntry
import app.kcalwatch.core.Moment
import app.kcalwatch.core.PlannedWorkout
import app.kcalwatch.core.Sex
import app.kcalwatch.core.toBlocks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnergyTest {
    private val gym = PlannedWorkout("1", "Palestra", "WeightTraining", 3600, 350)
    private fun food(kcal: Int, moment: Moment) = FoodEntry("$kcal", "b", "x", "", kcal, moment)

    @Test fun `resting energy follows Mifflin-St Jeor`() {
        // 10*70 + 6.25*180 - 5*36 + 5
        assertEquals(1650, Calories.resting(PERSON, DAY))
        assertEquals(1484, Calories.resting(PERSON.copy(sex = Sex.FEMALE), DAY))
        assertNull(Calories.resting(PERSON.copy(heightCm = null), DAY))
    }

    @Test fun `planned calories come from work, then load, then sport`() {
        assertEquals(900, Calories.planned("Ride", 3600, 900_000.0, 60, 300, 70.0))
        // An hour at FTP is a load of 100: 300 W for 3600 s.
        assertEquals(1080, Calories.planned("Ride", 3600, null, 100, 300, 70.0))
        assertEquals(350, Calories.planned("WeightTraining", 3600, null, 20, 300, 70.0))
        // A work figure that nobody could ride is not believed.
        assertEquals(1080, Calories.planned("Ride", 3600, 9_000.0, 100, 300, 70.0))
        assertEquals(0, Calories.planned("Ride", 0, null, null, null, 70.0))
    }

    @Test fun `planned training counts until it is done, then the real value takes its place`() {
        val rules = EnergyRules(PERSON)
        val meals = listOf(food(200, Moment.ACTIVITY), food(800, Moment.DAY))
        val morning = DayView.of(DAY, DaySnapshot(DAY, at(8), planned = listOf(gym)), meals, rules)
        assertEquals(1980, morning.baseKcal)
        assertEquals(2330, morning.spentKcal)
        assertEquals(1330, morning.remainingKcal)
        assertFalse(morning.showsDiagram)

        val evening = DayView.of(
            DAY,
            DaySnapshot(
                DAY,
                at(20),
                activities = listOf(onStrava("77", at(18), 3300, "WeightTraining", 320)),
                planned = listOf(gym.copy(done = true)),
            ),
            meals,
            rules,
        )
        assertEquals(2300, evening.spentKcal)
        assertEquals(1300, evening.remainingKcal)
        assertEquals(350, evening.plannedKcal)
        assertTrue(evening.showsDiagram)
    }

    @Test fun `the goal and overeating show in what is left`() {
        val view = DayView.of(DAY, null, listOf(food(3000, Moment.DAY)), EnergyRules(PERSON, 1.2, -300))
        assertEquals(1680 - 3000, view.remainingKcal)
    }

    @Test fun `yesterday's data does not pass for today's`() {
        val old = DaySnapshot(DAY.minusDays(1), at(8).minusDays(1), listOf(onIntervals("i1", at(9), 3600)))
        val view = DayView.of(DAY, old, emptyList(), EnergyRules(PERSON))
        assertEquals(0, view.doneSec)
        assertNull(view.fetchedAt)
    }

    @Test fun `without a full profile nothing is invented`() {
        val view = DayView.of(DAY, null, emptyList(), EnergyRules(PERSON.copy(weightKg = null)))
        assertNull(view.remainingKcal)
    }

    @Test fun `blocks average the trace and skip gaps`() {
        assertEquals(listOf(150, 300), toBlocks(listOf(100.0, 200.0, null, 300.0), 2))
        assertEquals(listOf(5), toBlocks(listOf(5.0), 60))
        assertEquals(emptyList<Int>(), toBlocks(emptyList(), 60))
    }
}
