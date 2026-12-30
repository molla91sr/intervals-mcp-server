package app.kcalwatch.voice

import app.kcalwatch.core.Dictation
import app.kcalwatch.core.Effort
import app.kcalwatch.core.FoodEntry
import app.kcalwatch.core.Measure
import app.kcalwatch.core.Moment
import java.text.Normalizer
import java.util.UUID
import kotlin.math.roundToInt

/**
 * Understands a dictation in Italian on the phone alone: no key, no cost, no network. It knows the
 * foods of [FoodTable] and the usual ways to say a weight, a night's sleep or an effort. What it
 * does not know it reports, rather than guess.
 */
object PhoneReader {
    fun read(spoken: String): Dictation {
        val raw = Spoken(clean(spoken))
        if (UNDO.containsMatchIn(raw.rest)) return Dictation(undo = true)
        val health = health(raw)
        val text = Spoken(plain(raw.rest))
        val measures = BodyWords.measures(text)
        val efforts = BodyWords.efforts(text)
        text.drop(NOT_EATEN)
        val (foods, unknown) = FoodWords(text.rest).read()
        return Dictation(
            foods = foods,
            measures = measures,
            efforts = efforts,
            health = health,
            note = if (foods.isEmpty()) "" else "Stima del telefono, con porzioni tipiche dove manca la quantità.",
            unknown = unknown,
        )
    }

    /** Symptoms, medicines and rest are kept word for word, each on its own. */
    private fun health(text: Spoken): String {
        val found = mutableListOf<String>()
        text.take(NOTE)?.let { found += it.groupValues[1].trim() }
        HEALTH.findAll(text.rest).forEach { found += it.value.trim() }
        text.drop(HEALTH)
        return found.joinToString(", ")
    }

    private const val PART = """(?:alla|allo|alle|agli|al|ai|all'|nella|nel|di|a)\s?\w+(?: (?:destr|sinistr)\w+)?"""
    private val UNDO = Regex("""^\s*(?:annulla|cancella|elimina|togli)\b(?:[\s']+(?:l|lo|il|la|tutto|ultim\w+|pasto|dettatura|inserimento|voce))*[\s.]*$""")
    private val NOTE = Regex("""\b(?:annota|nota|appunto)(?: che|:)? (.+)$""")
    private val HEALTH = Regex(
        """\b(?:(?:ho|avevo|sento|sono|un po'? di|un|una|forte|leggero|leggera|di nuovo|ancora)\s+)*""" +
            """(?:mal di \w+|dolor(?:e|i|ino) $PART|febbre(?: a \d+(?:[.,]\d+)?)?|raffreddore|raffreddat[oa]|tosse|nausea|""" +
            """crampi(?: $PART)?|influenza|influenzat[oa]|malat[oa]|vertigini|giramenti di testa|fastidio $PART|tendinite|contrattura|vesciche|""" +
            """(?:mi )?(?:fa|fanno) male (?:il |lo |la |i |gli |le |l'|un |una )?\w+(?: (?:destr|sinistr)\w+)?|""" +
            """(?:preso|presa|prendo) (?:un'|un |una |l'|il |la |lo )?(?:tachipirina|aspirina|oki|ibuprofene|brufen|moment|paracetamolo|voltaren|antibiotico|antinfiammatorio|antistaminico)|""" +
            """(?:giorno|giornata) di riposo|riposo (?:completo|totale|assoluto)|""" +
            """(?:mi sono )?svegliat[oa] (?:\w+ volte|spesso|presto|tardi|nella notte)|(?:sonnellino|pennichella|riposino)(?: di \w+ (?:minuti|ore|ora))?)(?!\w)""",
    )

    /** "Senza zucchero" and "non ho mangiato la pasta" name foods that do not count. */
    private val NOT_EATEN = Regex(
        """\bsenza (?:il |lo |la |l |i |gli |le )?\w+|\bniente \w+|""" +
            """\bnon (?:ho )?(?:mangiato|preso|bevuto|fatto|messo|c'era)\b.*?(?=[,.;]|\b(?:ma|solo|poi|però|invece|e ho)\b|$)""",
    )

    private val SPACES = Regex("""\s+""")
    private val ELISION = Regex("""\b(d|l|dell|all|nell|sull|dall|quell|c|m|mezz)'(?=\p{L})""")

    // Building an expression is slow on a phone, so each one is built once.
    private val BEFORE_NUMBERS = listOf(
        Regex("""(\d)\s*,\s*(\d)""") to "$1.$2",
        Regex("""\b1/2\b|½""") to "0.5",
        Regex("""\bun po'?(?!\w)""") to "poco",
        Regex("""\bun'""") to "un ",
    )
    private val AFTER_NUMBERS = listOf(
        Regex("""(\d+) virgola (\d+)""") to "$1.$2",
        Regex("""\b1 quarto\b""") to "0.25",
        Regex("""\b3 quarti\b""") to "0.75",
        Regex("""\b1 terzo\b""") to "0.33",
        Regex("""\b1 (10|12|2)\b(?= (?:di\b|\p{L}))""") to "$1",
        Regex("""(\d+) (kg|chili|chilo|ore|ora|etti|etto|litri|litro)\s+e 0\.5\b""") to "$1.5 $2",
        Regex("""(\d+)\s+e 0\.5\b""") to "$1.5",
        Regex("""(\d+) (kg|chili) e (\d)(?:00)?(?: grammi| etti)?\b(?! (?:di|ore))""") to "$1.$3 $2",
        Regex("""\bpesat[aoie] (?:a |da )?(?:crud|cott)[aoie]\b|\b(?:a|da) (?:crud[oa]|cott[oa])\b""") to " ",
        SPACES to " ",
    )

    private fun clean(spoken: String) =
        spoken.lowercase().replace('’', '\'').replace("\n", " . ").replace(SPACES, " ").trim()

    /** Digits for words, and one spelling for what can be said in several ways. */
    internal fun plain(spoken: String): String {
        var text = clean(spoken)
        for ((pattern, by) in BEFORE_NUMBERS) text = text.replace(pattern, by)
        text = text.replace(ELISION) {
            when (it.groupValues[1]) { "d" -> "di "; "mezz" -> "mezzo "; else -> it.groupValues[1] + " " }
        }
        text = Numbers.toDigits(text)
        for ((pattern, by) in AFTER_NUMBERS) text = text.replace(pattern, by)
        return text.trim()
    }

    /** Gets the food table ready while the person still speaks. */
    fun prepare() = FoodWords.prepare()
}

/** The text that is still to be understood. What has been understood leaves a pause behind. */
internal class Spoken(var rest: String) {
    /** The first match, taken out of the text. */
    fun take(pattern: Regex): MatchResult? = pattern.find(rest)?.also { rest = rest.replaceRange(it.range, " , ") }

    fun drop(pattern: Regex) {
        rest = pattern.replace(rest, " , ")
    }
}

/** "centocinquanta" is 150. */
internal object Numbers {
    private val ones = mapOf(
        "zero" to 0, "uno" to 1, "due" to 2, "tre" to 3, "tré" to 3, "quattro" to 4, "cinque" to 5, "sei" to 6,
        "sette" to 7, "otto" to 8, "nove" to 9, "dieci" to 10, "undici" to 11, "dodici" to 12, "tredici" to 13,
        "quattordici" to 14, "quindici" to 15, "sedici" to 16, "diciassette" to 17, "diciotto" to 18, "diciannove" to 19,
    )
    private val tens = mapOf(
        "venti" to 20, "trenta" to 30, "quaranta" to 40, "cinquanta" to 50, "sessanta" to 60, "settanta" to 70,
        "ottanta" to 80, "novanta" to 90,
    )

    fun of(word: String): Int? {
        ones[word]?.let { return it }
        val hundred = word.indexOf("cento")
        if (hundred >= 0) {
            val head = word.take(hundred)
            val times = if (head.isEmpty()) 1 else ones[head]?.takeIf { it in 2..9 } ?: return null
            val tail = word.drop(hundred + 5)
            return times * 100 + if (tail.isEmpty()) 0 else of(tail)?.takeIf { it < 100 } ?: return null
        }
        for ((name, value) in tens) {
            if (word == name) return value
            // "ventuno" and "ventotto" lose a vowel.
            for (stem in listOf(name, name.dropLast(1))) {
                if (word.startsWith(stem)) ones[word.drop(stem.length)]?.takeIf { it in 1..9 }?.let { return value + it }
            }
        }
        return null
    }

    private val WORD = Regex("""\p{L}+""")

    fun toDigits(text: String): String = WORD.replace(text) { digits(it.value) }

    fun digits(word: String): String = of(word)?.toString() ?: when (word) {
        "mezzo", "mezza", "metà" -> "0.5"
        "un", "una" -> "1"
        "paio" -> "2"
        "decina" -> "10"
        "dozzina" -> "12"
        else -> word
    }
}

/** Weight, sleep, marks and efforts. */
internal object BodyWords {
    private const val NUMBER = """(\d{1,3}(?:\.\d+)?)"""

    fun measures(text: Spoken): Map<Measure, Double> {
        val found = linkedMapOf<Measure, Double>()
        fun put(measure: Measure, value: Double?) {
            if (value != null && value in measure.range) found[measure] = value
        }
        fun number(pattern: String) = text.take(Regex(pattern))?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }?.toDoubleOrNull()

        put(Measure.BODY_FAT, number("""\b(?:massa grassa|grasso corporeo)\D{0,15}$NUMBER(?: ?(?:%|per ?cento))?"""))
        put(Measure.HRV, number("""\b(?:h ?r ?v|variabilità(?: cardiaca)?)\D{0,12}$NUMBER(?: millisecondi| ms)?"""))
        put(Measure.RESTING_HR, number("""\b(?:battiti|frequenza|cuore|pulsazioni|fc)[^\d,.]{0,20}(?:riposo|risveglio)[^\d,.]{0,12}$NUMBER(?: battiti| bpm)?"""))
        put(Measure.RESTING_HR, number("""\b$NUMBER (?:battiti|bpm|pulsazioni) a riposo"""))
        put(Measure.SPO2, number("""\b(?:saturazione|ossigeno|spo2)[^\d,.]{0,12}$NUMBER(?: ?(?:%|per ?cento))?"""))
        text.take(Regex("""\bpressione[^\d,.]{0,15}(\d{2,3}) ?(?:su|/|e|-) ?(\d{2,3})"""))?.let {
            put(Measure.SYSTOLIC, it.groupValues[1].toDouble())
            put(Measure.DIASTOLIC, it.groupValues[2].toDouble())
        }
        text.take(Regex("""\b(?:altezza|alt[oa])[^\d,.]{0,8}(\d) ?(?:\.|metr[oi]|m)(?: e)? ?(\d{2})\b"""))?.let {
            put(Measure.HEIGHT, it.groupValues[1].toDouble() * 100 + it.groupValues[2].toDouble())
        } ?: put(Measure.HEIGHT, number("""\b(?:altezza|alt[oa])[^\d,.]{0,8}(\d{3})(?: ?(?:cm|centimetri))?"""))
        // "69 e 8" is 69.8, but "70 e 2 uova" is not 70.2.
        text.rest = text.rest.replace(Regex("""\b(pes(?:o|avo|at[oa])\b[^\d,.]{0,30}\d{2,3}) e (\d)(?=\s*(?:[,.;]|$|kg\b|chili\b))"""), "$1.$2")
        put(
            Measure.WEIGHT,
            number("""\b(?:peso|pesavo|pesat[oa]|bilancia)\b[^\d,.]{0,30}$NUMBER ?(?:kg|chili|chilogrammi)\b""")
                ?: number("""\b(?:peso|pesavo|pesat[oa])(?: (?:di|oggi|stamattina|stamani|attuale|corporeo|è|e|sono|a|adesso|ora|sceso|salito|arrivato|circa))* $NUMBER\b(?! ?(?:g|gr|grammi|ml|etti|ore)\b)""")
                ?: number("""\bsono (?:a |sceso a |salito a |arrivato a )?$NUMBER ?(?:kg|chili)\b"""),
        )

        put(Measure.SLEEP_SCORE, number("""\bpunteggio (?:del )?sonno[^\d,.]{0,10}$NUMBER"""))
        // How well and how long are often said in one breath: "ho dormito male 5 ore".
        val quality = SLEPT.find(text.rest)?.value
        if (quality != null) put(Measure.SLEEP_QUALITY, mark(quality, SLEPT_MARKS))
        text.take(Regex("""\b(?:ho )?(?:dormito|dormo|sonno)[^\d,.]{0,30}$NUMBER ?or[ae](?: e (\d{1,2})(?: minuti)?)?"""))?.let {
            put(Measure.SLEEP, it.groupValues[1].toDouble() + (it.groupValues[2].toDoubleOrNull() ?: 0.0) / 60)
        }
        text.drop(SLEPT)
        for ((measure, pattern, marks) in MARKS) text.take(pattern)?.let { put(measure, mark(it.value, marks)) }
        return found
    }

    private fun mark(words: String, marks: List<Pair<String, Int>>): Double? =
        marks.firstOrNull { (word, _) -> Regex(word).containsMatchIn(words) }?.second?.toDouble()

    private val SLEPT = Regex(
        """\b(?:ho )?(?:dormito|sonno|riposato|qualità del sonno)(?: (?:è|e|stato|di|molto|abbastanza|davvero|poco|circa))*""" +
            """(?: \d{1,2}(?:\.\d+)? or[ae](?: e \d{1,2}(?: minuti)?)?)?,?(?: (?:ma|e|molto|abbastanza|davvero))* """ +
            """(?:benissimo|ottim[oa]|perfett\w+|bene|buon[oa]|così così|medi[oa]|discret\w+|normale|malissimo|pessim[oa]|male|scars[oa]|agitato|disturbato|poco)\b""",
    )
    private val SLEPT_MARKS =
        listOf("benissimo|ottim|perfett|molto bene" to 1, "così|abbastanza|medi|discret|normale" to 3, "bene|buon" to 2, "." to 4)

    /** Each mark from the most telling word down: "molto stanco" before "stanco". */
    private val MARKS: List<Triple<Measure, Regex, List<Pair<String, Int>>>> = listOf(
        Triple(
            Measure.SORENESS,
            Regex("""\b(?:(?:molti|forti|pochi|leggeri|nessun|qualche|ho) )*(?:dolori muscolari|dolore muscolare|gambe (?:molto |poco )?(?:doloranti|indolenzite)|indolenzit[oa])(?: (?:fort\w+|legger\w+|molto|medi))?"""),
            listOf("nessun" to 1, "legger|poch|qualche|poco" to 2, "fort|molt" to 4, "." to 3),
        ),
        Triple(
            Measure.STRESS,
            Regex("""\b(?:stress (?:molto )?(?:bass\w+|nullo|zero|0|medio|normale|alt\w+|elevat\w+)|(?:poco |molto |parecchio )?stressat[oa]|nessuno stress|(?:poco|tanto|molto) stress)\b"""),
            listOf("bass|nullo|zero|0|nessun" to 1, "medio|normale|poco" to 2, "molto|altissim|parecchio|tanto" to 4, "." to 3),
        ),
        Triple(
            Measure.MOOD,
            Regex("""\bumore (?:molto |è )?(?:ottimo|alto|buono|bello|normale|così così|medio|basso|cattivo|pessimo|nero|giù)\b|\bdi (?:buon|ottimo|cattivo|pessimo) umore\b"""),
            listOf("ottimo|alto" to 1, "buon|bello" to 2, "normale|così|medio" to 3, "." to 4),
        ),
        Triple(
            Measure.MOTIVATION,
            Regex("""\bmotivazione (?:molto |è )?(?:altissima|alta|massima|buona|media|normale|scarsa|bassa|zero|0|nulla)\b|\b(?:molto |poco |per niente )?motivat[oa]\b"""),
            listOf("altissima|alta|massima|molto" to 1, "poco|niente|scarsa|bassa|zero|0|nulla" to 4, "media|normale" to 3, "." to 2),
        ),
        Triple(
            Measure.FATIGUE,
            Regex("""\b(?:(?:mi sento|sono|ero) )?(?:(?:molto|poco|abbastanza|parecchio|davvero) )?(?:stanc[oa]|stanchissim[oa]|affaticat[oa]|esaust[oa]|distrutt[oa]|sfinit[oa]|fresc[oa] e riposat[oa]|riposat[oa]|riposatissim[oa])\b"""),
            listOf("riposat" to 1, "poco|abbastanza" to 2, "molto|parecchio|davvero|stanchissim|esaust|distrutt|sfinit" to 4, "." to 3),
        ),
    )

    fun efforts(text: Spoken): List<Effort> {
        val found = mutableListOf<Effort>()
        while (true) {
            val whole = text.rest
            val match = RPE.find(whole) ?: break
            val rpe = match.groupValues[1].toDouble().roundToInt().takeIf { it in 1..10 }
            // The sport can come before or after, but not beyond the next pause or number.
            val before = whole.take(match.range.first).takeLast(40).split(BREAK).last()
            val after = whole.drop(match.range.last + 1).take(30).split(BREAK).first()
            val kind = kindOf(match.value) ?: kindOf(after) ?: kindOf(before)
            text.take(RPE)
            if (rpe != null) found += Effort(rpe = rpe, kind = kind)
        }
        text.take(FEEL)?.let { match ->
            val words = match.value
            val feel = when {
                Regex("ottim|benissimo|fortissim").containsMatchIn(words) -> 1
                Regex("bene|buon").containsMatchIn(words) -> 2
                Regex("normal|così|medi").containsMatchIn(words) -> 3
                Regex("pessim|malissimo|vuot").containsMatchIn(words) -> 5
                else -> 4
            }
            if (found.isEmpty()) found += Effort(feel = feel) else found[0] = found[0].copy(feel = feel)
        }
        return found
    }

    private fun kindOf(words: String): String? = KINDS.entries.firstOrNull { (pattern, _) -> pattern.containsMatchIn(words) }?.value

    private val BREAK = Regex("""[,.;\d]""")
    private val RPE = Regex(
        """\b(?:(?:l )?(?:r ?p ?e|erre pi e|erre p e|sforzo percepito|fatica percepita|percezione dello sforzo|sforzo))\b[^\d,.;]{0,30}?(\d{1,2}(?:\.\d)?)(?: su 10| 10)?\b""",
    )
    private val FEEL = Regex(
        """\b(?:sensazion[ei]|gambe|mi sono sentit[oa]|mi sentivo)(?: (?:erano|in bici|sui rulli|molto|poco|davvero|durante|l|uscita|allenamento))* (?:ottim[ei]|benissimo|fortissim[oa]|bene|buon[ei]|normal[ei]|così così|medie|pessim[ei]|malissimo|vuot[eo]|male|pesanti|scars[ei]|fiacc[oa]|debole)\b""",
    )
    private val KINDS = linkedMapOf(
        Regex("""\b(?:palestra|pesi|forza|squat)\b""") to "palestra",
        Regex("""\b(?:corsa|correre|corso)\b""") to "corsa",
        Regex("""\b(?:nuoto|piscina|nuotata)\b""") to "nuoto",
        Regex("""\b(?:camminata|passeggiata)\b""") to "camminata",
        Regex("""\b(?:rulli|bici|zwift|pedalata|giro|bicicletta|mtb)\b""") to "bici",
    )
}

/** Foods with their quantities, and whether they were taken while training. */
internal class FoodWords(text: String) {
    private val tokens = tokenize(text)

    private class When(val at: Int, val end: Int, val moment: Moment)

    private class Hit(val food: Food, val at: Int, var count: Double?, var unit: String?, var size: Double = 1.0)

    fun read(): Pair<List<FoodEntry>, List<String>> {
        val hits = mutableListOf<Hit>()
        val moments = mutableListOf<When>()
        val unknown = mutableListOf<String>()
        var count: Double? = null
        var unit: String? = null
        var little = false
        var size = 1.0
        val meal = tokens.any { it in MEAL_WORDS }
        /** A quantity stands open, so the next word should be a food. */
        var open = false
        var i = 0
        while (i < tokens.size) {
            val word = tokens[i]
            val moment = momentAt(i)
            if (moment != null) {
                moments += When(i, i + moment.second, moment.first)
                i += moment.second
                count = null; unit = null; open = false
                continue
            }
            val number = word.toDoubleOrNull()
            val match = if (number == null) match(i) else null
            when {
                number != null -> {
                    val next = tokens.getOrNull(i + 1)
                    val name = next?.let { UNITS[it] }
                    val last = hits.lastOrNull()
                    // "2 hamburger da 100 grammi"
                    if (name != null && name in WEIGHTS && last != null && tokens[i - 1] == "da" && last.unit !in WEIGHTS) {
                        last.count = (last.count ?: 1.0) * number
                        last.unit = name
                        i += 2
                        continue
                    }
                    // "pasta 100 grammi" against "pasta, 100 grammi di pollo".
                    if (name != null && name in WEIGHTS && last != null && last.count == null && last.unit == null &&
                        tokens.subList(last.at, i).none { it == "," } && !followedByFood(i + 2)
                    ) {
                        last.count = number
                        last.unit = name
                        i += 2
                        continue
                    }
                    // "2 porzioni da 80 grammi": the last one said wins, times the count before it.
                    count = if (count != null && unit == "porzione") count * number else number
                    unit = null
                    open = true
                    i++
                }
                match != null -> {
                    val (food, length) = match
                    val times = if (little) (count ?: 1.0) * 0.5 else count
                    hits += Hit(food, i + length - 1, times, unit ?: if (little) "porzione" else null, size)
                    count = null; unit = null; little = false; open = false; size = 1.0
                    i += length
                }
                word in SIZES -> {
                    // "una mela piccola", "una grande insalata"
                    val last = hits.lastOrNull()
                    if (last != null && last.at == i - 1) last.size = SIZES.getValue(word) else size = SIZES.getValue(word)
                    i++
                }
                word in UNITS -> {
                    unit = UNITS[word]
                    if (count == null) count = 1.0
                    open = true
                    i++
                }
                word == "poco" -> { little = true; count = null; open = true; i++ }
                word == "," || word == "e" -> { if (word == ",") { count = null; unit = null; open = false; little = false }; i++ }
                word in SMALL_WORDS -> i++
                else -> {
                    val expected = open || (meal || hits.isNotEmpty()) && tokens.getOrNull(i - 1) in BEFORE_A_FOOD
                    if (expected && word !in FILLERS && word.length >= 4) unknown += word
                    count = null; unit = null; little = false; open = false
                    i++
                }
            }
        }
        // "pollo e riso, 150 grammi di pollo e 90 di riso" names each food once more with its weight.
        hits.removeAll { bare -> bare.count == null && bare.unit == null && hits.any { it.food == bare.food && it.count != null } }
        val batch = UUID.randomUUID().toString()
        val entries = hits.mapIndexed { n, hit -> entry(hit, momentOf(hit, hits, moments), batch, n) }
        return entries to unknown.distinct()
    }

    /**
     * "A pranzo pasta e in bici un gel" says when before what, "pasta a pranzo e un gel in bici" after
     * it. The words around it show which: a new clause begins before the one and after the other.
     */
    private fun leads(said: When, first: Boolean): Boolean {
        val opens = said.at == 0 || tokens[said.at - 1] in BEFORE_A_CLAUSE
        val closes = said.end >= tokens.size || tokens[said.end] in AFTER_A_CLAUSE
        return if (opens != closes) opens else first
    }

    private fun momentOf(hit: Hit, hits: List<Hit>, times: List<When>): Moment {
        val first = times.isNotEmpty() && times.first().at < hits.first().at
        val before = times.lastOrNull { it.at < hit.at && leads(it, first) }
        val after = times.firstOrNull { it.at > hit.at }?.takeIf { !leads(it, first) }
        val food = hit.food
        val usual = if (food.sport) Moment.ACTIVITY else Moment.DAY
        return when {
            after != null && hits.none { it.at > hit.at && it.at < after.at } -> after.moment
            before != null -> before.moment
            // "100 grammi di pasta e due gel in bici": nobody eats the pasta on the bike.
            after != null && !food.sport && !food.dry -> after.moment
            else -> usual
        }
    }

    private fun entry(hit: Hit, moment: Moment, batch: String, index: Int): FoodEntry {
        val food = hit.food
        val count = hit.count
        val dry = if (food.dry) " a crudo" else ""
        val (grams, said) = when (val unit = hit.unit) {
            null -> when {
                count == null || count == 1.0 && food.piece == null ->
                    food.portion * hit.size to "circa ${show(food.portion * hit.size)} g$dry"
                food.piece != null -> count * food.piece * hit.size to "${show(count)} (${show(count * food.piece * hit.size)} g)"
                else -> count * food.portion to "${show(count)} × ${show(food.portion)} g$dry"
            }
            "g", "ml" -> (count ?: food.portion) to "${show(count ?: food.portion)} $unit$dry"
            else -> {
                val one = hit.size * when (unit) {
                    "porzione", "confezione" -> food.portion
                    "fetta" -> food.slice ?: food.piece ?: food.portion
                    "cucchiaio" -> if (food.portion <= 20) maxOf(food.portion, 8.0) else 15.0
                    "cucchiaino" -> 5.0
                    "pezzo" -> food.piece ?: food.portion
                    "vasetto" -> food.piece ?: 125.0
                    "manciata", "scatoletta", "misurino" -> VESSELS.getValue(unit)
                    // A bowl of cereal or a bottle with powder does not hold its volume in grams.
                    else -> if (food.portion < 100 || food.dry) food.portion
                    else if (unit == "bicchiere" && food.portion <= 250) food.portion
                    else VESSELS.getValue(unit)
                }
                (count ?: 1.0) * one to "${show(count ?: 1.0)} ${if ((count ?: 1.0) > 1) MANY[unit] ?: unit else unit} (${show((count ?: 1.0) * one)} g$dry)"
            }
        }
        val share = grams / 100
        fun grams(value: Double) = (value * share * 10).roundToInt() / 10.0
        return FoodEntry(
            id = "$batch-$index",
            batch = batch,
            name = food.name,
            quantity = said,
            kcal = (food.kcal * share).roundToInt(),
            moment = moment,
            carbs = grams(food.macros.carbs),
            protein = grams(food.macros.protein),
            fat = grams(food.macros.fat),
        )
    }

    private fun show(value: Double) =
        if (value % 1.0 == 0.0 || value >= 20) "${value.roundToInt()}" else "${(value * 100).roundToInt() / 100.0}".replace('.', ',')

    private fun followedByFood(at: Int) = tokens.getOrNull(at) == "di"

    private fun momentAt(i: Int): Pair<Moment, Int>? {
        for ((words, moment) in MOMENTS) {
            if (words.indices.all { tokens.getOrNull(i + it)?.let(words[it]::fits) == true }) return moment to words.size
        }
        // "Dopo un gelato" is when the ride is over, "dopo 40 minuti" is not.
        val clock = tokens.getOrNull(i + 1)?.toDoubleOrNull() != null && tokens.getOrNull(i + 2) in CLOCK
        return if (tokens[i] == "dopo" && !clock) Moment.DAY to 1 else null
    }

    /** The longest name in the table that starts here. */
    private fun match(i: Int): Pair<Food, Int>? {
        if (tokens[i] in SMALL_WORDS) return null
        for (stems in listOf(false, true)) {
            var best: Pair<Food, Int>? = null
            val names = if (stems) STEMS else EXACT
            var key = ""
            var used = 0
            var words = 0
            while (words < LONGEST && i + used < tokens.size) {
                val token = tokens[i + used]
                used++
                if (token == ",") break
                if (token in LINKS && words > 0) continue
                if (token in LINKS) return null
                key += (if (words == 0) "" else " ") + if (stems) stem(token) else token
                words++
                names[key]?.let { best = it to used }
            }
            best?.let { return it }
        }
        return null
    }

    companion object {
        private const val LONGEST = 5
        private val WEIGHTS = setOf("g", "ml")
        private val UNITS: Map<String, String> = buildMap {
            fun unit(name: String, vararg words: String) = words.forEach { put(it, name) }
            unit("g", "g", "gr", "grammi", "grammo")
            unit("ml", "ml", "millilitri")
            unit("porzione", "porzione", "porzioni", "piatto", "piatti", "piattino", "piattone", "primo", "secondo", "antipasto", "contorno")
            unit("confezione", "confezione", "confezioni", "pacchetto", "pacchetti", "busta", "buste", "bustina", "bustine", "sacchetto", "vaschetta", "vaschette", "cestino")
            unit("fetta", "fetta", "fette", "fettina", "fettine", "trancio", "tranci", "spicchio", "spicchi")
            unit("cucchiaio", "cucchiaio", "cucchiai", "cucchiaiata", "cucchiaiate")
            unit("cucchiaino", "cucchiaino", "cucchiaini")
            unit("pezzo", "pezzo", "pezzi", "pezzetto", "pezzetti", "quadratino", "quadratini", "cimetta", "cimette", "pallina", "palline")
            unit("bicchiere", "bicchiere", "bicchieri")
            unit("bicchierino", "bicchierino", "bicchierini", "tazzina", "tazzine")
            unit("tazza", "tazza", "tazze")
            unit("ciotola", "ciotola", "ciotole", "scodella", "scodelle")
            unit("borraccia", "borraccia", "borracce")
            unit("bottiglia", "bottiglia", "bottiglie", "bottiglietta", "bottigliette")
            unit("lattina", "lattina", "lattine")
            unit("manciata", "manciata", "manciate", "pugno", "pugni")
            unit("scatoletta", "scatoletta", "scatolette", "scatola")
            unit("vasetto", "vasetto", "vasetti", "barattolo")
            unit("misurino", "misurino", "misurini")
        }
        private val VESSELS = mapOf(
            "bicchiere" to 200.0, "bicchierino" to 40.0, "tazza" to 250.0, "ciotola" to 300.0, "borraccia" to 500.0,
            "bottiglia" to 500.0, "lattina" to 330.0, "manciata" to 30.0, "scatoletta" to 80.0,
            "misurino" to 30.0,
        )

        private val MANY = mapOf(
            "porzione" to "porzioni", "fetta" to "fette", "cucchiaio" to "cucchiai", "cucchiaino" to "cucchiaini",
            "pezzo" to "pezzi", "bicchiere" to "bicchieri", "bicchierino" to "bicchierini", "tazza" to "tazze",
            "ciotola" to "ciotole", "borraccia" to "borracce", "bottiglia" to "bottiglie", "lattina" to "lattine",
            "manciata" to "manciate", "scatoletta" to "scatolette", "vasetto" to "vasetti", "misurino" to "misurini", "confezione" to "confezioni",
        )

        /** They join the words of one name and count for nothing in it. */
        internal val LINKS = setOf(
            "di", "a", "al", "allo", "alla", "ai", "agli", "alle", "all", "del", "dello", "della", "dei", "degli",
            "delle", "dell", "in", "da", "il", "lo", "la", "i", "gli", "le", "l", "con", "e",
        )
        private val MEAL_WORDS = setOf("mangiato", "bevuto", "pranzo", "cena", "colazione", "merenda", "spuntino")
        private val BEFORE_A_FOOD = setOf(
            "del", "dello", "della", "dei", "degli", "delle", "dell", "di", "con", "e", "al", "alla", "ai", "alle",
            "mangiato", "bevuto", "preso", "il", "la", "lo", "i", "gli", "le", "l",
        )
        private val SIZES = mapOf(
            "piccolo" to 0.7, "piccola" to 0.7, "piccoli" to 0.7, "piccole" to 0.7,
            "grande" to 1.4, "grandi" to 1.4, "grosso" to 1.4, "grossa" to 1.4, "grossi" to 1.4, "grosse" to 1.4,
        )
        private val SMALL_WORDS = LINKS + setOf(
            "un", "uno", "una", "ho", "poi", "anche", "circa", "più", "piu", "meno", "su", "per", "nel", "nella", "che",
            "era", "erano", "tipo", "quasi", "bel", "bella", "bello", "altro", "altra", "altri", "altre", "solo", "ed",
            "medio", "media", "medi", "medie", "intero", "intera", "me",
        )
        private val FILLERS = setOf(
            "mangiato", "mangiata", "bevuto", "preso", "fatto", "oggi", "ieri", "stamattina", "stamani", "integrale",
            "allora", "quindi", "insomma", "dopo", "prima", "crudo", "lesso", "lessa", "bollito", "bolliti", "bollita",
            "griglia", "vapore", "forno", "padella", "fresco", "fresca", "condito", "condita", "conditi", "senza", "magro",
            "sale", "pepe", "energia", "ultimo", "ultima", "vicino", "ancora", "stato", "stata", "molto", "tanto", "sono",
            "allenamento", "sessione", "uscita", "pausa", "piastra", "ristorante", "lavoro", "casa", "fine", "mattina", "sera",
            "pomeriggio", "notte", "giornata", "giorno", "spezie", "aceto", "basilico", "aglio", "peperoncino", "prezzemolo",
            "finito", "aggiunto", "messo", "dentro", "sopra", "stesso", "resto", "tutto", "tutta", "tutti", "tutte", "forte",
            "duro", "dura", "lungo", "lunga", "facile", "bella", "bello", "buono", "buona", "avuto", "sento", "sentito",
        )

        private val CLOCK = setOf("ora", "ore", "minuto", "minuti", "km", "chilometri")
        private val AFTER_A_CLAUSE = setOf(",", "e", "ed", "poi", "mentre", "invece", "ma", "quindi", "dopo")
        private val BEFORE_A_CLAUSE = AFTER_A_CLAUSE + setOf("mangiato", "bevuto", "preso", "ho", "anche", "allora")

        /** Words that say when. "Durante la mattina" has to come before "durante la" anything else. */
        private val MOMENTS: List<Pair<List<Word>, Moment>> = listOf(
            "a colazione|pranzo|cena|merenda|casa", "per colazione|pranzo|cena|merenda|spuntino", "come spuntino|merenda|colazione",
            "dopo l|il|la|i|le uscita|allenamento|gara|bici|rulli|giro|corsa|palestra", "prima di|dell|della|dei|del .+",
            "durante il|la giorno|giornata|mattina|mattinata|pomeriggio|serata", "nella giornata|mattinata|serata", "nel pomeriggio",
            "in giornata|ufficio", "stasera", "colazione", "pranzo", "cena", "merenda", "spuntino",
        ).map { words(it) to Moment.DAY } + listOf(
            "in bici|bicicletta|gara|allenamento|palestra|uscita|sella|corsa|pedalata", "sui|sul rulli|rullo",
            "nell uscita|allenamento", "durante l|la|il|i|le|una|1 .+", "mentre pedalavo|correvo|mi|ero|andavo",
            "pedalando", "correndo",
        ).map { words(it) to Moment.ACTIVITY }

        /** "in bici|gara" is two words, the second one of two. */
        private fun words(pattern: String) = pattern.split(' ').map(::Word)

        private class Word(pattern: String) {
            private val any = pattern == ".+"
            private val options = pattern.split('|').toSet()

            fun fits(token: String) = any || token in options
        }

        private const val AMOUNT = """(\d+(?:\.\d+)?) ?"""
        private val METRIC = listOf(
            Triple(Regex("""$AMOUNT(?:etti|etto)\b"""), 100, "g"),
            Triple(Regex("""$AMOUNT(?:kg|chili|chilo)\b"""), 1000, "g"),
            Triple(Regex("""$AMOUNT(?:di )?(?:litri|litro|l)\b"""), 1000, "ml"),
            Triple(Regex("""${AMOUNT}cl\b"""), 10, "ml"),
        )
        private val ONE_ETTO = Regex("""\b(?:1 )?etto\b""")
        private val DOUBLE = Regex("""\bdoppi[oa]\b""")
        private val TOKEN = Regex("""\d+(?:\.\d+)?|\p{L}+|[,.;:]""")
        private val ACCENT = Regex("""\p{M}""")

        internal fun tokenize(text: String): List<String> {
            var joined = text
            for ((pattern, times, unit) in METRIC) {
                joined = joined.replace(pattern) { "${it.groupValues[1].toDouble() * times} $unit" }
            }
            joined = joined.replace(ONE_ETTO, "100 g").replace(DOUBLE, "2")
            return TOKEN.findAll(joined).map { if (it.value[0] in ",.;:") "," else it.value }.toList()
        }

        /** The words of a food's name. Most names are plain words, and hundreds of them have to be ready quickly. */
        internal fun nameTokens(alias: String): List<String> {
            val simple = alias.all { it.isLetter() || it == ' ' }
            val words = if (simple) alias.lowercase().split(' ').map(Numbers::digits) else tokenize(PhoneReader.plain(alias))
            return words.filter { it !in LINKS && it != "," }
        }

        private val NAMES: List<Pair<List<String>, Food>> =
            FoodTable.foods.flatMap { food -> food.aliases.map { nameTokens(it) to food } }

        private val EXACT: Map<String, Food> = buildMap {
            for ((words, food) in NAMES) putIfAbsent(words.joinToString(" "), food)
        }

        /** The table is read when this class is first used. */
        fun prepare() = check(EXACT.isNotEmpty())

        /** Without their endings, so that "mela" and "mele" are one. Names that then clash are left out. */
        private val STEMS: Map<String, Food> = run {
            val all = NAMES.map { (words, food) -> words.joinToString(" ", transform = ::stem) to food }
            all.groupBy({ it.first }, { it.second }).filterValues { it.distinct().size == 1 }.mapValues { it.value.first() }
        }

        internal fun stem(word: String): String {
            val bare = if (word.all { it < '\u0080' }) word else Normalizer.normalize(word, Normalizer.Form.NFD).replace(ACCENT, "")
            if (bare.length < 4) return bare
            return bare.trimEnd('a', 'e', 'i', 'o').ifEmpty { bare }.removeSuffix("h")
        }
    }
}
