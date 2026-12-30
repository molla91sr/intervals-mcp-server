package app.kcalwatch.ui

import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import app.kcalwatch.core.Body
import app.kcalwatch.core.Sex
import app.kcalwatch.data.Http
import app.kcalwatch.data.HttpException
import app.kcalwatch.data.IntervalsApi
import app.kcalwatch.data.Store
import app.kcalwatch.data.StravaApi
import app.kcalwatch.data.StravaApp
import app.kcalwatch.data.StravaAuth
import app.kcalwatch.widget.KcalWidget
import app.kcalwatch.widget.Lcd
import app.kcalwatch.widget.RefreshWorker
import java.io.IOException
import java.time.DateTimeException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.UUID
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** The three accounts, and what the energy formula needs. */
class SettingsActivity : ComponentActivity() {
    private lateinit var store: Store
    private lateinit var kit: Kit
    private lateinit var stravaStatus: TextView
    private lateinit var profile: ProfileFields

    /** A dictation may have changed the weight while this screen was left open. */
    override fun onStart() {
        super.onStart()
        if (profile.shown != store.body) profile.show(store.body)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        kit = Kit(this)
        val body = kit.column()
        body.addView(kit.label("IMPOSTAZIONI", 22f, Lcd.CASE_TEXT))
        body.addView(intervals())
        body.addView(strava())
        body.addView(claude())
        body.addView(profile())
        body.addView(kit.button("Metti il widget nella schermata Home") { pin() })
        body.addView(kit.button("Fine") { finish() })
        kit.screen(this, body)
        receive(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    override fun onPause() {
        super.onPause()
        RefreshWorker.now(this)
    }

    // --- Intervals.icu ---

    private fun intervals(): LinearLayout = kit.glass().apply {
        addView(kit.title("1. Intervals.icu"))
        addView(kit.hint("Su intervals.icu apri Impostazioni, vai in fondo a Impostazioni sviluppatore e copia la chiave API."))
        val key = secretField("Chiave API di Intervals", store.intervalsKey != null)
        val status = kit.hint(if (store.configured) "Collegato." else "Non collegato.")
        addView(key)
        addView(kit.button("Salva e prova") {
            val value = key.text.toString().trim().ifEmpty { store.intervalsKey }
            if (value == null) {
                status.text = "Incolla prima la chiave."
                return@button
            }
            status.text = "Provo…"
            lifecycleScope.launch {
                status.text = try {
                    val athlete = IntervalsApi(Http(), value).athlete()
                    store.intervalsKey = value
                    key.setText("")
                    key.hint = SAVED
                    val known = store.body
                    store.body = Body(
                        weightKg = known.weightKg ?: athlete.icuWeight ?: athlete.weight,
                        heightCm = known.heightCm ?: athlete.heightCm,
                        birthDate = known.birthDate ?: athlete.birthDate?.let(::isoDate),
                        sex = known.sex ?: when (athlete.sex) {
                            "M" -> Sex.MALE
                            "F" -> Sex.FEMALE
                            else -> null
                        },
                    )
                    profile.show(store.body)
                    "Collegato. Controlla il profilo qui sotto."
                } catch (e: HttpException) {
                    if (e.status == 401 || e.status == 403) "Chiave non valida." else "Intervals risponde ${e.status}."
                } catch (_: IOException) {
                    "Nessuna connessione con Intervals."
                }
            }
        })
        addView(status)
    }

    // --- Strava ---

    private fun strava(): LinearLayout = kit.glass().apply {
        addView(kit.title("2. Strava"))
        addView(
            kit.hint(
                "Su strava.com/settings/api crea la tua applicazione. In \"Dominio di callback " +
                    "autorizzazione\" scrivi localhost. Poi copia qui ID client e segreto client.",
            ),
        )
        val id = kit.field("ID client", InputType.TYPE_CLASS_NUMBER)
        store.stravaApp?.let { id.setText(it.clientId) }
        val secret = secretField("Segreto client", store.stravaApp != null)
        stravaStatus = kit.hint(if (store.stravaTokens != null) "Collegato." else "Non collegato.")
        addView(id)
        addView(secret)
        addView(kit.button("Collega Strava") {
            val clientId = id.text.toString().trim()
            val clientSecret = secret.text.toString().trim().ifEmpty { store.stravaApp?.clientSecret.orEmpty() }
            if (clientId.isEmpty() || clientSecret.isEmpty()) {
                stravaStatus.text = "Servono ID client e segreto client."
                return@button
            }
            store.stravaApp = StravaApp(clientId, clientSecret)
            val state = UUID.randomUUID().toString()
            store.stravaState = state
            openPage(StravaAuth.authorizeUrl(clientId, state).toString())
        })
        addView(stravaStatus)

        val base = kit.field("Indirizzo API di Strava", InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_CLASS_TEXT)
        base.setText(store.stravaBase)
        addView(kit.hint("Indirizzo dell'API. Strava ha annunciato un cambio per il 2027: modificalo solo con quello ufficiale."))
        addView(base)
        addView(kit.button("Salva indirizzo") {
            val url = base.text.toString().trim().let { if (it.endsWith("/") || it.isEmpty()) it else "$it/" }
            val parsed = url.ifEmpty { StravaApi.DEFAULT_BASE }.toHttpUrlOrNull()
            // The access token goes there, so it has to be Strava, over an encrypted connection.
            val isStrava = parsed != null && parsed.isHttps &&
                (parsed.host == "strava.com" || parsed.host.endsWith(".strava.com"))
            if (isStrava) {
                store.stravaBase = url
                base.setText(store.stravaBase)
                stravaStatus.text = "Indirizzo salvato."
            } else {
                stravaStatus.text = "Deve iniziare con https:// ed essere un indirizzo strava.com."
            }
        })
    }

    /** Strava sends the person back here with a code that is good for one exchange. */
    private fun receive(intent: Intent?) {
        val answer = intent?.data ?: return
        if (answer.scheme != "kcalwatch") return
        intent.data = null
        val expected = store.stravaState
        store.stravaState = null
        val app = store.stravaApp
        val code = answer.getQueryParameter("code")
        when {
            expected == null || app == null || answer.getQueryParameter("state") != expected ->
                stravaStatus.text = "Risposta di Strava non riconosciuta. Riprova."
            code == null -> stravaStatus.text = "Accesso a Strava negato."
            answer.getQueryParameter("scope").orEmpty().split(",", " ").none { it.startsWith("activity:read") } ->
                stravaStatus.text = "Manca il permesso di leggere le attività. Riprova e lascialo attivo."
            else -> {
                stravaStatus.text = "Collego…"
                lifecycleScope.launch {
                    stravaStatus.text = try {
                        store.stravaTokens = StravaAuth(Http()).exchange(app, code)
                        "Collegato."
                    } catch (e: HttpException) {
                        "Strava rifiuta il collegamento (${e.status}). Controlla ID e segreto."
                    } catch (_: IOException) {
                        "Nessuna connessione con Strava."
                    }
                }
            }
        }
    }

    // --- Claude ---

    private fun claude(): LinearLayout = kit.glass().apply {
        addView(kit.title("3. Claude (facoltativo)"))
        addView(
            kit.hint(
                "Senza chiave i pasti si calcolano sul telefono, con una tabella di oltre 200 alimenti " +
                    "comuni: gratis, ma più approssimativo. Con una chiave API di platform.claude.com " +
                    "li calcola Claude, che capisce qualunque piatto e si paga a consumo. In quel " +
                    "caso a Claude va tutto il testo che detti, anche su peso e salute.",
            ),
        )
        val key = secretField(CLAUDE_KEY, store.claudeKey != null)
        val withoutKey = "Nessuna chiave: calcola il telefono."
        val status = kit.hint(if (store.claudeKey != null) "Chiave salvata." else withoutKey)
        addView(key)
        addView(kit.button("Salva") {
            val value = key.text.toString().trim()
            if (value.isEmpty()) {
                status.text = "Incolla prima la chiave."
            } else {
                store.claudeKey = value
                key.setText("")
                key.hint = SAVED
                status.text = "Chiave salvata. Prova il tasto Detta."
            }
        })
        addView(kit.button("Rimuovi la chiave") {
            store.claudeKey = null
            key.setText("")
            key.hint = CLAUDE_KEY
            status.text = withoutKey
        })
        addView(status)
    }

    // --- profile ---

    private class ProfileFields(
        val weight: EditText,
        val height: EditText,
        val birth: EditText,
        val sex: RadioGroup,
        val male: RadioButton,
        val female: RadioButton,
    ) {
        /** What the fields were last filled with. */
        var shown: Body? = null
            private set

        fun show(body: Body) {
            shown = body
            weight.setText(plain(body.weightKg))
            height.setText(plain(body.heightCm))
            birth.setText(body.birthDate?.format(DATE).orEmpty())
            when (body.sex) {
                Sex.MALE -> sex.check(male.id)
                Sex.FEMALE -> sex.check(female.id)
                null -> sex.clearCheck()
            }
        }
    }

    private fun profile(): LinearLayout = kit.glass().apply {
        addView(kit.title("4. Profilo"))
        val decimal = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        fun named(name: String, field: EditText): EditText {
            addView(kit.hint(name))
            addView(field)
            return field
        }
        val weight = named("Peso in kg", kit.field("70", decimal))
        val height = named("Altezza in cm", kit.field("175", decimal))
        val birth = named("Data di nascita", kit.field("gg/mm/aaaa", InputType.TYPE_CLASS_DATETIME or InputType.TYPE_DATETIME_VARIATION_DATE))
        val male = choice("Uomo")
        val female = choice("Donna")
        val sex = group(male, female)
        addView(kit.hint("Sesso (serve alla formula del metabolismo)"))
        addView(sex)
        profile = ProfileFields(weight, height, birth, sex, male, female).also { it.show(store.body) }

        addView(kit.hint("Vita quotidiana, senza gli allenamenti"))
        val lifestyles = listOf(1.2 to "Sedentaria", 1.375 to "Leggermente attiva", 1.55 to "Attiva")
        val lifestyle = lifestyles.map { (value, name) -> choice(name) to value }
        val lifestyleGroup = group(*lifestyle.map { it.first }.toTypedArray())
        lifestyleGroup.check(lifestyle.minBy { kotlin.math.abs(it.second - store.lifestyle) }.first.id)
        addView(lifestyleGroup)

        addView(kit.hint("Obiettivo"))
        val goals = listOf(-300 to "Calare piano (-300 kcal)", 0 to "Mantenere", 300 to "Crescere (+300 kcal)")
            .map { (value, name) -> choice(name) to value }
        val goalGroup = group(*goals.map { it.first }.toTypedArray())
        goalGroup.check(goals.minBy { kotlin.math.abs(it.second - store.goal) }.first.id)
        addView(goalGroup)

        val gym = named("Palestra, intensità in MET (5 = media, 3,5 = prudente)", kit.field("5", decimal))
        gym.setText(plain(store.gymMet))

        val status = kit.hint("")
        addView(kit.button("Salva profilo") {
            val body = Body(
                weightKg = weight.decimal(30.0..250.0),
                heightCm = height.decimal(120.0..230.0),
                birthDate = parseDate(birth.text.toString()),
                sex = when (sex.checkedRadioButtonId) {
                    male.id -> Sex.MALE
                    female.id -> Sex.FEMALE
                    else -> null
                },
            )
            val met = gym.decimal(1.0..15.0)
            if (!body.complete || met == null) {
                status.text = "Controlla i valori: ne manca uno o è fuori scala."
                return@button
            }
            store.body = body
            store.gymMet = met
            store.lifestyle = lifestyle.first { it.first.id == lifestyleGroup.checkedRadioButtonId }.second
            store.goal = goals.first { it.first.id == goalGroup.checkedRadioButtonId }.second
            KcalWidget.redraw(this@SettingsActivity)
            status.text = "Profilo salvato."
        })
        addView(status)
    }

    // --- pieces ---

    private fun secretField(name: String, saved: Boolean): EditText =
        kit.field(name, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
            .apply { if (saved) hint = SAVED }

    private fun choice(name: String) = RadioButton(this).apply {
        id = android.view.View.generateViewId()
        text = name
        textSize = 16f
        typeface = androidx.core.content.res.ResourcesCompat.getFont(context, app.kcalwatch.R.font.atkinson_bold)
        setTextColor(Lcd.INK)
        buttonTintList = android.content.res.ColorStateList.valueOf(Lcd.INK)
        minHeight = kit.dp(44)
    }

    private fun group(vararg choices: RadioButton) = RadioGroup(this).apply { choices.forEach(::addView) }

    private fun EditText.decimal(range: ClosedFloatingPointRange<Double>): Double? =
        text.toString().trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in range }

    private fun parseDate(text: String): LocalDate? = try {
        LocalDate.parse(text.trim().replace('-', '/').replace('.', '/'), DATE)
            .takeIf { it.isBefore(LocalDate.now()) && it.year > 1900 }
    } catch (_: DateTimeParseException) {
        null
    }

    private fun isoDate(text: String): LocalDate? = try {
        LocalDate.parse(text.take(10))
    } catch (_: DateTimeException) {
        null
    }

    private fun openPage(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "Nessun browser trovato", Toast.LENGTH_LONG).show()
        }
    }

    private fun pin() {
        val manager = getSystemService(AppWidgetManager::class.java)
        val widget = ComponentName(this, KcalWidget::class.java)
        if (!manager.isRequestPinAppWidgetSupported || !manager.requestPinAppWidget(widget, null, null)) {
            Toast.makeText(this, "Tieni premuto sulla schermata Home, poi Widget, Kcal Watch", Toast.LENGTH_LONG).show()
        }
    }

    private companion object {
        const val CLAUDE_KEY = "Chiave API di Claude"
        const val SAVED = "Salvata (incolla per cambiarla)"
        fun plain(value: Double?) = value?.let { if (it % 1.0 == 0.0) "${it.toInt()}" else "$it".replace('.', ',') }.orEmpty()
        val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d/M/yyyy")
    }
}
