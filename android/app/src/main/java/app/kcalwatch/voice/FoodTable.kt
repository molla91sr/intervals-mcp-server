package app.kcalwatch.voice

import app.kcalwatch.core.Macros

/** Typical values of a food, so that a meal can be worked out on the phone alone. */
class Food(
    val name: String,
    val aliases: List<String>,
    val kcal: Double,
    val macros: Macros,
    /** Grams (or ml) that are meant when no quantity is given. */
    val portion: Double,
    /** Grams of one piece, or null if it is not counted in pieces. */
    val piece: Double?,
    val slice: Double?,
    /** Usually taken while training: gels, bottles, powders. */
    val sport: Boolean,
    /** Dishes of pasta or rice go by the dry weight, as people weigh them. */
    val dry: Boolean,
)

/**
 * Per 100 g as eaten: kcal, carbohydrates, protein, fat; then the portion, one piece and one slice
 * in grams. "s" marks food for training, "c" dry weight with its usual sauce, "a" alcohol, "f" much
 * fibre: for these two the energy does not follow from the nutrients.
 */
internal object FoodTable {
    val foods: List<Food> by lazy {
        ROWS.trim().lines().filter { it.isNotBlank() && !it.startsWith("#") }.map(::parse)
    }

    private fun parse(row: String): Food {
        val cells = row.split(';').map { it.trim() }
        val names = cells[0].split('|').map { it.trim() }
        val (kcal, carbs, protein, fat) = cells[1].split(' ').map { it.toDouble() }
        val grams = cells[2].split(' ').map { it.toDoubleOrNull() }
        val flags = cells.getOrElse(3) { "" }
        return Food(
            name = names.first(),
            aliases = names,
            kcal = kcal,
            macros = Macros(carbs, protein, fat),
            portion = grams[0]!!,
            piece = grams.getOrNull(1),
            slice = grams.getOrNull(2),
            sport = 's' in flags,
            dry = 'c' in flags,
        )
    }

    internal const val ROWS = """
# pasta, rice, cereals
Pasta|pasta di semola|spaghetti|penne|fusilli|rigatoni|maccheroni|farfalle|linguine|orecchiette; 353 71 13 1.5; 80; c
Pasta integrale; 340 64 14 2.5; 80; c
Pasta cotta; 148 30 5.2 0.7; 200
Pasta al pesto|trofie al pesto|spaghetti al pesto|linguine al pesto; 580 74 16 24; 80; c
Pasta al pomodoro|pasta al sugo|spaghetti al pomodoro|spaghetti al sugo|penne al pomodoro|pasta pomodoro; 465 78 14.5 10.5; 80; c
Pasta al ragù|pasta alla bolognese|tagliatelle al ragù|spaghetti al ragù; 560 76 26 17; 80; c
Pasta alla carbonara|spaghetti alla carbonara|carbonara; 690 72 28 32; 80; c
Pasta all'amatriciana|amatriciana|bucatini all'amatriciana; 590 77 22 21; 80; c
Pasta all'arrabbiata|penne all'arrabbiata; 465 78 14.5 10.5; 80; c
Pasta in bianco|pasta all'olio|pasta olio e parmigiano|pasta burro e parmigiano; 490 71 17 15; 80; c
Pasta al tonno|spaghetti al tonno; 520 73 27 13; 80; c
Pasta alle vongole|spaghetti alle vongole|pasta allo scoglio; 485 73 23 11; 80; c
Pasta aglio e olio|spaghetti aglio e olio|spaghetti aglio olio e peperoncino; 500 72 13 17.5; 80; c
Pasta alla norma; 510 75 14.5 16; 80; c
Pasta alle verdure|pasta con le zucchine|pasta con i broccoli|pasta con verdure; 455 76 15 10; 80; c
Pasta e fagioli|pasta e ceci|pasta e lenticchie|pasta e legumi; 115 18 5 2.5; 350
Pasta fredda|insalata di pasta; 190 25 7 7; 280
Pasta al forno; 175 17 9 8; 300
Lasagne|lasagna|lasagne al ragù; 165 14 9 8; 300
Gnocchi|gnocchi di patate; 160 34 4 0.5; 200
Gnocchi al pomodoro|gnocchi al sugo; 145 26 4 3; 270
Gnocchi al pesto; 215 27 5 9.5; 250
Tortellini|ravioli|cappelletti|agnolotti|pasta ripiena|tortelli; 280 42 13 6.5; 150
Tortellini in brodo; 90 13 4.5 2.2; 350
Riso|riso bianco|riso basmati|basmati|riso in bianco; 348 78 7 0.7; 80; c
Riso integrale; 345 74 7.5 2.2; 80; c
Riso cotto; 130 28.5 2.6 0.3; 180
Risotto|risotto ai funghi|risotto alla milanese|risotto allo zafferano|risotto alla zucca; 470 77 11 13; 80; c
Insalata di riso|riso freddo; 165 24 5 5.5; 280
Riso alla cantonese; 170 24 5.5 5.5; 280
Cous cous|couscous|cuscus; 355 72 12.5 1; 70; c
Farro|orzo|orzo perlato|bulgur|miglio; 340 69 12 2.2; 70; c
Quinoa; 368 64 14 6; 70; c
Polenta; 85 18 2 0.4; 250
Fiocchi d'avena|avena|porridge|fiocchi di avena; 375 62 13 7; 50
Cereali|cereali da colazione|corn flakes|cornflakes; 380 82 8 1.5; 40
Muesli|granola; 400 65 9.5 11; 50
Zuppa|minestrone|minestra|passato di verdure|vellutata|zuppa di verdure; 45 6 1.8 1.4; 300
Zuppa di legumi|zuppa di farro; 85 12 4.5 1.9; 300
Noodles|ramen|udon; 135 21 6 3; 350
# bread and bakery
Pane|pane bianco|pane comune|pagnotta|ciabatta; 275 56 8.5 1.5; 60 60 35
Pane integrale|pane nero|pane di segale; 240 46 8.5 2; 60 60 35
Panino|rosetta|panini; 280 56 8.8 2; 70 70
Tramezzino; 260 25 9 14; 120 120
Piadina; 320 50 8.5 9.5; 110 110
Focaccia; 300 45 7.5 10; 100 100 80
Grissini|crackers|cracker; 420 70 10.5 11; 30 6
Fette biscottate|fetta biscottata; 400 76 11 6; 30 10 10
Gallette di riso|galletta di riso|gallette|galletta; 380 82 8 2; 18 9
Taralli; 480 65 9 20; 30 8
Pizza margherita|pizza|margherita; 250 33 10 8.5; 320 320 120
Pizza farcita|pizza ai quattro formaggi|pizza diavola|pizza al prosciutto|pizza capricciosa; 270 31 12 11; 350 350 130
Toast; 270 27 14 11.5; 130 130
Hamburger|cheeseburger|panino con hamburger; 260 24 14 12; 220 220
Kebab|panino kebab; 215 20 13 9; 350 350
Cornetto|brioche|croissant|cornetto vuoto|brioche vuota; 400 48 8 19; 60 60
Cornetto alla crema|cornetto alla marmellata|brioche alla crema|cornetto al cioccolato|cornetto alla nutella|cornetto al pistacchio; 390 50 7 18; 80 80
Biscotti|biscotto|frollini; 460 72 7 16.5; 40 10
Crostata|crostata di marmellata; 380 62 5 13; 100 100 100
Torta|ciambellone|torta di mele|plumcake|muffin|torta al cioccolato; 350 50 6 14; 90 90 90
Tiramisù; 290 28 6 17; 150 150
Panettone|pandoro|colomba; 380 53 7 15; 100 100 100
Gelato; 200 25 3.8 9.5; 120 120
Ghiacciolo|sorbetto; 100 25 0.3 0; 80 80
Crepe|pancake|pancakes|frittelle; 220 29 7 8; 90 45
Nutella|crema di nocciole|crema spalmabile; 540 57.5 6.3 31; 20
Cioccolato|cioccolato al latte|cioccolata; 545 57 7.5 32; 20 5
Cioccolato fondente|fondente; 570 42 8 40; 20 5; f
Patatine|patatine in busta|chips; 535 53 6.5 33; 40
Popcorn; 385 74 12 4.5; 30; f
# meat and cold cuts
Petto di pollo|pollo|pollo alla griglia|pollo ai ferri|fettina di pollo; 125 0 27 2; 150 150 100
Pollo arrosto|coscia di pollo|pollo al forno|cosce di pollo; 190 0 26 9.5; 150 150
Cotoletta|cotoletta di pollo|cotoletta alla milanese|pollo impanato|nuggets; 245 13 21 12; 150 150
Tacchino|petto di tacchino|fettina di tacchino; 115 0 25.5 1.4; 150 150 100
Fesa di tacchino|affettato di tacchino|tacchino affettato|arrosto di tacchino; 107 1 22 1.6; 60 60 15
Manzo|bistecca|fettina di manzo|carne|carne rossa|fettina|filetto|filetto di manzo|bistecca di manzo; 155 0 26 5.5; 150 150 100
Tagliata|costata|entrecote|roast beef|roastbeef; 170 0 26 7.3; 180 180 40
Carne macinata|macinato|hamburger di manzo|svizzera; 195 0 24 11; 120 120
Polpette|polpette al sugo; 200 9 16 11; 150 30
Vitello|scaloppine|scaloppina|arrosto di vitello; 145 1 25 4.5; 130 130 60
Maiale|lonza|braciola|arista|costine|arrosto|spezzatino; 190 0 27 9; 150 150 60
Salsiccia|salsicce; 300 0.5 17 25.5; 100 100
Wurstel|würstel; 275 2 12.5 24; 100 50
Bresaola; 151 0.5 32 2.6; 60 60 10
Prosciutto crudo|crudo; 235 0 27 14; 60 60 15
Prosciutto cotto|cotto|prosciutto; 150 1 20 7.3; 60 60 20
Speck; 300 0.5 28 20.5; 50 50 12
Salame; 390 1 26 31; 40 40 8
Mortadella; 300 1.5 15 26; 50 50 20
Pancetta|guanciale|bacon; 420 0.5 17 39; 30
# fish
Tonno in scatola|tonno al naturale|tonno; 115 0 25.5 1; 80
Tonno sott'olio; 190 0 25 10; 80
Tonno fresco|filetto di tonno; 145 0 24 5; 150 150
Salmone|trancio di salmone|filetto di salmone; 205 0 21 13.5; 150 150
Salmone affumicato; 165 0.5 24 7.5; 60 60 20
Merluzzo|orata|branzino|spigola|sogliola|platessa|nasello|pesce|filetto di merluzzo; 105 0 21 2.3; 180 180
Pesce spada; 125 0 20 5; 150 150
Gamberi|gamberetti|calamari|polpo|seppia|cozze|vongole; 85 2.3 16.5 1.2; 150
Fritto misto|frittura di pesce|calamari fritti; 240 13 16 13.5; 200
Bastoncini di pesce; 225 19 13 10.5; 100 25
Acciughe|alici|sgombro|sardine; 175 0 22 9.7; 80
Sushi; 150 25 7 2.4; 250 30
Poke|poke bowl; 150 19 9 4.2; 450 450
# eggs, milk, cheese
Uova|uovo|uova sode|uovo sodo|uova strapazzate; 140 0.7 12.6 9.6; 110 55
Frittata|omelette; 180 1 12.5 14; 130 130
Albume|albumi; 48 0.7 11 0.1; 100 35
Latte|latte parzialmente scremato; 47 5 3.3 1.6; 200
Latte intero; 64 4.8 3.3 3.6; 200
Latte scremato; 35 5 3.4 0.1; 200
Latte di soia|bevanda di soia; 40 2.5 3.3 1.9; 200
Latte d'avena|latte di avena|latte di riso|bevanda d'avena; 48 8.5 0.8 1.2; 200
Latte di mandorla|latte di mandorle; 25 3 0.5 1.2; 200
Yogurt|yogurt bianco|yogurt magro; 58 5.5 4 2.2; 125 125
Yogurt alla frutta; 90 14 3.5 2.2; 125 125
Yogurt greco; 60 4 10 0.4; 170 170
Kefir; 55 4.5 3.4 2.6; 200
Skyr; 63 4 11 0.2; 150 150
Mozzarella|fior di latte|mozzarelle; 250 1 18.5 19; 125 125 30
Mozzarella di bufala|bufala|burrata; 285 1 16 24; 125 125
Parmigiano|grana|parmigiano reggiano|grana padano|formaggio grattugiato; 395 0.5 33 29; 20 20
Ricotta; 145 4 9 10.3; 100
Fiocchi di latte; 98 3.4 11 4.5; 150
Stracchino|crescenza|squacquerone; 280 0.5 18 23; 80
Philadelphia|formaggio spalmabile; 225 4 6 20.5; 40
Formaggio|pecorino|fontina|provolone|scamorza|asiago|emmental|gorgonzola|caciotta|provola; 370 0.8 25 29.5; 50 50 25
Feta; 265 3 15 21.5; 60
Sottiletta|sottilette; 280 6 17 21; 20 20
Burro; 750 0.8 0.8 83; 10
Panna; 335 3.2 2.3 35; 20
# vegetables and pulses
Insalata|lattuga|rucola|insalata verde|valeriana|radicchio; 18 2.2 1.4 0.3; 80
Insalata mista|insalatona; 45 3.5 1.5 2.8; 200
Insalata caprese|caprese; 165 2.5 11 12.3; 250
Pomodori|pomodoro|pomodorini; 20 3.5 1 0.2; 150 100
Carote|carota; 38 7.6 1 0.2; 100 80
Zucchine|zucchina; 18 2.2 1.3 0.2; 200 180
Melanzane|melanzana; 25 4 1.1 0.3; 200 250
Peperoni|peperone; 28 5 1 0.3; 200 180
Broccoli|broccolo|broccoletti|cavolfiore|cavoli|cavolo; 33 3.5 3 0.4; 200 25
Spinaci|bietole|bieta|cicoria|erbette; 28 2.2 3 0.5; 200
Fagiolini; 30 4.2 2 0.2; 200
Finocchi|finocchio; 15 1.5 1.2 0.1; 200 200
Verdure|verdura|verdure grigliate|verdure miste; 30 4 1.8 0.3; 200
Cetrioli|cetriolo|sedano; 14 1.9 0.8 0.2; 100 150
Funghi; 25 2 3.5 0.3; 150
Zucca; 25 5 1.1 0.1; 200
Asparagi|carciofi|carciofo; 30 3 3 0.3; 150 60; f
Cipolla|cipolle; 32 6.5 1 0.1; 50 100
Mais; 90 17 3 1.3; 80
Patate|patata|patate lesse|patate bollite; 80 18 2 0.1; 200 130
Patate al forno|patate arrosto; 150 24 2.8 5; 200
Patatine fritte|patate fritte; 290 37 3.5 14.5; 150
Purè|purè di patate|purea; 105 15 2.5 3.8; 200
Patate dolci|patata dolce|batata; 86 20 1.6 0.1; 200 200
Fagioli|borlotti|cannellini; 105 15 7.5 0.5; 150; f
Ceci; 125 17 7.5 2.2; 150; f
Lenticchie; 105 15 8 0.4; 150; f
Piselli; 75 9.5 5.5 0.4; 150; f
Hummus; 230 13 7.5 15.5; 50
Tofu; 115 2 12.5 6.5; 120
Olive|oliva; 145 2 1.2 15; 30 4
# fruit and nuts
Mela|mele; 52 12.5 0.3 0.2; 180 180
Pera|pere; 54 13 0.4 0.2; 170 170
Banana|banane; 88 20.5 1.1 0.3; 120 120
Arancia|arance; 45 10.2 0.8 0.2; 180 180
Mandarino|mandarini|clementina|clementine; 50 11.5 0.8 0.2; 80 80
Kiwi; 58 12 1.1 0.6; 80 80
Pesca|pesche|nettarina|nettarine|pesca noce; 40 9 0.8 0.1; 150 150
Albicocche|albicocca; 42 9.5 0.8 0.1; 120 40
Prugne|prugna|susine; 44 10.5 0.6 0.1; 120 50
Uva; 68 16.5 0.5 0.2; 150
Fragole|fragola; 32 6 0.8 0.4; 150 15
Mirtilli|lamponi|more|frutti di bosco; 48 9.5 0.9 0.4; 100
Ciliegie|ciliegia; 55 13 0.9 0.1; 150 8
Ananas; 50 12 0.5 0.1; 150 150 80
Melone; 34 7.5 0.8 0.2; 250 250 150
Anguria|cocomero; 30 7 0.5 0.1; 300 300 300
Mango|papaya; 60 14 0.7 0.3; 200 200
Pompelmo; 35 8 0.7 0.1; 200 200
Cachi|caco; 68 16.5 0.6 0.2; 200 200
Fichi|fico; 65 15 0.8 0.3; 100 40
Melograno; 70 15.5 1.2 0.8; 150 150
Limone|limoni; 20 3 0.6 0.2; 20 60; f
Frutta|macedonia|frutta fresca; 52 12 0.6 0.2; 150 150
Datteri|dattero; 285 68 2.4 0.3; 24 8
Uvetta|uva passa|frutta disidratata|fichi secchi; 300 72 2.6 0.6; 30
Avocado; 165 2 2 16.5; 100 150
Noci|noce; 670 6 15 65; 20 5
Mandorle|mandorla|nocciole|anacardi|arachidi|pistacchi|frutta secca; 610 11 21 53; 25 1.2
Burro d'arachidi|burro di arachidi|crema di mandorle; 600 14 25 49; 20
# seasoning, sweets
Olio|olio d'oliva|olio extravergine|olio evo; 899 0 0 99.9; 10
Zucchero; 395 99 0 0; 5
Miele; 315 78 0.5 0; 15
Marmellata|confettura; 240 59 0.5 0.1; 20
Pesto; 500 5.5 5 51; 40
Ragù; 135 4.5 9 9; 120
Sugo|sugo di pomodoro|salsa di pomodoro|passata; 50 6 1.5 2.3; 100
Maionese; 680 1.5 1.2 74.5; 15
Ketchup|salsa barbecue; 105 25 1.2 0.2; 15
Caramelle|caramella; 390 97 0 0; 20 5
# drinks
Acqua|acqua frizzante|acqua naturale; 0 0 0 0; 250
Caffè|espresso|caffè americano|caffè amaro; 3 0.3 0.2 0; 30 30
Caffè macchiato|macchiato; 17 1.6 1.2 0.6; 40 40
Cappuccino; 42 4.3 3 1.4; 160 160
Caffellatte|caffè latte|latte macchiato; 43 4.6 3 1.5; 200 200
Tè|the|tisana|camomilla; 1 0.2 0 0; 200 200
Tè freddo|estathé|estathè; 32 8 0 0; 330 330
Succo di frutta|succo|succo d'arancia|spremuta|spremuta d'arancia; 45 10.5 0.5 0.1; 200 200
Coca cola|coca|cola|aranciata|bibita|sprite|fanta|gassosa; 42 10.5 0 0; 330 330
Coca zero|coca cola zero|bibita zero; 0 0 0 0; 330 330
Birra; 38 3.2 0.4 0; 330 330; a
Vino|vino rosso|vino bianco|prosecco|spumante; 75 0.8 0.1 0; 125 125; a
Spritz|aperitivo; 90 9 0 0; 200 200; a
Liquore|amaro|grappa|rum|whisky|limoncello; 250 15 0 0; 40 40; a
# food for training
Gel|gel energetico|gel ai carboidrati|gel di carboidrati; 250 62.5 0 0; 40 40; s
Barretta energetica|barretta ai cereali|barretta di cereali|barretta; 380 68 7 8.5; 45 45; s
Barretta proteica; 370 35 33 12; 50 50
Proteine|proteine in polvere|whey|proteine del siero|shake proteico|frullato proteico; 385 7 80 4.5; 30 30
Maltodestrine|malto|carboidrati in polvere|fruttosio; 380 95 0 0; 40 40; s
Bevanda isotonica|isotonica|integratore|sali|sali minerali|gatorade|powerade|bevanda energetica; 26 6.4 0 0; 500 500; s
Caramelle gommose|gommose|gelatine|chews; 340 77 6 0.2; 30 5; s
Rice cake|tortino di riso|tortini di riso; 180 32 4.5 3.7; 70 70; s
"""
}
