package app.kcalwatch.voice

import app.kcalwatch.core.Dictation
import app.kcalwatch.core.Macros
import app.kcalwatch.core.Measure
import app.kcalwatch.data.Outbox
import app.kcalwatch.data.Outgoing
import app.kcalwatch.data.Store
import java.time.LocalDate

/** Turns what was said into saved data, without asking anything. */
class Recorder(
    private val store: Store,
    private val today: LocalDate = LocalDate.now(),
    private val outbox: Outbox = Outbox(store, today),
    private val claude: (String) -> ClaudeReader = ::ClaudeReader,
) {
    suspend fun record(spoken: String): Report {
        if (spoken.isBlank()) return Report("NON HO SENTITO NULLA", note = "Tocca DETTA e parla. Tocca STOP quando hai finito.")
        val key = store.claudeKey
        var problem = ""
        val said = if (key == null) {
            PhoneReader.read(spoken)
        } else {
            try {
                claude(key).read(spoken)
            } catch (e: ReadingException) {
                // The phone's own estimate is better than losing what was said.
                problem = "${e.message} "
                PhoneReader.read(spoken)
            }
        }
        return save(said, spoken).let { it.copy(note = (problem + it.note).trim()) }
    }

    private suspend fun save(said: Dictation, spoken: String): Report {
        if (said.undo) {
            val gone = store.undoFood(today)
            return if (gone.isEmpty()) Report("NIENTE DA ANNULLARE") else Report.undone(gone)
        }
        val missed = if (said.unknown.isEmpty()) "" else "Non riconosciuto: ${said.unknown.joinToString(", ")}. "
        if (said.isEmpty) return Report("NON HO CAPITO", note = missed + said.note.ifBlank { "Ho sentito: $spoken" })

        if (said.foods.isNotEmpty()) store.addFood(today, said.foods)
        val body = store.body
        store.body = body.copy(
            weightKg = said.measures[Measure.WEIGHT] ?: body.weightKg,
            heightCm = said.measures[Measure.HEIGHT] ?: body.heightCm,
        )
        val shared = said.measures.filterKeys { it.field != null }
        val outgoing = buildList {
            if (shared.isNotEmpty()) add(Outgoing(today, values = shared))
            if (said.health.isNotEmpty()) add(Outgoing(today, note = said.health))
            said.efforts.forEach { add(Outgoing(today, effort = it)) }
        }
        outbox.add(outgoing)
        val sent = outgoing.isEmpty() || outbox.send(store.snapshot?.takeIf { it.date == today }?.activities.orEmpty())

        val lines = said.foods.map { "${it.name}, ${it.quantity}" to "${it.kcal} kcal" } +
            said.measures.map { (measure, value) -> measure.label to measure.show(value) } +
            said.efforts.map { it.show() to "" } +
            listOfNotNull(said.health.takeIf { it.isNotEmpty() }?.let { it to "" })
        val today = if (said.foods.isNotEmpty() && YESTERDAY.containsMatchIn(spoken)) "Contato nella giornata di oggi. " else ""
        val waiting = if (sent) "" else "Intervals lo riceve al prossimo aggiornamento. "
        return Report(
            title = if (said.foods.isEmpty()) "SALVATO" else "SALVATE ${said.foods.sumOf { it.kcal }} KCAL",
            lines = lines,
            macros = said.foods.mapNotNull { it.macros }.takeIf { it.isNotEmpty() }?.reduce(Macros::plus),
            note = missed + today + waiting + said.note,
            canUndo = said.foods.isNotEmpty(),
        )
    }

    private companion object {
        val YESTERDAY = Regex("""\bieri\b""", RegexOption.IGNORE_CASE)
    }
}
