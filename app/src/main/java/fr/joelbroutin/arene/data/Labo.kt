package fr.joelbroutin.arene.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/** Frais + glissement par ordre, comme dans l'Arène. */
const val COUT_ORDRE = FRAIS + GLISSEMENT

/** Bougies ignorées au début pour que tous les indicateurs soient prêts. */
private const val CHAUFFE = 200

fun parAn(intervalle: String) = when (intervalle) {
    "1m" -> 525_600.0
    "5m" -> 105_120.0
    "15m" -> 35_040.0
    "1h" -> 8_760.0
    "4h" -> 2_190.0
    "1d" -> 365.0
    else -> 35_040.0
}

typealias Params = Map<String, Double>

// ───────────────────────── Indicateurs ─────────────────────────

object Indicateurs {
    fun mm(x: DoubleArray, n: Int): DoubleArray {
        val out = DoubleArray(x.size) { Double.NaN }
        var s = 0.0
        for (i in x.indices) {
            s += x[i]
            if (i >= n) s -= x[i - n]
            if (i >= n - 1) out[i] = s / n
        }
        return out
    }

    fun ecartType(x: DoubleArray, n: Int): DoubleArray {
        val out = DoubleArray(x.size) { Double.NaN }
        var s = 0.0
        var s2 = 0.0
        for (i in x.indices) {
            s += x[i]; s2 += x[i] * x[i]
            if (i >= n) { s -= x[i - n]; s2 -= x[i - n] * x[i - n] }
            if (i >= n - 1) {
                val m = s / n
                out[i] = sqrt(max(s2 / n - m * m, 0.0))
            }
        }
        return out
    }

    fun rsi(x: DoubleArray, n: Int = 14): DoubleArray {
        val out = DoubleArray(x.size) { Double.NaN }
        if (x.size <= n) return out
        var g = 0.0
        var p = 0.0
        for (i in 1..n) {
            val d = x[i] - x[i - 1]
            if (d > 0) g += d else p -= d
        }
        g /= n; p /= n
        for (i in n until x.size) {
            if (i > n) {
                val d = x[i] - x[i - 1]
                g = (g * (n - 1) + max(d, 0.0)) / n
                p = (p * (n - 1) + max(-d, 0.0)) / n
            }
            out[i] = if (p == 0.0) 100.0 else 100 - 100 / (1 + g / p)
        }
        return out
    }

    /** Plus haut ou plus bas des n clôtures PRÉCÉDENTES (sans la bougie actuelle). */
    fun extremes(x: DoubleArray, n: Int, haut: Boolean): DoubleArray {
        val out = DoubleArray(x.size) { Double.NaN }
        for (i in n until x.size) {
            var v = x[i - n]
            for (j in i - n + 1 until i) v = if (haut) max(v, x[j]) else minOf(v, x[j])
            out[i] = v
        }
        return out
    }
}

// ───────────────────────── Stratégies ─────────────────────────
// Chacune renvoie une position par bougie : 1 = investi, 0 = en dollars.
// La position décidée à la clôture i s'applique au mouvement i → i+1 : pas de triche sur le futur.

class Strategie(
    val cle: String,
    val titre: String,
    val desc: String,
    val grille: List<Params>,
    val signal: (DoubleArray, Params) -> IntArray,
)

object Strategies {
    private fun Params.i(k: String) = getValue(k).toInt()

    val achatGarde = Strategie(
        "achat_garde", "Acheter et garder", "La référence à battre : on achète, on ne touche plus à rien.",
        listOf(emptyMap()),
    ) { c, _ -> IntArray(c.size) { 1 } }

    val croisement = Strategie(
        "croisement", "Croisement de moyennes", "Investi quand la moyenne courte passe au-dessus de la longue.",
        listOf(5, 10, 20, 30, 50).flatMap { a -> listOf(50, 100, 150, 200).filter { a < it }.map { b -> mapOf("rapide" to a.toDouble(), "lente" to b.toDouble()) } },
    ) { c, p ->
        val f = Indicateurs.mm(c, p.i("rapide"))
        val s = Indicateurs.mm(c, p.i("lente"))
        IntArray(c.size) { if (!f[it].isNaN() && !s[it].isNaN() && f[it] > s[it]) 1 else 0 }
    }

    val rsi = Strategie(
        "rsi", "RSI (rebond)", "Achète quand le RSI est très bas (survente), revend quand il remonte.",
        listOf(20, 25, 30, 35).flatMap { a -> listOf(50, 60, 70).map { b -> mapOf("bas" to a.toDouble(), "haut" to b.toDouble()) } },
    ) { c, p ->
        val r = Indicateurs.rsi(c)
        var etat = 0
        IntArray(c.size) {
            val v = r[it]
            if (!v.isNaN()) {
                if (etat == 0 && v < p.getValue("bas")) etat = 1
                else if (etat == 1 && v > p.getValue("haut")) etat = 0
            }
            etat
        }
    }

    val cassure = Strategie(
        "cassure", "Cassure (Donchian)", "Achète quand le prix dépasse son plus haut récent, sort sur un plus bas.",
        listOf(10, 20, 55).flatMap { a -> listOf(5, 10, 20).filter { it <= a }.map { b -> mapOf("entree" to a.toDouble(), "sortie" to b.toDouble()) } },
    ) { c, p ->
        val h = Indicateurs.extremes(c, p.i("entree"), true)
        val b = Indicateurs.extremes(c, p.i("sortie"), false)
        var etat = 0
        IntArray(c.size) {
            if (etat == 0 && !h[it].isNaN() && c[it] > h[it]) etat = 1
            else if (etat == 1 && !b[it].isNaN() && c[it] < b[it]) etat = 0
            etat
        }
    }

    val bollinger = Strategie(
        "bollinger", "Bandes de Bollinger", "Achète les chutes sous la bande basse, revend au retour à la moyenne.",
        listOf(10, 20, 30).flatMap { n -> listOf(1.5, 2.0, 2.5).map { k -> mapOf("n" to n.toDouble(), "k" to k) } },
    ) { c, p ->
        val m = Indicateurs.mm(c, p.i("n"))
        val e = Indicateurs.ecartType(c, p.i("n"))
        val k = p.getValue("k")
        var etat = 0
        IntArray(c.size) {
            if (!m[it].isNaN()) {
                if (etat == 0 && c[it] < m[it] - k * e[it]) etat = 1
                else if (etat == 1 && c[it] > m[it]) etat = 0
            }
            etat
        }
    }

    val momentum = Strategie(
        "momentum", "Momentum", "Investi si le prix est plus haut qu'il y a n bougies.",
        listOf(10, 20, 30, 60, 90).map { mapOf("n" to it.toDouble()) },
    ) { c, p ->
        val n = p.i("n")
        IntArray(c.size) { if (it >= n && c[it] > c[it - n]) 1 else 0 }
    }

    val toutes = listOf(achatGarde, croisement, rsi, cassure, bollinger, momentum)
    fun par(cle: String) = toutes.first { it.cle == cle }
}

// ───────────────────────── Moteur de test ─────────────────────────

data class Mesures(
    val total: Double,
    val sharpe: Double,
    val chuteMax: Double,
    val trades: Int,
    val reussite: Double,
    val expo: Double,
)

object Backtest {
    /** Rendements de la stratégie de la bougie a à b, en démarrant en dollars, frais à chaque changement. */
    fun rejouer(c: DoubleArray, pos: IntArray, a: Int, b: Int, cout: Double = COUT_ORDRE): DoubleArray {
        if (b <= a) return DoubleArray(0)
        val r = DoubleArray(b - a)
        var prec = 0
        for (i in a until b) {
            val p = pos[i]
            r[i - a] = p * (c[i + 1] / c[i] - 1) - cout * abs(p - prec)
            prec = p
        }
        return r
    }

    fun mesures(rets: DoubleArray, pos: IntArray, a: Int, parAn: Double): Mesures {
        if (rets.isEmpty()) return Mesures(0.0, 0.0, 0.0, 0, 0.0, 0.0)
        var cap = 1.0
        var sommet = 1.0
        var pire = 0.0
        var somme = 0.0
        var somme2 = 0.0
        for (r in rets) {
            cap *= 1 + r
            sommet = max(sommet, cap)
            pire = minOf(pire, cap / sommet - 1)
            somme += r; somme2 += r * r
        }
        val n = rets.size
        val moy = somme / n
        val et = sqrt(max(somme2 / n - moy * moy, 0.0))
        var trades = 0
        var gagnants = 0
        var enCours = false
        var capTrade = 1.0
        var expo = 0
        for (k in 0 until n) {
            val p = pos[a + k]
            expo += p
            if (p == 1 && !enCours) { trades++; enCours = true; capTrade = 1.0 }
            if (enCours) capTrade *= 1 + rets[k]
            if (p == 0 && enCours) { enCours = false; if (capTrade > 1) gagnants++ }
        }
        if (enCours && capTrade > 1) gagnants++
        return Mesures(
            total = cap - 1,
            sharpe = if (et > 0) moy / et * sqrt(parAn) else 0.0,
            chuteMax = pire,
            trades = trades,
            reussite = if (trades > 0) gagnants.toDouble() / trades else 0.0,
            expo = expo.toDouble() / n,
        )
    }

    fun courbe(rets: DoubleArray): List<Double> {
        val out = ArrayList<Double>(rets.size + 1)
        var cap = 1.0
        out.add(cap)
        for (r in rets) { cap *= 1 + r; out.add(cap) }
        return out
    }

    /** Garde le passé réel jusqu'à `debut`, puis rejoue les mêmes variations dans un ordre aléatoire. */
    fun melanger(c: DoubleArray, debut: Int, rnd: java.util.Random): DoubleArray {
        val logs = DoubleArray(c.size - 1 - debut) { ln(c[debut + it + 1] / c[debut + it]) }
        for (i in logs.size - 1 downTo 1) {
            val j = rnd.nextInt(i + 1)
            val t = logs[i]; logs[i] = logs[j]; logs[j] = t
        }
        val out = c.copyOf()
        for (k in logs.indices) out[debut + k + 1] = out[debut + k] * exp(logs[k])
        return out
    }
}

// ───────────────────────── Rapport ─────────────────────────

data class ResultatStrategie(
    val strategie: Strategie,
    val params: Params,
    val sharpeEntrainement: Double,
    val test: Mesures,
    val p: Double?,
    val courbe: List<Double>,
)

data class RapportLabo(
    val intervalle: String,
    val nbBougies: Int,
    val debutEntrainement: Long,
    val debutTest: Long,
    val fin: Long,
    val resultats: List<ResultatStrategie>,
    val seuil: Double,
    val precisionDirection: Double,
    val baseDirection: Double,
    val zDirection: Double,
    val gainDirection: Double,
    val courbeDirection: List<Double>,
    val sigma: Double,
    val dans1: Double,
    val dans2: Double,
    val corVolatilite: Double,
    val corDirection: Double,
    val dernierPrix: Double,
    val gagnantes: List<String>,
) {
    val reference get() = resultats.first()
}

object Labo {
    suspend fun analyser(
        bougies: List<Bougie>,
        intervalle: String,
        melanges: Int = 200,
        progression: (String) -> Unit = {},
    ): RapportLabo = withContext(Dispatchers.Default) {
        val c = DoubleArray(bougies.size) { bougies[it].c }
        val t = LongArray(bougies.size) { bougies[it].t }
        require(c.size >= CHAUFFE + 150) { "Pas assez de données (${c.size} bougies)" }
        val pa = parAn(intervalle)
        val fin = c.size - 1
        val coupure = CHAUFFE + ((fin - CHAUFFE) * 0.7).toInt()

        progression("Réglage des stratégies sur le passé…")
        val resultats = mutableListOf<ResultatStrategie>()
        for (s in Strategies.toutes) {
            var meilleur: Triple<Params, Mesures, IntArray>? = null
            for (params in s.grille) {
                val pos = s.signal(c, params)
                val m = Backtest.mesures(Backtest.rejouer(c, pos, CHAUFFE, coupure), pos, CHAUFFE, pa)
                if ((m.trades >= 3 || s.cle == "achat_garde") && (meilleur == null || m.sharpe > meilleur.second.sharpe)) {
                    meilleur = Triple(params, m, pos)
                }
            }
            yield()
            meilleur ?: continue
            val rets = Backtest.rejouer(c, meilleur.third, coupure, fin)
            resultats += ResultatStrategie(
                s, meilleur.first, meilleur.second.sharpe,
                Backtest.mesures(rets, meilleur.third, coupure, pa), null, Backtest.courbe(rets),
            )
        }

        // Test du hasard : on rejoue chaque stratégie sur des marchés aux mêmes variations, mélangées
        val rnd = java.util.Random(42)
        val compte = IntArray(resultats.size)
        for (k in 0 until melanges) {
            if (k % 10 == 0) progression("Test du hasard : ${k * 100 / melanges} %")
            val cm = Backtest.melanger(c, coupure, rnd)
            for ((i, r) in resultats.withIndex()) {
                if (i == 0) continue
                val pos = r.strategie.signal(cm, r.params)
                val m = Backtest.mesures(Backtest.rejouer(cm, pos, coupure, fin), pos, coupure, pa)
                if (m.sharpe >= r.test.sharpe) compte[i]++
            }
            yield()
        }
        for (i in 1 until resultats.size) resultats[i] = resultats[i].copy(p = (compte[i] + 1.0) / (melanges + 1))

        progression("Prédiction de la direction…")
        val dir = direction(c, coupure, pa)
        progression("Volatilité…")
        val vol = volatilite(c, coupure)

        val seuil = 0.05 / max(resultats.size - 1, 1)
        val ref = resultats[0].test.sharpe
        val gagnantes = resultats.drop(1).filter { (it.p ?: 1.0) < seuil && it.test.sharpe > ref }.map { it.strategie.titre }

        RapportLabo(
            intervalle, c.size, t[CHAUFFE], t[coupure], t[fin], resultats, seuil,
            dir.precision, dir.base, dir.z, dir.gain, dir.courbe,
            vol[0], vol[1], vol[2], vol[3], vol[4], c[fin], gagnantes,
        )
    }

    private class Direction(val precision: Double, val base: Double, val z: Double, val gain: Double, val courbe: List<Double>)

    private fun direction(c: DoubleArray, coupure: Int, pa: Double): Direction {
        val r = Indicateurs.rsi(c)
        val m20 = Indicateurs.mm(c, 20)
        val rend = DoubleArray(c.size) { if (it == 0) 0.0 else c[it] / c[it - 1] - 1 }
        val vol = Indicateurs.ecartType(rend, 20)
        fun x(i: Int): DoubleArray? {
            if (i < 30 || r[i].isNaN() || m20[i].isNaN() || vol[i].isNaN()) return null
            return doubleArrayOf(
                c[i] / c[i - 1] - 1, c[i] / c[i - 3] - 1, c[i] / c[i - 7] - 1, c[i] / c[i - 30] - 1,
                r[i] / 100 - 0.5, c[i] / m20[i] - 1, vol[i],
            )
        }
        val train = (CHAUFFE until coupure).mapNotNull { i -> x(i)?.let { i to it } }
        val test = (coupure until c.size - 1).mapNotNull { i -> x(i)?.let { i to it } }
        val k = 7
        val moy = DoubleArray(k) { j -> train.sumOf { it.second[j] } / train.size }
        val et = DoubleArray(k) { j -> sqrt(train.sumOf { (it.second[j] - moy[j]).pow(2) } / train.size).takeIf { it > 0 } ?: 1.0 }
        val z = train.map { (_, v) -> DoubleArray(k) { (v[it] - moy[it]) / et[it] } }
        val y = train.map { (i, _) -> if (c[i + 1] > c[i]) 1.0 else 0.0 }
        val w = DoubleArray(k)
        var b = 0.0
        repeat(300) {
            val gw = DoubleArray(k)
            var gb = 0.0
            for (n in z.indices) {
                var s = b
                for (j in 0 until k) s += w[j] * z[n][j]
                val p = 1 / (1 + exp(-s.coerceIn(-30.0, 30.0)))
                val d = p - y[n]
                gb += d
                for (j in 0 until k) gw[j] += d * z[n][j]
            }
            b -= 0.1 * gb / z.size
            for (j in 0 until k) w[j] -= 0.1 * (gw[j] / z.size + 0.01 * w[j])
        }
        fun proba(v: DoubleArray): Double {
            var s = b
            for (j in 0 until k) s += w[j] * (v[j] - moy[j]) / et[j]
            return 1 / (1 + exp(-s.coerceIn(-30.0, 30.0)))
        }
        val pos = IntArray(c.size)
        var bons = 0
        var hausses = 0
        for ((i, v) in test) {
            val haut = proba(v) > 0.5
            val vrai = c[i + 1] > c[i]
            if (haut == vrai) bons++
            if (vrai) hausses++
            pos[i] = if (haut) 1 else 0
        }
        val n = test.size.coerceAtLeast(1)
        val hausse = hausses.toDouble() / n
        val base = max(hausse, 1 - hausse)
        val precision = bons.toDouble() / n
        val rets = Backtest.rejouer(c, pos, coupure, c.size - 1)
        return Direction(
            precision, base, (precision - base) / sqrt(base * (1 - base) / n),
            Backtest.courbe(rets).last() - 1, Backtest.courbe(rets),
        )
    }

    /** [sigma prochaine bougie, couverture ±1σ, couverture ±2σ, corrélation volatilité, corrélation direction] */
    private fun volatilite(c: DoubleArray, coupure: Int): DoubleArray {
        val lr = DoubleArray(c.size - 1) { ln(c[it + 1] / c[it]) }
        var v = (0 until 30).sumOf { lr[it] * lr[it] } / 30
        val prev = DoubleArray(lr.size)
        for (i in lr.indices) {
            prev[i] = sqrt(v)
            v = 0.94 * v + 0.06 * lr[i] * lr[i]
        }
        val test = coupure until lr.size
        val n = test.count().toDouble()
        val dans1 = test.count { abs(lr[it]) <= prev[it] } / n
        val dans2 = test.count { abs(lr[it]) <= 2 * prev[it] } / n
        fun correl(a: List<Double>, b: List<Double>): Double {
            val ma = a.average()
            val mb = b.average()
            var num = 0.0
            var da = 0.0
            var db = 0.0
            for (i in a.indices) {
                num += (a[i] - ma) * (b[i] - mb); da += (a[i] - ma).pow(2); db += (b[i] - mb).pow(2)
            }
            return if (da > 0 && db > 0) num / sqrt(da * db) else 0.0
        }
        val corVol = correl(test.map { prev[it] }, test.map { abs(lr[it]) })
        val corDir = correl(test.map { lr[it - 1] }, test.map { lr[it] })
        return doubleArrayOf(sqrt(v), dans1, dans2, corVol, corDir)
    }
}

// ───────────────────────── Robots adversaires ─────────────────────────

data class Robot(val cle: String, val nom: String, val emoji: String, val valeur: Double, val trades: Int)

object Robots {
    val DEFS = listOf(
        Triple("achat_garde", "Le Patient", "🐢"),
        Triple("croisement", "Le Suiveur", "📈"),
        Triple("rsi", "Le Rebond", "🎯"),
        Triple("momentum", "Le Nerveux", "⚡"),
    )

    /** Réglages par défaut pour des bougies de 15 min, remplacés par ceux du Labo quand il a tourné en 15 min. */
    val PARAMS_DEFAUT: Map<String, Params> = mapOf(
        "achat_garde" to emptyMap(),
        "croisement" to mapOf("rapide" to 20.0, "lente" to 100.0),
        "rsi" to mapOf("bas" to 25.0, "haut" to 60.0),
        "momentum" to mapOf("n" to 20.0),
    )

    const val INTERVALLE = "15m"
    const val MS = 900_000L
    const val HISTORIQUE = 200

    /**
     * Rejoue chaque robot depuis le début de la partie sur les bougies de 15 min.
     * [dernierPrix] remplace la clôture de la dernière bougie (prix en direct ou prix final).
     */
    /** Le robot du joueur : sa règle de l'Atelier, qui joue en direct dans ses parties. */
    const val MA_REGLE = "ma_regle"

    fun calculer(bougies: List<Bougie>, debut: Long, capital: Double, dernierPrix: Double?, params: Map<String, Params>, regle: Regle? = null): List<Robot> {
        if (bougies.size < 3) return emptyList()
        val c = DoubleArray(bougies.size) { bougies[it].c }
        if (dernierPrix != null) c[c.size - 1] = dernierPrix
        val s = bougies.indexOfFirst { it.t + MS > debut }.let { if (it <= 0) 1 else it }
        val a = s - 1
        val b = c.size - 1
        return DEFS.map { (cle, nom, emoji) ->
            val strat = Strategies.par(cle)
            val pos = strat.signal(c, params[cle] ?: PARAMS_DEFAUT.getValue(cle))
            val rets = Backtest.rejouer(c, pos, a, b)
            var cap = capital
            rets.forEach { cap *= 1 + it }
            var trades = 0
            var prec = 0
            for (i in a until b) {
                if (pos[i] != prec) trades++
                prec = pos[i]
            }
            Robot(cle, nom, emoji, cap, trades)
        } + listOfNotNull(regle?.let { rg ->
            val pos = Atelier.positions(c, rg)
            val rets = Atelier.rejouer(c, pos, a, b)
            var cap = capital
            rets.forEach { cap *= 1 + it }
            var trades = 0
            for (i in a until b) if (pos[i] > 0 && (i == 0 || pos[i - 1] == 0.0)) trades++
            Robot(MA_REGLE, "Ta règle", "🧪", cap, trades)
        })
    }
}
