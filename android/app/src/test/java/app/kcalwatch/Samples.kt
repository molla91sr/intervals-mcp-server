package app.kcalwatch

import app.kcalwatch.core.Activity
import app.kcalwatch.core.Body
import app.kcalwatch.core.Sex
import app.kcalwatch.core.Source
import java.time.LocalDate
import java.time.LocalDateTime

/** Made-up data in the shapes that both sites really send. */
val DAY: LocalDate = LocalDate.of(2026, 3, 14)
val PERSON = Body(weightKg = 70.0, heightCm = 180.0, birthDate = LocalDate.of(1990, 1, 1), sex = Sex.MALE)

fun at(hour: Int, minute: Int = 0, second: Int = 0): LocalDateTime = DAY.atTime(hour, minute, second)

fun onIntervals(id: String, start: LocalDateTime, seconds: Int, sport: String = "VirtualRide", kcal: Int? = 500) =
    Activity(id, setOf(Source.INTERVALS), id, sport, start, seconds, seconds, kcal)

fun onStrava(id: String, start: LocalDateTime, seconds: Int, sport: String = "VirtualRide", kcal: Int? = null) =
    Activity(id, setOf(Source.STRAVA), id, sport, start, seconds, seconds, kcal, stravaId = id)

fun shell(stravaId: String, start: LocalDateTime) =
    Activity(stravaId, setOf(Source.INTERVALS), "Attività", "", start, 0, 0, stravaId = stravaId, shell = true)
