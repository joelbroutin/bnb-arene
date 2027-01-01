package fr.joelbroutin.arene.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.json.JSONObject
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * L'Atelier : le joueur assemble SA règle, et on la passe au crible comme le ferait un chercheur.
 *
 * Six épreuves, chacune tirée de ce que des décennies de recherche ont appris sur les stratégies qui « marchent » :
 *  1. Hors échantillon : la règle est jugée sur une période qu'elle n'a pas servi à régler.
 *  2. Le hasard : la même règle sur 200 faux marchés aux variations mélangées.
 *  3. Les autres marchés : un vrai effet se retrouve ailleurs (BTC, ETH, SOL, XRP).
 *  4. Les voisins : des réglages proches doivent donner des résultats proches, sinon c'est du surapprentissage.
 *  5. Les frais doublés : un avantage qui disparaît avec un peu plus de frais n'en est pas un.
 *  6. Année par année : gagner une fois très fort et perdre le reste du temps, ce n'est pas une règle.
 */

/** La règle du joueur. 0 (ou faux) = condition désactivée. Investi quand toutes les conditions actives sont vraies. */
data class Regle(
    val tendance: Int = 100,          // prix au-dessus de sa moyenne sur n bougies
    val court: Int = 0,               // moyenne courte au-dessus de la longue
    val long: Int = 0,
    val momentum: Int = 0,            // en hausse sur n bougies
    val rsiMax: Int = 0,              // pas en surchauffe : RSI(14) sous ce seuil
    val calme: Boolean = false,       // agitation récente sous sa moyenne
    val stop: Int = 0,                // stop suiveur en % sous le plus haut depuis l'achat
    val tailleVol: Boolean = false,   // investir moins quand le marché s'agite
) {
    val active get() = tendance > 0 || (court > 0 && long > court) || momentum > 0 || rsiMax > 0 || calme

    fun phrases(unite: String): List<String> = buildList {
        if (tendance > 0) add("le prix est au-dessus de sa moyenne de $tendance $unite")
        if (court > 0 && long > court) add("la moyenne $court passe au-dessus de la moyenne $long")
        if (momentum > 0) add("le prix a monté sur les $momentum dernières $unite")
        if (rsiMax > 0) add("le RSI est sous $rsiMax (pas de surchauffe)")
        if (calme) add("le marché est plus calme que d'habitude")
        if (isEmpty()) add("toujours (aucune condition)")
    }

    fun json(): String = JSONObject().apply {
        put("tendance", tendance); put("court", court); put("long", long); put("momentum", momentum)
        put("rsiMax", rsiMax); put("calme", calme); put("stop", stop); put("tailleVol", tailleVol)
    }.toString()

    companion object {
        fun de(s: String?): Regle? = runCatching {
            val o = JSONObject(s ?: return null)
            Regle(o.optInt("tendance"), o.optInt("court"), o.optInt("long"), o.optInt("momentum"),
                o.optInt("rsiMax"), o.optBoolean("calme"), o.optInt("stop"), o.optBoolean("tailleVol"))
        }.getOrNull()
    }
}

data class Perf(
    val total: Double,
    val parAn: Double,
    val sharpe: Double,
    val chuteMax: Double,
    val trades: Int,
    val expo: Double,
)

data class ResultatMarche(val symbole: String, val regle: Perf, val garder: Perf) {
    val ameliore get() = regle.sharpe > garder.sharpe
    val protege get() = regle.chuteMax > garder.chuteMax + 0.05
}

/** Même règle sur plusieurs cryptos à la fois, parts égales, rééquilibrées à chaque bougie. */
data class Portefeuille(val symboles: List<String>, val debut: Long, val regle: Perf, val garder: Perf, val regleBnb: Perf,
                        val courbe: List<Double>, val courbeGarder: List<Double>)

/** Réglage glissant : chaque mois, la règle reprend l'échelle de réglage qui a le mieux marché sur l'année écoulée. */
data class Glissant(val debut: Long, val glissant: Perf, val fixe: Perf, val garder: Perf, val echelles: List<Double>) {
    val utile get() = glissant.sharpe > fixe.sharpe + 0.1
}

/** Résultat de la recherche automatique : la meilleure règle trouvée sur le passé, puis jugée sur l'inconnu. */
data class Recherche(
    val essais: Int,
    val regle: Regle,
    val scoreEntrainement: Double,   // gain moyen de rendement/risque sur « garder », période d'entraînement, 5 cryptos
    val finEntrainement: Long,
    val podium: List<Pair<Regle, Double>>,
    val rapport: RapportAtelier,
)

data class Epreuve(val titre: String, val reussie: Boolean, val points: Int, val max: Int, val detail: String)

data class RapportAtelier(
    val regle: Regle,
    val intervalle: String,
    val unite: String,
    val debut: Long,
    val coupure: Long,
    val fin: Long,
    val complet: Perf,
    val completGarder: Perf,
    val test: Perf,
    val testGarder: Perf,
    val entrainement: Perf,
    val p: Double,
    val marches: List<ResultatMarche>,
    val voisins: List<Pair<String, Double>>,
    val voisinsOk: Double,
    val fraisDoubles: Perf,
    val annees: List<Triple<Int, Double, Double>>,
    val epreuves: List<Epreuve>,
    val score: Int,
    val courbe: List<Double>,
    val courbeGarder: List<Double>,
    val portefeuille: Portefeuille?,
    val glissant: Glissant?,
) {
    val verdict get() = when {
        score >= 75 -> "Solide. Elle mérite un long essai en démo, dans tes parties."
        score >= 50 -> "Prometteuse, mais fragile. Simplifie-la et reteste."
        score >= 25 -> "Surtout de la chance. Les résultats ne tiennent pas hors du passé."
        else -> "À oublier. Le marché seul fait mieux, ou le hasard fait aussi bien."
    }
}

object Atelier {
    const val PRINCIPAL = "BNBUSDT"
    val AUTRES = listOf("BTCUSDT", "ETHUSDT", "SOLUSDT", "XRPUSDT")
    private const val CHAUFFE = 200

    // ───── Positions : fraction investie (0 à 1) décidée à la clôture i, appliquée au mouvement i → i+1 ─────
    fun positions(c: DoubleArray, r: Regle): DoubleArray {
        val n = c.size
        val mt = if (r.tendance > 0) Indicateurs.mm(c, r.tendance) else null
        val mc = if (r.court > 0 && r.long > r.court) Indicateurs.mm(c, r.court) else null
        val ml = if (mc != null) Indicateurs.mm(c, r.long) else null
        val rsi = if (r.rsiMax > 0) Indicateurs.rsi(c) else null
        // agitation : écart-type des variations sur 20 bougies, comparé à sa moyenne sur 200
        val lr = DoubleArray(n) { if (it == 0) 0.0 else ln(c[it] / c[it - 1]) }
        val vol = if (r.calme || r.tailleVol) Indicateurs.ecartType(lr, 20) else null
        val volMoy = vol?.let { v -> Indicateurs.mm(DoubleArray(n) { if (v[it].isNaN()) 0.0 else v[it] }, 200) }

        val pos = DoubleArray(n)
        var dedans = false
        var arme = true
        var sommet = 0.0
        for (i in 0 until n) {
            var ok = true
            if (mt != null) ok = ok && !mt[i].isNaN() && c[i] > mt[i]
            if (mc != null && ml != null) ok = ok && !ml[i].isNaN() && mc[i] > ml[i]
            if (r.momentum > 0) ok = ok && i >= r.momentum && c[i] > c[i - r.momentum]
            if (rsi != null) ok = ok && !rsi[i].isNaN() && rsi[i] < r.rsiMax
            if (r.calme && vol != null && volMoy != null) ok = ok && i >= 220 && !vol[i].isNaN() && vol[i] < volMoy[i]
            if (!ok) arme = true // le stop se réarme dès que les conditions retombent
            if (dedans) {
                sommet = max(sommet, c[i])
                val stopTouche = r.stop > 0 && c[i] < sommet * (1 - r.stop / 100.0)
                if (!ok || stopTouche) { dedans = false; if (stopTouche) arme = false }
            } else if (ok && arme) {
                dedans = true; sommet = c[i]
            }
            var taille = if (dedans) 1.0 else 0.0
            if (dedans && r.tailleVol && vol != null && volMoy != null && i >= 220 && vol[i] > 0) {
                taille = min(1.0, volMoy[i] / vol[i])
            }
            pos[i] = taille
        }
        return pos
    }

    fun rejouer(c: DoubleArray, pos: DoubleArray, a: Int, b: Int, cout: Double = COUT_ORDRE): DoubleArray {
        if (b <= a) return DoubleArray(0)
        val r = DoubleArray(b - a)
        var prec = 0.0
        for (i in a until b) {
            r[i - a] = pos[i] * (c[i + 1] / c[i] - 1) - cout * abs(pos[i] - prec)
            prec = pos[i]
        }
        return r
    }

    fun perf(rets: DoubleArray, pos: DoubleArray?, a: Int, pa: Double): Perf {
        if (rets.isEmpty()) return Perf(0.0, 0.0, 0.0, 0.0, 0, 0.0)
        var cap = 1.0; var sommet = 1.0; var pire = 0.0; var s = 0.0; var s2 = 0.0
        for (x in rets) {
            cap *= 1 + x; sommet = max(sommet, cap); pire = min(pire, cap / sommet - 1); s += x; s2 += x * x
        }
        val n = rets.size
        val m = s / n
        val et = sqrt(max(s2 / n - m * m, 0.0))
        var trades = 0; var expo = 0.0
        if (pos != null) {
            var prec = 0.0
            for (k in 0 until n) { val p = pos[a + k]; if (p > 0 && prec == 0.0) trades++; expo += p; prec = p }
        }
        return Perf(
            total = cap - 1,
            parAn = if (cap > 0) cap.pow(pa / n) - 1 else -1.0,
            sharpe = if (et > 0) m / et * sqrt(pa) else 0.0,
            chuteMax = pire,
            trades = trades,
            expo = if (pos != null) expo / n else 1.0,
        )
    }

    private fun garder(c: DoubleArray, a: Int, b: Int, pa: Double): Perf {
        val un = DoubleArray(c.size) { 1.0 }
        return perf(rejouer(c, un, a, b, 0.0), null, a, pa)
    }

    /** Variantes voisines : chaque réglage actif ±30 %. */
    private fun voisins(r: Regle): List<Pair<String, Regle>> = buildList {
        fun v(x: Int, f: Double, mini: Int) = max(mini, (x * f).roundToInt())
        for (f in listOf(0.7, 1.3)) {
            val s = if (f < 1) "−30 %" else "+30 %"
            if (r.tendance > 0) add("Moyenne $s" to r.copy(tendance = v(r.tendance, f, 2)))
            if (r.court > 0 && r.long > r.court) add("Croisement $s" to r.copy(court = v(r.court, f, 1), long = max(v(r.long, f, 3), v(r.court, f, 1) + 1)))
            if (r.momentum > 0) add("Momentum $s" to r.copy(momentum = v(r.momentum, f, 2)))
            if (r.rsiMax > 0) add("RSI $s" to r.copy(rsiMax = min(95, max(51, r.rsiMax + if (f < 1) -8 else 8))))
            if (r.stop > 0) add("Stop $s" to r.copy(stop = v(r.stop, f, 1)))
        }
    }

    suspend fun analyser(
        donnees: Map<String, List<Bougie>>,
        intervalle: String,
        unite: String,
        r: Regle,
        melanges: Int = 200,
        progression: (String) -> Unit = {},
    ): RapportAtelier = withContext(Dispatchers.Default) {
        val bp = donnees.getValue(PRINCIPAL)
        val c = DoubleArray(bp.size) { bp[it].c }
        val t = LongArray(bp.size) { bp[it].t }
        require(c.size >= CHAUFFE + 200) { "Pas assez d'historique (${c.size} bougies)" }
        val pa = parAn(intervalle)
        val fin = c.size - 1
        val coupure = CHAUFFE + ((fin - CHAUFFE) * 0.7).toInt()

        progression("Ta règle sur le BNB…")
        val pos = positions(c, r)
        val retsComplet = rejouer(c, pos, CHAUFFE, fin)
        val complet = perf(retsComplet, pos, CHAUFFE, pa)
        val completG = garder(c, CHAUFFE, fin, pa)
        val entr = perf(rejouer(c, pos, CHAUFFE, coupure), pos, CHAUFFE, pa)
        val test = perf(rejouer(c, pos, coupure, fin), pos, coupure, pa)
        val testG = garder(c, coupure, fin, pa)

        // 2. Le hasard
        val rnd = java.util.Random(7)
        var aussiBien = 0
        for (k in 0 until melanges) {
            if (k % 20 == 0) progression("Test du hasard : ${k * 100 / melanges} %")
            val cm = Backtest.melanger(c, coupure, rnd)
            val pm = positions(cm, r)
            if (perf(rejouer(cm, pm, coupure, fin), pm, coupure, pa).sharpe >= test.sharpe) aussiBien++
            if (k % 10 == 0) yield()
        }
        val p = (aussiBien + 1.0) / (melanges + 1)

        // 3. Les autres marchés
        progression("Les autres marchés…")
        val marches = mutableListOf(ResultatMarche(PRINCIPAL, complet, completG))
        for (s in AUTRES) {
            val b = donnees[s] ?: continue
            if (b.size < CHAUFFE + 200) continue
            val cs = DoubleArray(b.size) { b[it].c }
            val ps = positions(cs, r)
            marches += ResultatMarche(s, perf(rejouer(cs, ps, CHAUFFE, cs.size - 1), ps, CHAUFFE, pa), garder(cs, CHAUFFE, cs.size - 1, pa))
            yield()
        }

        // 4. Les voisins
        progression("Réglages voisins…")
        val vs = voisins(r).map { (nom, rv) ->
            val pv = positions(c, rv)
            nom to perf(rejouer(c, pv, CHAUFFE, fin), pv, CHAUFFE, pa).sharpe
        }
        val voisinsOk = if (vs.isEmpty()) 1.0 else vs.count { it.second > completG.sharpe }.toDouble() / vs.size

        // 5. Frais doublés
        val frais2 = perf(rejouer(c, pos, coupure, fin, 2 * COUT_ORDRE), pos, coupure, pa)

        // 6. Année par année
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        val parAnnee = linkedMapOf<Int, DoubleArray>()
        for (i in CHAUFFE until fin) {
            cal.timeInMillis = t[i + 1]
            val a = cal.get(Calendar.YEAR)
            val acc = parAnnee.getOrPut(a) { doubleArrayOf(1.0, 1.0, 0.0) }
            acc[0] *= 1 + retsComplet[i - CHAUFFE]
            acc[1] *= c[i + 1] / c[i]
            acc[2] += 1.0
        }
        val annees = parAnnee.filter { it.value[2] >= pa / 6 }.map { (a, v) -> Triple(a, v[0] - 1, v[1] - 1) }
        val anneesOk = if (annees.isEmpty()) 0.0 else annees.count { it.second >= it.third }.toDouble() / annees.size

        // ───── Les six épreuves ─────
        val autres = marches.drop(1)
        val partAutres = if (autres.isEmpty()) 0.0 else autres.count { it.ameliore }.toDouble() / autres.size
        val epreuves = listOf(
            Epreuve("Hors échantillon", test.sharpe > testG.sharpe, if (test.sharpe > testG.sharpe) 20 else 0, 20,
                "Sur les 30 % finaux : rendement/risque ${f2(test.sharpe)} contre ${f2(testG.sharpe)} en gardant."),
            Epreuve("Plus fort que le hasard", p < 0.05, if (p < 0.05) 20 else if (p < 0.2) 8 else 0, 20,
                "${(p * 100).roundToInt()} % des marchés mélangés font aussi bien (il faut moins de 5 %)."),
            Epreuve("Sur les autres cryptos", partAutres >= 0.75, (20 * partAutres).roundToInt(), 20,
                "Améliore le rendement/risque sur ${autres.count { it.ameliore }} marché(s) sur ${autres.size}."),
            Epreuve("Réglages voisins", voisinsOk >= 0.7, (20 * voisinsOk).roundToInt(), 20,
                if (vs.isEmpty()) "Aucun réglage à faire varier." else "${vs.count { it.second > completG.sharpe }} variante(s) sur ${vs.size} battent encore « garder »."),
            Epreuve("Frais doublés", frais2.sharpe > testG.sharpe, if (frais2.sharpe > testG.sharpe) 10 else 0, 10,
                "Avec ${String.format(java.util.Locale.FRANCE, "%.2f", 2 * COUT_ORDRE * 100)} % par ordre : ${f2(frais2.sharpe)} contre ${f2(testG.sharpe)}."),
            Epreuve("Année par année", anneesOk >= 0.5, (10 * anneesOk).roundToInt(), 10,
                "Fait mieux que « garder » ${annees.count { it.second >= it.third }} année(s) sur ${annees.size}."),
        )
        RapportAtelier(
            r, intervalle, unite, t[CHAUFFE], t[coupure], t[fin], complet, completG, test, testG, entr, p,
            marches, vs, voisinsOk, frais2, annees, epreuves, epreuves.sumOf { it.points },
            Backtest.courbe(retsComplet), Backtest.courbe(rejouer(c, DoubleArray(c.size) { 1.0 }, CHAUFFE, fin, 0.0)),
            run { progression("Portefeuille de cryptos…"); portefeuille(donnees, r, pa) },
            run { progression("Réglage glissant…"); glissant(c, t, r, pa) },
        )
    }

    // ───── Recherche automatique ─────
    // Piège n°1 du trading : essayer des centaines de règles et garder la plus belle, c'est fabriquer de la chance.
    // Garde-fous : recherche sur la période d'entraînement seulement (même date de coupure pour toutes les cryptos),
    // jugée sur les 5 cryptos à la fois, règles courtes (2 conditions au plus) pénalisées par leur nombre de réglages,
    // préférence aux règles dont les voisins marchent aussi, puis verdict sur la période jamais vue.

    private fun regleAuHasard(rnd: java.util.Random): Regle {
        fun <T> un(l: List<T>) = l[rnd.nextInt(l.size)]
        var r = Regle(tendance = 0)
        val choix = listOf("tendance", "croisement", "momentum", "rsi", "calme").shuffled(rnd).take(1 + rnd.nextInt(2))
        for (c in choix) r = when (c) {
            "tendance" -> r.copy(tendance = un(listOf(20, 30, 50, 75, 100, 150, 200, 250)))
            "croisement" -> { val a = un(listOf(5, 10, 15, 20, 30, 50)); r.copy(court = a, long = un(listOf(50, 75, 100, 150, 200, 250).filter { it > a * 2 })) }
            "momentum" -> r.copy(momentum = un(listOf(10, 20, 30, 50, 100, 150, 200)))
            "rsi" -> r.copy(rsiMax = un(listOf(65, 70, 75, 80, 85)))
            else -> r.copy(calme = true)
        }
        if (rnd.nextBoolean()) r = r.copy(stop = un(listOf(5, 8, 10, 15, 20, 25)))
        if (rnd.nextInt(10) < 3) r = r.copy(tailleVol = true)
        return r
    }

    private fun reglages(r: Regle) = listOf(r.tendance > 0, r.court > 0, r.momentum > 0, r.rsiMax > 0, r.calme, r.stop > 0, r.tailleVol).count { it }

    suspend fun chercher(
        donnees: Map<String, List<Bougie>>,
        intervalle: String,
        unite: String,
        essais: Int = 300,
        progression: (String) -> Unit = {},
    ): Recherche = withContext(Dispatchers.Default) {
        val pa = parAn(intervalle)
        val bp = donnees.getValue(PRINCIPAL)
        require(bp.size >= CHAUFFE + 200) { "Pas assez d'historique (${bp.size} bougies)" }
        val coupureBnb = CHAUFFE + ((bp.size - 1 - CHAUFFE) * 0.7).toInt()
        val tCoupure = bp[coupureBnb].t
        // chaque crypto coupée à la même date : rien de la période de test ne sert à chercher
        class Serie(val c: DoubleArray, val fin: Int, val garder: Double)
        val series = donnees.values.mapNotNull { b ->
            val fin = b.indexOfFirst { it.t >= tCoupure }.let { if (it < 0) b.size - 1 else it }
            if (fin < CHAUFFE + 150) null else {
                val c = DoubleArray(b.size) { b[it].c }
                Serie(c, fin, garder(c, CHAUFFE, fin, pa).sharpe)
            }
        }
        fun objectif(r: Regle): Double {
            var somme = 0.0
            var achats = 0
            for (s in series) {
                val pos = positions(s.c, r)
                val pf = perf(rejouer(s.c, pos, CHAUFFE, s.fin), pos, CHAUFFE, pa)
                somme += pf.sharpe - s.garder
                achats += pf.trades
            }
            if (achats < 3 * series.size) return Double.NEGATIVE_INFINITY // trop peu d'achats pour juger
            return somme / series.size - 0.03 * reglages(r)
        }

        val rnd = java.util.Random(System.currentTimeMillis())
        val candidats = LinkedHashSet<Regle>()
        // les classiques de la recherche, toujours dans la course
        candidats += listOf(Regle(tendance = 50), Regle(tendance = 100), Regle(tendance = 200), Regle(tendance = 0, court = 20, long = 100),
            Regle(tendance = 0, court = 50, long = 200), Regle(tendance = 0, momentum = 50), Regle(tendance = 100, stop = 15))
        while (candidats.size < essais) candidats += regleAuHasard(rnd)
        val notes = ArrayList<Pair<Regle, Double>>(candidats.size)
        for ((k, r) in candidats.withIndex()) {
            if (k % 15 == 0) progression("Recherche : ${k * 100 / candidats.size} % (${candidats.size} règles)")
            notes += r to objectif(r)
            if (k % 5 == 0) yield()
        }
        // les 10 meilleures : on préfère celles dont les réglages voisins marchent aussi
        progression("Vérification des voisins des meilleures…")
        val top = notes.filter { it.second.isFinite() }.sortedByDescending { it.second }.take(10)
        require(top.isNotEmpty()) { "Aucune règle n'a fait assez d'achats pour être jugée" }
        val stables = top.map { (r, o) ->
            val vs = voisins(r).map { objectif(it.second) }.filter { it.isFinite() }
            val moyVoisins = if (vs.isEmpty()) o else vs.average()
            Triple(r, o, 0.5 * o + 0.5 * moyVoisins)
        }.sortedByDescending { it.third }
        val gagnante = stables.first()
        progression("Verdict sur la période jamais vue…")
        val rapport = analyser(donnees, intervalle, unite, gagnante.first, progression = progression)
        Recherche(candidats.size, gagnante.first, gagnante.second, tCoupure, stables.take(3).map { it.first to it.second }, rapport)
    }

    // ───── Portefeuille : toutes les cryptos à parts égales, sur la période commune ─────
    fun portefeuille(donnees: Map<String, List<Bougie>>, r: Regle, pa: Double): Portefeuille? {
        val series = donnees.filterValues { it.size >= CHAUFFE + 200 }
        if (series.size < 2) return null
        // instants communs à toutes les cryptos
        var communs: Set<Long> = series.values.first().map { it.t }.toSet()
        for (b in series.values) communs = communs intersect b.map { it.t }.toSet()
        val temps = communs.sorted()
        if (temps.size < CHAUFFE + 100) return null
        val n = temps.size
        val retR = DoubleArray(n - 1)
        val retG = DoubleArray(n - 1)
        val retB = DoubleArray(n - 1)
        for ((sym, b) in series) {
            val cs = DoubleArray(b.size) { b[it].c }
            val pos = positions(cs, r) // calculées sur tout l'historique de la crypto : rien du futur
            val index = HashMap<Long, Int>(b.size * 2).apply { b.forEachIndexed { i, x -> put(x.t, i) } }
            var prec = 0.0
            for (k in 0 until n - 1) {
                val i = index.getValue(temps[k])
                val j = index.getValue(temps[k + 1])
                val mouvement = cs[j] / cs[i] - 1
                val x = pos[i] * mouvement - COUT_ORDRE * abs(pos[i] - prec)
                prec = pos[i]
                retR[k] += x / series.size
                retG[k] += mouvement / series.size
                if (sym == PRINCIPAL) retB[k] = x
            }
        }
        val a = CHAUFFE // laisse aux moyennes le temps de démarrer partout
        val rR = retR.copyOfRange(a, retR.size)
        val rG = retG.copyOfRange(a, retG.size)
        val rB = retB.copyOfRange(a, retB.size)
        return Portefeuille(series.keys.toList(), temps[a], perf(rR, null, 0, pa), perf(rG, null, 0, pa), perf(rB, null, 0, pa),
            Backtest.courbe(rR), Backtest.courbe(rG))
    }

    // ───── Réglage glissant ─────
    private val ECHELLES = listOf(0.5, 0.7, 1.0, 1.4, 2.0)

    private fun echelle(r: Regle, f: Double): Regle {
        fun v(x: Int, mini: Int) = if (x == 0) 0 else max(mini, (x * f).roundToInt())
        val court = v(r.court, 1)
        return r.copy(tendance = v(r.tendance, 2), court = court, long = if (r.long == 0) 0 else max(v(r.long, 3), court + 1),
            momentum = v(r.momentum, 2), stop = v(r.stop, 1))
    }

    fun glissant(c: DoubleArray, t: LongArray, r: Regle, pa: Double): Glissant? {
        val mois = max(1, (pa / 12).roundToInt())
        val fenetre = 12 * mois
        val debut = CHAUFFE + fenetre
        if (c.size < debut + 3 * mois) return null
        val variantes = ECHELLES.map { positions(c, echelle(r, it)) }
        val retsVar = variantes.map { rejouer(c, it, 0, c.size - 1) } // rendement de chaque bougie, sans frais de changement entre variantes
        val pos = DoubleArray(c.size)
        val choisies = mutableListOf<Double>()
        var k = debut
        while (k < c.size - 1) {
            val finBloc = minOf(k + mois, c.size - 1)
            // meilleure échelle sur les 12 derniers mois (que du passé)
            var meilleure = 2
            var meilleurSharpe = Double.NEGATIVE_INFINITY
            for (v in variantes.indices) {
                val sh = perf(retsVar[v].copyOfRange(k - fenetre, k), null, 0, pa).sharpe
                if (sh > meilleurSharpe) { meilleurSharpe = sh; meilleure = v }
            }
            choisies += ECHELLES[meilleure]
            for (i in k until finBloc) pos[i] = variantes[meilleure][i]
            k = finBloc
        }
        val fin = c.size - 1
        val fixe = positions(c, r)
        return Glissant(t[debut], perf(rejouer(c, pos, debut, fin), pos, debut, pa), perf(rejouer(c, fixe, debut, fin), fixe, debut, pa),
            garder(c, debut, fin, pa), choisies)
    }

    private fun f2(x: Double) = String.format(java.util.Locale.FRANCE, "%.2f", x)
}
