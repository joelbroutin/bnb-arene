package fr.joelbroutin.arene

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.joelbroutin.arene.data.Binance
import fr.joelbroutin.arene.data.Bougie
import fr.joelbroutin.arene.data.Cotation
import fr.joelbroutin.arene.data.Moteur
import fr.joelbroutin.arene.data.ORDRE_MIN
import fr.joelbroutin.arene.data.Partie
import fr.joelbroutin.arene.data.Resume
import fr.joelbroutin.arene.data.Stockage
import fr.joelbroutin.arene.data.TypeOrdre
import fr.joelbroutin.arene.data.dureeIntervalle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max
import kotlin.math.min

data class Marche(
    val cotation: Cotation? = null,
    val variation24h: Double? = null,
    val volatilite24h: Double? = null,
    val enDirect: Boolean = false,
)

class AreneViewModel(app: Application) : AndroidViewModel(app) {
    private val stock = Stockage(app)

    private val _partie = MutableStateFlow(stock.chargerPartie())
    val partie: StateFlow<Partie?> = _partie
    private val _historique = MutableStateFlow(stock.chargerHistorique())
    val historique: StateFlow<List<Resume>> = _historique
    private val _marche = MutableStateFlow(Marche())
    val marche: StateFlow<Marche> = _marche
    private val _bougies = MutableStateFlow<List<Bougie>>(emptyList())
    val bougies: StateFlow<List<Bougie>> = _bougies
    private val _intervalle = MutableStateFlow("1m")
    val intervalle: StateFlow<String> = _intervalle
    private val _maintenant = MutableStateFlow(System.currentTimeMillis())
    val maintenant: StateFlow<Long> = _maintenant
    val message = MutableStateFlow<String?>(null)

    val capitalChoisi = MutableStateFlow(stock.capitalChoisi)
    val dureeChoisie = MutableStateFlow(stock.dureeChoisie)

    private val derniere = AtomicReference<Cotation?>(null)
    private val flux = Binance.Flux(
        surCotation = { derniere.set(it) },
        surEtat = { ok ->
            _marche.update { it.copy(enDirect = ok) }
            if (ok) viewModelScope.launch { rattraper() }
        },
    )
    private var boucle: Job? = null
    private var derniereSauvegarde = 0L
    private var rattrapageEnCours = false
    private var dernierRattrapage = 0L

    fun reprendre() {
        flux.demarrer()
        if (boucle?.isActive == true) return
        boucle = viewModelScope.launch {
            launch { infosMarche() }
            launch { chargerBougies() }
            launch {
                if (_marche.value.cotation == null) runCatching { Binance.cotation() }.getOrNull()?.let { c ->
                    if (_marche.value.cotation == null) _marche.update { it.copy(cotation = c) }
                }
            }
            launch { rattraper() }
            while (isActive) {
                delay(250)
                val t = System.currentTimeMillis()
                _maintenant.value = t
                derniere.getAndSet(null)?.let { traiter(it) }
                val p = _partie.value
                if (p != null && !p.terminee && t >= p.fin && !_marche.value.enDirect && t - dernierRattrapage > 15_000) launch { rattraper() }
                if (t - derniereSauvegarde > 30_000) sauver()
            }
        }
    }

    fun pause() {
        flux.arreter()
        boucle?.cancel()
        boucle = null
        sauver()
    }

    override fun onCleared() {
        flux.arreter()
        super.onCleared()
    }

    private fun sauver() {
        derniereSauvegarde = System.currentTimeMillis()
        stock.sauverPartie(_partie.value)
    }

    // ───────────── Marché ─────────────

    private suspend fun infosMarche() {
        while (true) {
            runCatching { Binance.variation24h() }.getOrNull()?.let { v -> _marche.update { it.copy(variation24h = v) } }
            runCatching { Binance.volatilite24h() }.getOrNull()?.let { v -> _marche.update { it.copy(volatilite24h = v) } }
            delay(5 * 60_000L)
        }
    }

    fun changerIntervalle(i: String) {
        if (i == _intervalle.value) return
        _intervalle.value = i
        _bougies.value = emptyList()
        viewModelScope.launch { chargerBougies() }
    }

    private suspend fun chargerBougies() {
        val i = _intervalle.value
        runCatching { Binance.bougies(i, 120) }.getOrNull()?.let { if (i == _intervalle.value) _bougies.value = it }
    }

    private fun bougieEnDirect(c: Cotation) {
        val l = _bougies.value
        if (l.isEmpty()) return
        val ms = dureeIntervalle(_intervalle.value)
        val der = l.last()
        val px = c.dernier
        _bougies.value = if (c.t >= der.t + ms) {
            val debut = der.t + ms * ((c.t - der.t) / ms)
            (if (l.size >= 150) l.drop(1) else l) + Bougie(debut, px, px, px, px)
        } else {
            l.dropLast(1) + der.copy(h = max(der.h, px), l = min(der.l, px), c = px)
        }
    }

    private fun traiter(c: Cotation) {
        _marche.update { it.copy(cotation = c) }
        bougieEnDirect(c)
        val p = _partie.value ?: return
        if (p.terminee) return
        if (c.t >= p.fin) {
            finir(p, c.dernier)
            return
        }
        val avant = p.transactions.size
        val n = Moteur.tick(p, c)
        _partie.value = n
        if (n.transactions.size > avant) {
            val tr = n.transactions.last()
            message.value = "${tr.origine} exécuté à ${"%.2f".format(tr.prix)} $"
            sauver()
        }
    }

    /** Rejoue le temps où l'appli était fermée (ordres déclenchés, fin de partie). */
    private suspend fun rattraper() {
        val p0 = _partie.value ?: return
        if (p0.terminee || rattrapageEnCours) return
        val maintenant = System.currentTimeMillis()
        val jusqu = min(maintenant, p0.fin)
        val depuis = (p0.verifieJusqu - 60_000) / 60_000 * 60_000
        if (jusqu - depuis < 120_000 && maintenant < p0.fin) return
        rattrapageEnCours = true
        dernierRattrapage = maintenant
        try {
            val b = Binance.minutesEntre(depuis, jusqu)
            var p = _partie.value ?: return
            if (p.terminee) return
            val avant = p.transactions.size
            p = Moteur.rattraper(p, b)
            p = p.copy(verifieJusqu = max(p.verifieJusqu, jusqu))
            _partie.value = p
            val n = p.transactions.size - avant
            if (n > 0) message.value = if (n == 1) "1 ordre s'est exécuté pendant ton absence" else "$n ordres se sont exécutés pendant ton absence"
            if (System.currentTimeMillis() >= p.fin) {
                val prixFin = b.lastOrNull { it.t < p.fin }?.c ?: _marche.value.cotation?.dernier
                if (prixFin != null) finir(p, prixFin)
            }
            sauver()
        } catch (e: Exception) {
            message.value = "Pas de réseau : impossible de mettre la partie à jour"
        } finally {
            rattrapageEnCours = false
        }
    }

    // ───────────── Actions ─────────────

    fun choisirCapital(i: Int) { capitalChoisi.value = i; stock.capitalChoisi = i }
    fun choisirDuree(i: Int) { dureeChoisie.value = i; stock.dureeChoisie = i }

    fun nouvellePartie() {
        val c = _marche.value.cotation ?: run { message.value = "Le prix n'est pas encore arrivé, patiente une seconde"; return }
        val capital = CAPITAUX[capitalChoisi.value]
        val dureeMs = DUREES_H[dureeChoisie.value] * 3_600_000L
        val p = Moteur.nouvelle(capital, dureeMs, c, System.currentTimeMillis())
        _partie.value = p
        sauver()
        FinPartieReceiver.programmer(getApplication(), p.fin)
    }

    private inline fun agir(action: (Partie, Cotation) -> Partie?) {
        val p = _partie.value ?: return
        if (p.terminee) return
        val c = _marche.value.cotation ?: run { message.value = "Pas de prix en direct pour l'instant"; return }
        val n = action(p, c) ?: return
        _partie.value = n
        sauver()
    }

    fun acheterMarche(montant: Double) = agir { p, c ->
        if (montant < ORDRE_MIN) { message.value = "Minimum ${ORDRE_MIN.toInt()} $ par ordre (règle Binance)"; null }
        else Moteur.achatMarche(p, montant, c).also { message.value = "Achat exécuté à ${"%.2f".format(it.transactions.lastOrNull()?.prix ?: 0.0)} $" }
    }

    fun vendreMarche(quantite: Double) = agir { p, c ->
        if (quantite * c.bid < ORDRE_MIN) { message.value = "Minimum ${ORDRE_MIN.toInt()} $ par ordre (règle Binance)"; null }
        else Moteur.venteMarche(p, quantite, c).also { message.value = "Vente exécutée à ${"%.2f".format(it.transactions.lastOrNull()?.prix ?: 0.0)} $" }
    }

    fun placerOrdre(type: TypeOrdre, prix: Double, quantite: Double) = agir { p, c ->
        val valeur = if (type == TypeOrdre.ACHAT_LIMITE) quantite else quantite * prix
        when {
            prix <= 0 -> { message.value = "Prix invalide"; null }
            valeur < ORDRE_MIN -> { message.value = "Minimum ${ORDRE_MIN.toInt()} $ par ordre (règle Binance)"; null }
            else -> {
                val avant = p.transactions.size
                Moteur.placer(p, type, prix, quantite, c).also {
                    message.value = if (it.transactions.size > avant) "Prix déjà atteint : exécuté au marché" else "${type.libelle} placé à ${"%.2f".format(prix)} $"
                }
            }
        }
    }

    fun annulerOrdre(id: Long) = agir { p, _ -> Moteur.annuler(p, id) }

    fun terminerMaintenant() {
        val p = _partie.value ?: return
        val prix = _marche.value.cotation?.dernier ?: run { message.value = "Pas de prix en direct pour clôturer"; return }
        finir(p.copy(fin = System.currentTimeMillis()), prix)
    }

    private fun finir(p: Partie, prix: Double) {
        if (p.terminee) return
        val t = Moteur.terminer(p, prix)
        _partie.value = t
        val h = listOf(Resume.de(t)) + _historique.value
        _historique.value = h
        stock.sauverHistorique(h)
        sauver()
        FinPartieReceiver.annuler(getApplication())
    }

    fun fermerResultat() {
        _partie.value = null
        sauver()
    }

    companion object {
        val CAPITAUX = listOf(100.0, 1_000.0, 10_000.0)
        val DUREES_H = listOf(1, 4, 24)
    }
}
