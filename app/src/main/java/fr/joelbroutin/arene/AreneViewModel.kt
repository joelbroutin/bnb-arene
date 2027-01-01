package fr.joelbroutin.arene

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.joelbroutin.arene.data.Binance
import fr.joelbroutin.arene.data.Bougie
import fr.joelbroutin.arene.data.Cotation
import fr.joelbroutin.arene.data.Atelier
import fr.joelbroutin.arene.data.Labo
import fr.joelbroutin.arene.data.RapportAtelier
import fr.joelbroutin.arene.data.Recherche
import fr.joelbroutin.arene.data.Regle
import fr.joelbroutin.arene.data.Moteur
import fr.joelbroutin.arene.data.RapportLabo
import fr.joelbroutin.arene.data.Robot
import fr.joelbroutin.arene.data.Robots
import fr.joelbroutin.arene.data.ORDRE_MIN
import fr.joelbroutin.arene.data.Partie
import fr.joelbroutin.arene.data.Resume
import fr.joelbroutin.arene.data.Stockage
import fr.joelbroutin.arene.data.TypeOrdre
import fr.joelbroutin.arene.data.dureeIntervalle
import kotlinx.coroutines.CancellationException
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

sealed interface EtatAtelier {
    data object Vide : EtatAtelier
    data class EnCours(val message: String) : EtatAtelier
    data class Pret(val rapport: RapportAtelier) : EtatAtelier
    data class Trouvee(val recherche: Recherche) : EtatAtelier
    data class Erreur(val message: String) : EtatAtelier
}

sealed interface EtatLabo {
    data object Vide : EtatLabo
    data class EnCours(val message: String) : EtatLabo
    data class Pret(val rapport: RapportLabo) : EtatLabo
    data class Erreur(val message: String) : EtatLabo
}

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

    private val _robots = MutableStateFlow<List<Robot>>(emptyList())
    val robots: StateFlow<List<Robot>> = _robots
    private val _reglages = MutableStateFlow(stock.reglagesRobots)
    val reglagesRobots: StateFlow<Map<String, Map<String, Double>>> = _reglages
    val dateReglages = MutableStateFlow(stock.dateReglagesRobots)
    private var bougiesRobots: List<Bougie> = emptyList()
    private var robotsPartieId = 0L
    private var dernierRobots = 0L
    private var dernierCalculRobots = 0L
    private var dernierEssaiFinaux = 0L

    // Atelier : la règle du joueur
    val regle = MutableStateFlow(stock.regle)
    val regleEnJeu = MutableStateFlow(stock.regleEnJeu)
    val choixAtelier = MutableStateFlow(1)
    private val _atelier = MutableStateFlow<EtatAtelier>(EtatAtelier.Vide)
    val atelier: StateFlow<EtatAtelier> = _atelier
    private var atelierJob: Job? = null
    /** Garde l'historique téléchargé (par intervalle) pour retester vite une règle modifiée. */
    private val cacheAtelier = mutableMapOf<String, Map<String, List<Bougie>>>()

    private val _labo = MutableStateFlow<EtatLabo>(EtatLabo.Vide)
    val labo: StateFlow<EtatLabo> = _labo
    val choixLabo = MutableStateFlow(0)
    private var laboJob: Job? = null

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
                if (p != null && !p.terminee) {
                    if (t - dernierRobots > 60_000 || robotsPartieId != p.id) {
                        dernierRobots = t
                        launch { majRobots() }
                    }
                    if (t - dernierCalculRobots > 2_000) {
                        dernierCalculRobots = t
                        recalculerRobots()
                    }
                }
                if (p != null && p.terminee && p.robots.isEmpty() && t - dernierEssaiFinaux > 30_000) {
                    dernierEssaiFinaux = t
                    launch { robotsFinaux(p) }
                }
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

    // ───────────── Robots adversaires ─────────────

    private fun reglages(): Map<String, Map<String, Double>> = Robots.PARAMS_DEFAUT + _reglages.value
    private fun regleJouee(): Regle? = if (regleEnJeu.value) regle.value else null

    private suspend fun majRobots() {
        val p = _partie.value ?: return
        if (p.terminee) return
        runCatching {
            Binance.bougies(Robots.INTERVALLE, 1000, debut = p.debut - Robots.HISTORIQUE * Robots.MS)
        }.getOrNull()?.let {
            bougiesRobots = it
            robotsPartieId = p.id
            recalculerRobots()
        }
    }

    private fun recalculerRobots() {
        val p = _partie.value ?: return
        if (p.terminee || robotsPartieId != p.id) return
        _robots.value = Robots.calculer(bougiesRobots, p.debut, p.capital, _marche.value.cotation?.dernier, reglages(), regleJouee())
    }

    private suspend fun robotsFinaux(p: Partie) {
        val b = runCatching {
            Binance.bougies(Robots.INTERVALLE, 1000, debut = p.debut - Robots.HISTORIQUE * Robots.MS, fin = p.fin)
        }.getOrNull() ?: return
        val r = Robots.calculer(b, p.debut, p.capital, p.prixFinal, reglages(), regleJouee())
        if (r.isEmpty()) return
        val m = r.associate { it.cle to it.valeur }
        _partie.value?.let { if (it.id == p.id) _partie.value = it.copy(robots = m) }
        val h = _historique.value.map { if (it.id == p.id) it.copy(robots = m) else it }
        _historique.value = h
        stock.sauverHistorique(h)
        sauver()
    }

    // ───────────── Labo ─────────────

    fun choisirLabo(i: Int) { choixLabo.value = i }

    fun lancerLabo() {
        if (laboJob?.isActive == true) return
        val (intervalle, _, depuis) = LABO_OPTIONS[choixLabo.value]
        val debut = if (depuis < 0) System.currentTimeMillis() + depuis else depuis
        laboJob = viewModelScope.launch {
            try {
                _labo.value = EtatLabo.EnCours("Téléchargement de l'historique…")
                val b = Binance.historique(intervalle, debut) { n -> _labo.value = EtatLabo.EnCours("Téléchargement : $n bougies") }
                val r = Labo.analyser(b, intervalle) { _labo.value = EtatLabo.EnCours(it) }
                _labo.value = EtatLabo.Pret(r)
                if (intervalle == Robots.INTERVALLE) {
                    val cles = Robots.DEFS.map { it.first }
                    val reg = r.resultats.filter { it.strategie.cle in cles }.associate { it.strategie.cle to it.params }
                    _reglages.value = reg
                    stock.reglagesRobots = reg
                    val maintenant = System.currentTimeMillis()
                    dateReglages.value = maintenant
                    stock.dateReglagesRobots = maintenant
                    recalculerRobots()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _labo.value = EtatLabo.Erreur(e.message ?: "Erreur inconnue")
            }
        }
    }

    // ───────────── Atelier ─────────────

    fun modifierRegle(r: Regle) {
        regle.value = r
        stock.regle = r
        if (stock.alerteActive) { stock.alerteEtat = -1; majAvis() } // nouvelle règle : on repart sans fausse alerte
        if (_atelier.value is EtatAtelier.Pret || _atelier.value is EtatAtelier.Trouvee) _atelier.value = EtatAtelier.Vide
        if (regleEnJeu.value) recalculerRobots()
    }

    fun choisirAtelier(i: Int) { choixAtelier.value = i; if (_atelier.value is EtatAtelier.Pret) _atelier.value = EtatAtelier.Vide }

    /** Avis de la règle : active, intervalle suivi, et dernier avis connu (état, heure, prix). */
    val alerteActive = MutableStateFlow(stock.alerteActive)
    val alerteIntervalle = MutableStateFlow(stock.alerteIntervalle)
    val alerteAvis = MutableStateFlow(Triple(stock.alerteEtat, stock.alerteMaj, stock.alertePrix))

    fun majAvis() { alerteAvis.value = Triple(stock.alerteEtat, stock.alerteMaj, stock.alertePrix) }

    fun activerAlerte(oui: Boolean) {
        alerteActive.value = oui
        stock.alerteActive = oui
        if (oui) {
            stock.alerteIntervalle = ATELIER_OPTIONS[choixAtelier.value].first
            alerteIntervalle.value = stock.alerteIntervalle
            stock.alerteEtat = -1 // premier passage : on note l'état sans prévenir
            AlerteWorker.programmer(getApplication())
        } else {
            AlerteWorker.annuler(getApplication())
        }
        majAvis()
    }

    fun mettreEnJeu(oui: Boolean) {
        regleEnJeu.value = oui
        stock.regleEnJeu = oui
        recalculerRobots()
    }

    /** Historique des 5 cryptos pour l'intervalle choisi, téléchargé une fois puis gardé en mémoire. */
    private suspend fun donneesAtelier(intervalle: String, depuis: Long): Map<String, List<Bougie>> =
        cacheAtelier[intervalle] ?: run {
            val debut = if (depuis < 0) System.currentTimeMillis() + depuis else depuis
            val m = linkedMapOf<String, List<Bougie>>()
            for (s in listOf(Atelier.PRINCIPAL) + Atelier.AUTRES) {
                val nom = s.removeSuffix("USDT")
                _atelier.value = EtatAtelier.EnCours("Historique $nom…")
                val b = runCatching {
                    Binance.historique(intervalle, debut, s) { n -> _atelier.value = EtatAtelier.EnCours("Historique $nom : $n bougies") }
                }
                if (s == Atelier.PRINCIPAL) m[s] = b.getOrThrow() else b.getOrNull()?.let { m[s] = it }
            }
            m.also { cacheAtelier[intervalle] = it }
        }

    /** L'appli cherche seule la meilleure règle (sur le passé), puis la juge sur l'inconnu. */
    fun chercherRegle() {
        if (atelierJob?.isActive == true) return
        val (intervalle, _, depuis) = ATELIER_OPTIONS[choixAtelier.value]
        val unite = UNITES.getValue(intervalle)
        atelierJob = viewModelScope.launch {
            try {
                val donnees = donneesAtelier(intervalle, depuis)
                _atelier.value = EtatAtelier.Trouvee(Atelier.chercher(donnees, intervalle, unite) { _atelier.value = EtatAtelier.EnCours(it) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _atelier.value = EtatAtelier.Erreur(e.message ?: "Erreur inconnue")
            }
        }
    }

    /** Adopte la règle trouvée : elle devient « ma règle », avec son rapport. */
    fun adopterTrouvee() {
        val t = (_atelier.value as? EtatAtelier.Trouvee)?.recherche ?: return
        modifierRegle(t.regle)
        _atelier.value = EtatAtelier.Pret(t.rapport)
        message.value = "Règle enregistrée : c'est maintenant ta règle"
    }

    fun testerRegle() {
        if (atelierJob?.isActive == true) return
        val (intervalle, _, depuis) = ATELIER_OPTIONS[choixAtelier.value]
        val unite = UNITES.getValue(intervalle)
        val r = regle.value
        atelierJob = viewModelScope.launch {
            try {
                val donnees = donneesAtelier(intervalle, depuis)
                _atelier.value = EtatAtelier.Pret(Atelier.analyser(donnees, intervalle, unite, r) { _atelier.value = EtatAtelier.EnCours(it) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _atelier.value = EtatAtelier.Erreur(e.message ?: "Erreur inconnue")
            }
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
        _robots.value = emptyList()
        robotsPartieId = 0L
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
        dernierEssaiFinaux = System.currentTimeMillis()
        viewModelScope.launch { robotsFinaux(t) }
    }

    fun fermerResultat() {
        _partie.value = null
        sauver()
    }

    companion object {
        val CAPITAUX = listOf(100.0, 1_000.0, 10_000.0)
        val DUREES_H = listOf(1, 4, 24)

        /** Atelier : intervalle, libellé, début. */
        val ATELIER_OPTIONS = listOf(
            Triple("1h", "1 h · 1 an", -365L * 86_400_000L),
            Triple("4h", "4 h · depuis 2020", 1_577_836_800_000L),
            Triple("1d", "1 jour · depuis 2018", 1_514_764_800_000L),
        )
        val UNITES = mapOf("15m" to "bougies de 15 min", "1h" to "heures", "4h" to "bougies de 4 h", "1d" to "jours")

        /** Intervalle, libellé, début (négatif = durée avant maintenant, positif = date fixe). */
        val LABO_OPTIONS = listOf(
            Triple("15m", "15 min · 6 semaines", -42L * 86_400_000L),
            Triple("1h", "1 h · 6 mois", -182L * 86_400_000L),
            Triple("1d", "1 jour · depuis 2018", 1_514_764_800_000L),
        )
    }
}
