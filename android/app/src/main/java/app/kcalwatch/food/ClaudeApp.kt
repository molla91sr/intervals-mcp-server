package app.kcalwatch.food

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import app.kcalwatch.core.LocalDateSerializer
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.random.Random
import kotlinx.serialization.Serializable

/** A dictation that was handed to the Claude app and waits for the answer to be copied. */
@Serializable
data class OpenQuestion(
    /** Comes back in the answer, so that an old answer cannot be saved a second time. */
    val code: String,
    val words: String,
    /** The day of the meal, also if the answer arrives after midnight. */
    @Serializable(with = LocalDateSerializer::class) val day: LocalDate,
    val time: String,
    val askedAt: Long,
)

/** Works without an API key: the person's own Claude app answers, and the clipboard brings it back. */
object ClaudeApp {
    const val PACKAGE = "com.anthropic.claude"
    private val CLOCK = DateTimeFormatter.ofPattern("HH:mm")
    private val CODE = Regex(""""codice"\s*:\s*"?(\d{4})""")
    private const val MARK = "<dettatura>"

    fun question(words: String, now: LocalDateTime = LocalDateTime.now()) = OpenQuestion(
        code = Random.nextInt(1000, 10_000).toString(),
        words = words,
        day = now.toLocalDate(),
        time = now.format(CLOCK),
        askedAt = System.currentTimeMillis(),
    )

    fun prompt(question: OpenQuestion): String = """
        |${FoodEstimator.RULES}
        |
        |Ora: ${question.time}
        |$MARK
        |${question.words}
        |</dettatura>
        |
        |Basta una stima: non cercare sul web e non usare altri strumenti. Rispondi solo con un blocco
        |di codice JSON, senza altro testo, in questa forma ("momento" vale "attivita" o "giornata"):
        |
        |{"codice": "${question.code}", "voci": [{"alimento": "...", "quantita": "...", "kcal": numero intero, "momento": "..."}], "nota": "..."}
    """.trimMargin()

    /** The Claude app if it takes shared text, else its web address, which the app may open too. */
    fun intent(question: OpenQuestion, packages: PackageManager): Intent {
        val text = prompt(question)
        val share = Intent(Intent.ACTION_SEND).setType("text/plain").setPackage(PACKAGE)
            .putExtra(Intent.EXTRA_TEXT, text)
        val page = Uri.parse("https://claude.ai/new").buildUpon().appendQueryParameter("q", text).build()
        val intent = if (share.resolveActivity(packages) != null) share else Intent(Intent.ACTION_VIEW, page)
        // In a task of its own, so that the way back never ends in the middle of Claude.
        return intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** Null if the text is no answer at all. An answer that cannot be used says why. */
    fun read(text: String, question: OpenQuestion): FoodEstimate? {
        if (MARK in text) return null
        val from = text.indexOf('{')
        val to = text.lastIndexOf('}')
        if (from < 0 || to < from) return null
        val json = text.substring(from, to + 1)
        val code = CODE.find(json)?.groupValues?.get(1) ?: return null
        if (code != question.code) {
            throw FoodException("Questa risposta è di un'altra richiesta. Copia l'ultima di Claude.")
        }
        // Without the API's fixed form the word may come back in its usual spelling.
        return FoodEstimator.parse(json.replace("\"attività\"", "\"attivita\""))
    }
}
