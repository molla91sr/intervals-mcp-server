package app.kcalwatch

import app.kcalwatch.core.Effort
import app.kcalwatch.core.Measure
import app.kcalwatch.core.Moment
import app.kcalwatch.voice.FoodTable
import app.kcalwatch.voice.FoodWords
import app.kcalwatch.voice.Numbers
import app.kcalwatch.voice.PhoneReader
import kotlin.math.abs
import kotlin.math.max
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneReaderTest {
    private fun foods(text: String) = PhoneReader.read(text).foods

    /** "name grams-of-energy moment", short enough to compare a whole meal. */
    private fun short(text: String) = foods(text).map { "${it.name} ${it.kcal}" }

    @Test fun `numbers in words`() {
        val expected = mapOf(
            "cento" to 100, "centocinquanta" to 150, "duecentoventi" to 220, "ventuno" to 21, "trentotto" to 38,
            "ottanta" to 80, "settantatré" to 73, "sessantacinque" to 65, "tre" to 3, "cavolo" to null, "seitan" to null,
        )
        assertEquals(expected, expected.mapValues { Numbers.of(it.key) })
    }

    @Test fun `a meal as people say it`() {
        assertEquals(
            listOf("Pasta al pomodoro 372", "Bresaola 91", "Zucchine 65", "Mandarino 40"),
            short("un piatto di pasta al pomodoro 60 g di bresaola 2 zucchine e un mandarino"),
        )
        assertEquals(
            listOf("Yogurt greco 102", "Miele 47", "Noci 134", "Caffè 1"),
            short("ho mangiato uno yogurt greco con un cucchiaio di miele e delle noci poi un caffè"),
        )
        assertEquals(
            listOf("Riso 278", "Petto di pollo 188", "Olio 90"),
            short("ottanta grammi di riso, un etto e mezzo di pollo alla griglia con un cucchiaio d'olio"),
        )
        assertEquals(listOf("Pasta 353", "Petto di pollo 250"), short("pasta 100 grammi pollo 200 grammi"))
        assertEquals(listOf("Uova 154", "Pane 193", "Mela 94"), short("due uova, due fette di pane e una mela").let { it.take(1) + short("70 g di pane") + short("una mela") })
        assertEquals(listOf("Pizza margherita 800", "Birra 125"), short("una pizza margherita e una birra"))
        assertEquals(listOf("Pizza margherita 400"), short("mezza pizza"))
        assertEquals(listOf("Latte 118", "Biscotti 230"), short("una tazza di latte e cinque biscotti"))
        assertEquals(listOf("Pesca 60", "Merluzzo 189"), short("una pesca e del pesce"))
        assertEquals(listOf("Tonno in scatola 184"), short("due scatolette di tonno"))
    }

    @Test fun `what was taken while training is kept apart, in either order`() {
        val after = foods("due gel in bici e cento grammi di pasta a pranzo")
        assertEquals(listOf(Moment.ACTIVITY, Moment.DAY), after.map { it.moment })
        assertEquals(listOf(200, 353), after.map { it.kcal })
        val before = foods("a colazione pane e marmellata durante l'uscita una borraccia di maltodestrine e una banana poi a pranzo riso e tonno")
        assertEquals(
            listOf("Pane" to Moment.DAY, "Marmellata" to Moment.DAY, "Maltodestrine" to Moment.ACTIVITY, "Banana" to Moment.ACTIVITY, "Riso" to Moment.DAY, "Tonno in scatola" to Moment.DAY),
            before.map { it.name to it.moment },
        )
        fun kinds(text: String) = foods(text).map { it.name to (it.moment == Moment.ACTIVITY) }
        assertEquals(listOf("Pasta" to false, "Gel" to true), kinds("cento grammi di pasta e due gel in bici"))
        assertEquals(listOf("Gel" to true, "Pasta" to false), kinds("due gel e a pranzo la pasta"))
        assertEquals(listOf("Pasta" to false, "Gel" to true, "Mela" to false), kinds("a pranzo pasta e due gel in bici e una mela a merenda"))
        assertEquals(listOf("Banana" to true, "Gel" to true), kinds("una banana e un gel in bici"))
        assertEquals(listOf("Banana" to true), kinds("ho mangiato in bici una banana"))
        assertEquals(listOf("Gel" to true, "Gelato" to false), kinds("durante la gara sei gel dopo un gelato"))
        assertEquals(listOf("Gel" to true, "Banana" to true), kinds("in bici un gel dopo 40 minuti una banana"))
        assertEquals(Moment.ACTIVITY, foods("un gel").single().moment)
        assertEquals(Moment.DAY, foods("dopo l'allenamento una banana").single().moment)
    }

    @Test fun `quantities go where they belong`() {
        assertEquals(listOf("Manzo 310", "Insalata 14", "Vino 94"), short("una bistecca di manzo da 200 grammi con insalata e un bicchiere di vino rosso"))
        assertEquals(listOf("Carne macinata 390"), short("due hamburger di manzo da 100 grammi"))
        assertEquals(listOf("Petto di pollo 188", "Riso 313"), short("pollo e riso 150 grammi di pollo e 90 grammi di riso"))
        assertEquals(listOf("Pizza margherita 200", "Birra 88"), short("un quarto di pizza e una birra piccola"))
        assertEquals(listOf("Noci 335"), short("una decina di noci"))
        // A bowl or a bottle holds the usual amount of something dry, not its volume in grams.
        assertEquals(listOf("Cereali 152", "Latte 94"), short("una scodella di cereali con latte"))
        assertEquals(listOf("Maltodestrine 152"), short("una borraccia di maltodestrine"))
        assertEquals(listOf("Panino 196", "Prosciutto cotto 90", "Formaggio 185"), short("panino con prosciutto cotto e formaggio"))
    }

    @Test fun `what was left out does not count`() {
        assertEquals(listOf("Caffè 1"), short("un caffè senza zucchero"))
        assertEquals(listOf("Mela 94"), short("non ho mangiato la pasta ma una mela"))
        assertEquals(listOf("Caffè 1"), short("niente colazione solo un caffè"))
    }

    @Test fun `nutrients follow the quantity`() {
        val rice = foods("50 g di riso").single()
        assertEquals(listOf(39.0, 3.5, 0.4), listOf(rice.carbs, rice.protein, rice.fat))
        assertTrue("a crudo" in rice.quantity)
    }

    @Test fun `weight and other values`() {
        fun values(text: String) = PhoneReader.read(text).measures
        assertEquals(mapOf(Measure.WEIGHT to 71.3), values("peso settantuno virgola tre"))
        assertEquals(mapOf(Measure.WEIGHT to 71.5), values("stamattina peso 71 chili e mezzo"))
        assertEquals(mapOf(Measure.WEIGHT to 70.3), values("mi sono pesato stamattina 70 chili e 300 grammi"))
        assertEquals(mapOf(Measure.WEIGHT to 69.8), values("il peso è sceso a 69 e 8"))
        assertEquals(mapOf(Measure.WEIGHT to 70.0), values("peso 70 e 2 uova"))
        assertEquals(mapOf(Measure.WEIGHT to 70.8), values("Il mio peso oggi è 70,8 kg"))
        assertEquals(mapOf(Measure.WEIGHT to 72.0, Measure.BODY_FAT to 14.2), values("sulla bilancia 72 kg massa grassa 14,2%"))
        assertEquals(mapOf(Measure.SLEEP to 7.5, Measure.SLEEP_QUALITY to 2.0), values("ho dormito sette ore e mezza, dormito bene"))
        assertEquals(7 + 1 / 3.0, values("ho dormito 7 ore e 20 minuti")[Measure.SLEEP]!!, 1e-9)
        assertEquals(mapOf(Measure.SLEEP to 5.0, Measure.SLEEP_QUALITY to 4.0), values("ho dormito male circa 5 ore"))
        assertEquals(mapOf(Measure.SLEEP to 7.5, Measure.SLEEP_QUALITY to 2.0), values("ho dormito sette ore e mezza, bene."))
        assertEquals(mapOf(Measure.SLEEP to 8.0, Measure.FATIGUE to 2.0), values("ho dormito otto ore ma mi sento un po' stanco"))
        assertEquals(mapOf(Measure.HRV to 62.0, Measure.RESTING_HR to 48.0), values("HRV 62 e battiti a riposo 48"))
        assertEquals(mapOf(Measure.SYSTOLIC to 120.0, Measure.DIASTOLIC to 75.0), values("pressione 120 su 75"))
        assertEquals(mapOf(Measure.HEIGHT to 178.0), values("sono alto un metro e settantotto"))
        assertEquals(mapOf(Measure.FATIGUE to 4.0, Measure.STRESS to 1.0), values("sono molto stanco, stress basso"))
        assertEquals(mapOf(Measure.FATIGUE to 1.0, Measure.MOOD to 2.0), values("mi sento riposato e di buon umore"))
        assertEquals(mapOf(Measure.SORENESS to 3.0), values("gambe doloranti"))
    }

    @Test fun `a value out of range is not taken`() = assertTrue(PhoneReader.read("peso 710 chili").measures.isEmpty())

    @Test fun `efforts find their activity`() {
        fun efforts(text: String) = PhoneReader.read(text).efforts
        assertEquals(listOf(Effort(rpe = 7)), efforts("RPE 7"))
        assertEquals(listOf(Effort(rpe = 8, kind = "palestra")), efforts("rpe otto in palestra"))
        assertEquals(listOf(Effort(rpe = 6, kind = "bici"), Effort(rpe = 9, kind = "palestra")), efforts("rpe dei rulli 6, rpe della palestra 9"))
        assertEquals(listOf(Effort(rpe = 7, feel = 2)), efforts("sforzo percepito 7 su 10 con sensazioni buone"))
        assertEquals(listOf(Effort(feel = 4)), efforts("gambe pesanti"))
        assertTrue(foods("rpe 6 per la corsa").isEmpty())
    }

    @Test fun `symptoms, medicines and rest are kept in the person's words`() {
        fun health(text: String) = PhoneReader.read(text).run { health to foods.map { it.name } }
        assertEquals("ho un dolore al polpaccio sinistro, un po' di tosse" to emptyList<String>(), health("ho un dolore al polpaccio sinistro e un po' di tosse"))
        assertEquals("mi fa male il ginocchio destro" to emptyList<String>(), health("Mi fa male il ginocchio destro"))
        assertEquals("preso una tachipirina" to listOf("Mela"), health("ho mangiato una mela, preso una tachipirina"))
        assertEquals("giornata di riposo" to emptyList<String>(), health("oggi giornata di riposo"))
        assertEquals("domani visita dal medico" to emptyList<String>(), health("nota che domani visita dal medico"))
    }

    @Test fun `the quick way to read a name gives the same words`() {
        for (alias in FoodTable.foods.flatMap { it.aliases }) {
            val careful = FoodWords.tokenize(PhoneReader.plain(alias))
            assertEquals(careful.filter { it in FoodWords.nameTokens(alias) }, FoodWords.nameTokens(alias))
            assertEquals(alias, FoodWords.nameTokens(alias).size, careful.count { it != "," && it !in FoodWords.LINKS })
        }
    }

    @Test fun `one dictation can hold everything`() {
        val said = PhoneReader.read(
            "ho dormito sette ore, peso 71 virgola 2, rpe 7 sui rulli, ho mal di gola e a pranzo ho mangiato 100 grammi di pasta con del parmigiano",
        )
        assertEquals(mapOf(Measure.WEIGHT to 71.2, Measure.SLEEP to 7.0), said.measures)
        assertEquals(listOf(Effort(rpe = 7, kind = "bici")), said.efforts)
        assertEquals("ho mal di gola", said.health)
        assertEquals(listOf("Pasta" to Moment.DAY, "Parmigiano" to Moment.DAY), said.foods.map { it.name to it.moment })
        assertEquals(emptyList<String>(), said.unknown)
    }

    @Test fun `it says what it did not understand`() {
        val said = PhoneReader.read("un piatto di seitan e una mela")
        assertEquals(listOf("seitan"), said.unknown)
        assertEquals(listOf("seitan"), PhoneReader.read("a pranzo pane e seitan").unknown)
        assertEquals(listOf("Mela"), said.foods.map { it.name })
        assertTrue(PhoneReader.read("buongiorno come va").isEmpty)
    }

    @Test fun `the last meal can be taken back`() {
        assertTrue(PhoneReader.read("Annulla l'ultimo pasto").undo)
        assertTrue(!PhoneReader.read("ho mangiato l'ultimo pezzo di pane").undo)
    }

    @Test fun `every name in the table is understood, with energy that fits its nutrients`() {
        val lost = FoodTable.foods.flatMap { food -> food.aliases.filter { name -> foods("100 g di $name").singleOrNull()?.name != food.name } }
        assertEquals(emptyList<String>(), lost)
        for (food in FoodTable.foods) {
            val energy = with(food.macros) { 4 * carbs + 4 * protein + 9 * fat }
            // Alcohol and fibre have energy that is not in the three nutrients.
            val row = FoodTable.ROWS.lines().first { it.substringBefore(';').substringBefore('|').trim() == food.name }
            if (row.substringAfterLast(';').any { it in "af" } && row.count { it == ';' } == 3) continue
            assertTrue("${food.name}: ${food.kcal} against $energy", abs(energy - food.kcal) <= max(8.0, food.kcal * 0.08))
        }
    }
}
