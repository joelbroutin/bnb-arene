package fr.joelbroutin.arene.data

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Frais Binance au comptant : 0,1 % par ordre. */
const val FRAIS = 0.001

/** Écart de prix subi par un ordre au marché ou un stop. */
const val GLISSEMENT = 0.0005

/** Binance refuse les ordres de moins de 5 $. */
const val ORDRE_MIN = 5.0

enum class TypeOrdre(val libelle: String) {
    ACHAT_LIMITE("Achat limite"),
    VENTE_LIMITE("Vente limite"),
    STOP_LOSS("Stop-loss"),
}

/** [quantite] : des dollars pour un achat limite, des BNB pour une vente. */
data class Ordre(val id: Long, val type: TypeOrdre, val prix: Double, val quantite: Double, val cree: Long)

data class Transaction(
    val t: Long,
    val achat: Boolean,
    val prix: Double,
    val quantite: Double,
    val fraisUsdt: Double,
    val origine: String,
)

data class Partie(
    val id: Long,
    val debut: Long,
    val fin: Long,
    val capital: Double,
    val prixDepart: Double,
    val usdt: Double,
    val bnb: Double,
    val coutBnb: Double,
    val ordres: List<Ordre> = emptyList(),
    val transactions: List<Transaction> = emptyList(),
    val fraisTotal: Double = 0.0,
    val sommet: Double,
    val chuteMax: Double = 0.0,
    val verifieJusqu: Long,
    val terminee: Boolean = false,
    val prixFinal: Double = 0.0,
    /** Valeur finale de chaque robot adversaire (clé de stratégie → dollars). */
    val robots: Map<String, Double> = emptyMap(),
) {
    fun valeur(prix: Double) = usdt + bnb * prix

    /** Ce que vaudrait le capital si on avait tout acheté au début sans rien toucher. */
    fun garde(prix: Double) = capital * (1 - FRAIS) / (prixDepart * (1 + GLISSEMENT)) * prix

    val prixMoyen get() = if (bnb > 1e-9) coutBnb / bnb else 0.0
    val reserveUsdt get() = ordres.filter { it.type == TypeOrdre.ACHAT_LIMITE }.sumOf { it.quantite }
    val usdtDispo get() = max(0.0, usdt - reserveUsdt)
}

object Moteur {
    private var compteur = 0L
    private fun nouvelId(t: Long) = t * 100 + (compteur++ % 100)

    fun nouvelle(capital: Double, dureeMs: Long, c: Cotation, maintenant: Long) = Partie(
        id = maintenant, debut = maintenant, fin = maintenant + dureeMs, capital = capital,
        prixDepart = c.ask, usdt = capital, bnb = 0.0, coutBnb = 0.0, sommet = capital, verifieJusqu = maintenant,
    )

    private fun acheter(p: Partie, montant: Double, prixExec: Double, t: Long, origine: String): Partie {
        val m = min(montant, p.usdt)
        if (m < 1.0) return p
        val qte = m / prixExec
        val frais = qte * FRAIS // Binance prélève les frais sur ce que tu reçois
        return p.copy(
            usdt = p.usdt - m,
            bnb = p.bnb + qte - frais,
            coutBnb = p.coutBnb + m,
            fraisTotal = p.fraisTotal + frais * prixExec,
            transactions = p.transactions + Transaction(t, true, prixExec, qte - frais, frais * prixExec, origine),
        )
    }

    private fun vendre(p: Partie, quantite: Double, prixExec: Double, t: Long, origine: String): Partie {
        val q = min(quantite, p.bnb)
        if (q * prixExec < 1.0) return p
        val brut = q * prixExec
        val frais = brut * FRAIS
        val part = if (p.bnb > 0) q / p.bnb else 1.0
        val reste = p.bnb - q
        return p.copy(
            usdt = p.usdt + brut - frais,
            bnb = if (reste < 1e-9) 0.0 else reste,
            coutBnb = if (reste < 1e-9) 0.0 else p.coutBnb * (1 - part),
            fraisTotal = p.fraisTotal + frais,
            transactions = p.transactions + Transaction(t, false, prixExec, q, frais, origine),
        )
    }

    fun achatMarche(p: Partie, montant: Double, c: Cotation) =
        acheter(p, min(montant, p.usdtDispo), c.ask * (1 + GLISSEMENT), c.t, "Marché")

    fun venteMarche(p: Partie, quantite: Double, c: Cotation) =
        vendre(p, quantite, c.bid * (1 - GLISSEMENT), c.t, "Marché")

    /**
     * Place un ordre. S'il est déjà « dans le marché » (achat limite au-dessus du prix, stop au-dessus…),
     * il s'exécute tout de suite au prix du marché, comme sur Binance.
     */
    fun placer(p: Partie, type: TypeOrdre, prix: Double, quantite: Double, c: Cotation): Partie = when {
        type == TypeOrdre.ACHAT_LIMITE && prix >= c.ask -> achatMarche(p, quantite, c)
        type == TypeOrdre.VENTE_LIMITE && prix <= c.bid -> venteMarche(p, quantite, c)
        type == TypeOrdre.STOP_LOSS && prix >= c.bid -> venteMarche(p, quantite, c)
        else -> p.copy(ordres = p.ordres + Ordre(nouvelId(c.t), type, prix, quantite, c.t))
    }

    fun annuler(p: Partie, id: Long) = p.copy(ordres = p.ordres.filter { it.id != id })

    private fun suivre(p: Partie, prix: Double): Partie {
        val v = p.valeur(prix)
        val sommet = max(p.sommet, v)
        return p.copy(sommet = sommet, chuteMax = min(p.chuteMax, v / sommet - 1))
    }

    /** Appli ouverte : chaque nouvelle cotation peut déclencher des ordres. */
    fun tick(p: Partie, c: Cotation): Partie {
        var q = p
        for (o in p.ordres) {
            val declenche = when (o.type) {
                TypeOrdre.ACHAT_LIMITE -> c.ask <= o.prix
                TypeOrdre.VENTE_LIMITE -> c.bid >= o.prix
                TypeOrdre.STOP_LOSS -> c.bid <= o.prix
            }
            if (!declenche) continue
            q = q.copy(ordres = q.ordres.filter { it.id != o.id })
            q = when (o.type) {
                TypeOrdre.ACHAT_LIMITE -> acheter(q, o.quantite, o.prix, c.t, "Achat limite")
                TypeOrdre.VENTE_LIMITE -> vendre(q, o.quantite, o.prix, c.t, "Vente limite")
                TypeOrdre.STOP_LOSS -> vendre(q, o.quantite, c.bid * (1 - GLISSEMENT), c.t, "Stop-loss")
            }
        }
        return suivre(q, c.dernier).copy(verifieJusqu = max(q.verifieJusqu, c.t))
    }

    /** Appli fermée : on rejoue les bougies d'une minute manquées pour savoir ce qui s'est déclenché. */
    fun rattraper(p: Partie, bougies: List<Bougie>): Partie {
        var q = p
        for (b in bougies) {
            if (b.t >= q.fin) break
            for (o in q.ordres.toList()) {
                val t = b.t + 30_000
                val nouveau = when (o.type) {
                    TypeOrdre.ACHAT_LIMITE -> if (b.l <= o.prix) acheter(q, o.quantite, min(o.prix, b.o), t, "Achat limite · appli fermée") else null
                    TypeOrdre.VENTE_LIMITE -> if (b.h >= o.prix) vendre(q, o.quantite, max(o.prix, b.o), t, "Vente limite · appli fermée") else null
                    TypeOrdre.STOP_LOSS -> if (b.l <= o.prix) vendre(q, o.quantite, min(o.prix, b.o) * (1 - GLISSEMENT), t, "Stop-loss · appli fermée") else null
                }
                if (nouveau != null) q = nouveau.copy(ordres = nouveau.ordres.filter { it.id != o.id })
            }
            q = suivre(q, b.c)
        }
        return q
    }

    fun terminer(p: Partie, prixFinal: Double) =
        suivre(p, prixFinal).copy(terminee = true, prixFinal = prixFinal, ordres = emptyList())
}

/** Ce qu'on garde d'une partie finie pour l'historique. */
data class Resume(
    val id: Long,
    val debut: Long,
    val fin: Long,
    val capital: Double,
    val valeur: Double,
    val garde: Double,
    val trades: Int,
    val frais: Double,
    val chuteMax: Double,
    val prixDepart: Double,
    val prixFinal: Double,
    val robots: Map<String, Double> = emptyMap(),
) {
    val resultat get() = valeur / capital - 1

    /** Ta place face aux 4 robots (1 = premier), ou null si les robots n'ont pas pu être calculés. */
    val rang: Int? get() = if (robots.isEmpty()) null else 1 + robots.values.count { it > valeur }
    val resultatMarche get() = garde / capital - 1
    val gagne get() = valeur > capital
    val batLeMarche get() = valeur > garde

    val badges: List<String>
        get() = buildList {
            if (trades == 0) add("😴 Spectateur")
            if (trades > 0 && batLeMarche) add("🏆 A battu le marché")
            if (gagne) add("💰 Dans le vert")
            if (trades in 1..3 && gagne) add("🧊 Sang-froid")
            if (trades >= 20) add("⚡ Hyperactif")
            if (trades > 0 && frais > abs(valeur - capital)) add("🧾 Mangé par les frais")
            if (trades > 0 && chuteMax > -0.03) add("🛡️ Chute contenue")
            if (resultat > 0.05) add("🚀 Plus de 5 %")
            if (rang == 1 && trades > 0) add("🤖 A battu les robots")
        }

    companion object {
        fun de(p: Partie) = Resume(
            p.id, p.debut, p.fin, p.capital, p.valeur(p.prixFinal), p.garde(p.prixFinal),
            p.transactions.size, p.fraisTotal, p.chuteMax, p.prixDepart, p.prixFinal, p.robots,
        )
    }
}
