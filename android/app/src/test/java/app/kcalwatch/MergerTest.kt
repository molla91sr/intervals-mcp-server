package app.kcalwatch

import app.kcalwatch.core.ActivityMerger
import app.kcalwatch.core.PlanMatcher
import app.kcalwatch.core.PlannedWorkout
import app.kcalwatch.core.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MergerTest {
    @Test fun `the same ride on both sites counts once`() {
        val merged = ActivityMerger.merge(
            listOf(onIntervals("i1", at(9), 3600)),
            listOf(onStrava("77", at(9, 0, 4), 3605)),
        )
        val only = merged.single()
        assertEquals("i1", only.id)
        assertEquals("77", only.stravaId)
        assertEquals(setOf(Source.INTERVALS, Source.STRAVA), only.sources)
        assertEquals(3600, only.movingSec)
    }

    @Test fun `what is on one site only still counts`() {
        val merged = ActivityMerger.merge(
            listOf(onIntervals("i1", at(7), 1800)),
            listOf(onStrava("77", at(18), 3300, "WeightTraining")),
        )
        assertEquals(listOf("i1", "77"), merged.map { it.id })
        assertEquals(5100, merged.sumOf { it.movingSec })
    }

    @Test fun `an empty shell from Strava is filled in, not doubled`() {
        val merged = ActivityMerger.merge(
            listOf(shell("77", at(18))),
            listOf(onStrava("77", at(18), 3300, "WeightTraining")),
        )
        val only = merged.single()
        assertFalse(only.shell)
        assertEquals(3300, only.movingSec)
        assertEquals("WeightTraining", only.sport)
    }

    @Test fun `short rides one after the other pair up one to one`() {
        val starts = listOf(at(9, 0), at(9, 24), at(9, 44), at(10, 9))
        val merged = ActivityMerger.merge(
            starts.mapIndexed { i, start -> onIntervals("i$i", start, 1200) },
            starts.mapIndexed { i, start -> onStrava("$i", start, 1201) }.reversed(),
        )
        assertEquals(4, merged.size)
        assertEquals(listOf("0", "1", "2", "3"), merged.map { it.stravaId })
    }

    @Test fun `two devices that start apart but overlap are one ride`() {
        val merged = ActivityMerger.merge(
            listOf(onIntervals("i1", at(9, 0), 7200)),
            listOf(onStrava("77", at(9, 12), 6400)),
        )
        assertEquals(1, merged.size)
    }

    @Test fun `a short warm-up inside the time of a long ride stays apart`() {
        val merged = ActivityMerger.merge(
            listOf(onIntervals("i1", at(9, 0), 7200)),
            listOf(onStrava("77", at(9, 2), 600, "Walk")),
        )
        assertEquals(2, merged.size)
    }

    @Test fun `two activities of one site are never joined`() {
        val twice = listOf(onIntervals("i1", at(9), 3600), onIntervals("i2", at(9), 3600))
        assertEquals(2, ActivityMerger.merge(twice, emptyList()).size)
        assertEquals(2, ActivityMerger.merge(twice, listOf(onStrava("77", at(9), 3600))).size)
    }

    private fun planned(id: String, sport: String) = PlannedWorkout(id, id, sport, 3600, 400)

    @Test fun `a workout is done once an activity of its sport is there`() {
        val plan = listOf(planned("1", "Ride"), planned("2", "WeightTraining"))
        val ridden = PlanMatcher.match(plan, listOf(onIntervals("i1", at(9), 3600, "VirtualRide")))
        assertEquals(listOf(true, false), ridden.map { it.done })
    }

    @Test fun `one ride does not tick off two planned rides`() {
        val plan = listOf(planned("1", "Ride"), planned("2", "Ride"))
        val ride = onIntervals("i1", at(9), 3600).copy(pairedEventId = "2")
        val done = PlanMatcher.match(plan, listOf(ride))
        assertEquals(listOf(false, true), done.map { it.done })
    }

    @Test fun `the pair made by Intervals wins over the sport`() {
        val done = PlanMatcher.match(
            listOf(planned("1", "Run")),
            listOf(onIntervals("i1", at(9), 3600, "Walk").copy(pairedEventId = "1")),
        )
        assertTrue(done.single().done)
    }
}
