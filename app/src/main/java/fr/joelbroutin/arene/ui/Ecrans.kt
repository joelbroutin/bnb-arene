package fr.joelbroutin.arene.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CandlestickChart
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Science
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.joelbroutin.arene.AreneViewModel
import fr.joelbroutin.arene.Marche
import fr.joelbroutin.arene.data.FRAIS
import fr.joelbroutin.arene.data.GLISSEMENT
import fr.joelbroutin.arene.data.Partie
import fr.joelbroutin.arene.data.Resume
import fr.joelbroutin.arene.data.Robots
import kotlin.math.sqrt
import fr.joelbroutin.arene.data.TypeOrdre
import fr.joelbroutin.arene.data.dureeIntervalle
import kotlinx.coroutines.launch
import java.util.Locale

// ───────────────────────── Charpente ─────────────────────────

@Composable
fun Racine(vm: AreneViewModel) {
    val partie by vm.partie.collectAsStateWithLifecycle()
    var onglet by rememberSaveable { mutableIntStateOf(0) }
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        vm.message.collect { m ->
            if (m != null) {
                vm.message.value = null
                launch {
                    snack.currentSnackbarData?.dismiss()
                    snack.showSnackbar(m)
                }
            }
        }
    }
    Scaffold(
        containerColor = C.fond,
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            NavigationBar(containerColor = C.carte) {
                val couleurs = NavigationBarItemDefaults.colors(
                    selectedIconColor = Color.Black, indicatorColor = C.or,
                    selectedTextColor = C.texte, unselectedIconColor = C.doux, unselectedTextColor = C.doux,
                )
                NavigationBarItem(onglet == 0, { onglet = 0 }, { Icon(Icons.Filled.CandlestickChart, null) },
                    label = { Text("Partie") }, colors = couleurs)
                NavigationBarItem(onglet == 1, { onglet = 1 }, { Icon(Icons.Filled.Science, null) },
                    label = { Text("Labo") }, colors = couleurs)
                NavigationBarItem(onglet == 3, { onglet = 3 }, { Icon(Icons.Filled.Build, null) },
                    label = { Text("Atelier") }, colors = couleurs)
                NavigationBarItem(onglet == 2, { onglet = 2 }, { Icon(Icons.Filled.History, null) },
                    label = { Text("Historique") }, colors = couleurs)
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            val p = partie
            when {
                onglet == 1 -> EcranLabo(vm)
                onglet == 2 -> EcranHistorique(vm)
                onglet == 3 -> EcranAtelier(vm)
                p == null -> EcranAccueil(vm)
                p.terminee -> EcranResultat(vm, p)
                else -> EcranPartie(vm, p)
            }
        }
    }
}

@Composable
internal fun Carte(modifier: Modifier = Modifier, contenu: @Composable () -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.carte).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) { contenu() }
}

@Composable
internal fun Etiquette(texte: String) = Text(texte, color = C.doux, fontSize = 13.sp)

@Composable
internal fun Choix(options: List<String>, choisi: Int, surChoix: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(C.carte2).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { i, o ->
            val actif = i == choisi
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                    .background(if (actif) C.or else Color.Transparent)
                    .clickable { surChoix(i) }.padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(o, color = if (actif) Color.Black else C.texte,
                    fontWeight = if (actif) FontWeight.SemiBold else FontWeight.Normal, fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun PointDirect(enDirect: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (enDirect) C.vert else C.doux))
        Spacer(Modifier.width(6.dp))
        Text(if (enDirect) "En direct" else "Connexion…", color = C.doux, fontSize = 12.sp)
    }
}

@Composable
private fun EnTetePrix(m: Marche, taille: TextUnit = 34.sp) {
    val c = m.cotation
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Text("BNB / USDT", color = C.doux, fontSize = 13.sp)
            Text(c?.let { prix(it.dernier) } ?: "…", color = C.texte, fontSize = taille, fontWeight = FontWeight.Bold)
        }
        Column(horizontalAlignment = Alignment.End) {
            PointDirect(m.enDirect)
            m.variation24h?.let { Text("${pct(it)} sur 24 h", color = couleur(it), fontSize = 13.sp) }
        }
    }
}

// ───────────────────────── Accueil ─────────────────────────

@Composable
fun EcranAccueil(vm: AreneViewModel) {
    val m by vm.marche.collectAsStateWithLifecycle()
    val capital by vm.capitalChoisi.collectAsStateWithLifecycle()
    val duree by vm.dureeChoisie.collectAsStateWithLifecycle()
    val historique by vm.historique.collectAsStateWithLifecycle()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column {
            Text("BNB Arène", color = C.or, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Text("Le vrai BNB, en direct. De l'argent fictif. Est-ce que tu aurais gagné ?",
                color = C.doux, fontSize = 15.sp)
        }
        Carte {
            EnTetePrix(m)
            m.volatilite24h?.let { v ->
                val p = m.cotation?.dernier
                Text(
                    "Agitation prévue sur 24 h : ±${String.format(Locale.FRANCE, "%.1f", v * 100)} %" +
                        (p?.let { " (entre ${prix(it * (1 - v))} et ${prix(it * (1 + v))}, 2 fois sur 3)" } ?: ""),
                    color = C.doux, fontSize = 13.sp,
                )
            }
        }
        Etiquette("Capital de départ")
        Choix(listOf("100 $", "1 000 $", "10 000 $"), capital, vm::choisirCapital)
        Etiquette("Durée de la partie")
        Choix(listOf("1 h", "4 h", "24 h"), duree, vm::choisirDuree)
        Carte {
            Text("Les règles", fontWeight = FontWeight.SemiBold, color = C.texte)
            listOf(
                "Le prix est celui de Binance, en temps réel.",
                "Chaque ordre coûte 0,1 % de frais, plus un petit glissement de prix, comme en vrai.",
                "Tes ordres limite et stop-loss s'exécutent même quand l'appli est fermée.",
                "À la fin, tu es comparé à « acheter au début et ne rien toucher ».",
            ).forEach { Text("•  $it", color = C.doux, fontSize = 14.sp) }
        }
        Button(
            onClick = {
                if (Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                vm.nouvellePartie()
            },
            enabled = m.cotation != null,
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = C.or, contentColor = Color.Black),
        ) { Text("Lancer la partie", fontSize = 17.sp, fontWeight = FontWeight.Bold) }
        if (historique.isNotEmpty()) {
            val battu = historique.count { it.batLeMarche && it.trades > 0 }
            Text("${historique.size} partie(s) jouée(s) · marché battu $battu fois",
                color = C.doux, fontSize = 13.sp, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        }
    }
}

// ───────────────────────── Partie en cours ─────────────────────────

@Composable
fun EcranPartie(vm: AreneViewModel, p: Partie) {
    val m by vm.marche.collectAsStateWithLifecycle()
    val maintenant by vm.maintenant.collectAsStateWithLifecycle()
    val bougies by vm.bougies.collectAsStateWithLifecycle()
    val intervalle by vm.intervalle.collectAsStateWithLifecycle()
    var feuille by remember { mutableStateOf<Boolean?>(null) }
    var confirmerFin by remember { mutableStateOf(false) }

    val px = m.cotation?.dernier ?: p.transactions.lastOrNull()?.prix ?: p.prixDepart
    val valeur = p.valeur(px)
    val gain = valeur - p.capital
    val garde = p.garde(px)
    val total = (p.fin - p.debut).toFloat()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        EnTetePrix(m)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row {
                Text("Fin dans ${duree(p.fin - maintenant)}", color = C.texte, fontSize = 14.sp, modifier = Modifier.weight(1f))
                Text("départ à ${prix(p.prixDepart)}", color = C.doux, fontSize = 13.sp)
            }
            LinearProgressIndicator(
                progress = { ((maintenant - p.debut) / total).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                color = C.or, trackColor = C.carte2,
            )
        }

        Carte {
            Etiquette("Ton portefeuille")
            Row(verticalAlignment = Alignment.Bottom) {
                Text(usd(valeur), color = C.texte, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(10.dp))
                Text("${usdSigne(gain)} (${pct(gain / p.capital)})", color = couleur(gain), fontSize = 15.sp,
                    modifier = Modifier.padding(bottom = 4.dp))
            }
            val ecart = valeur - garde
            Text(
                "Acheter et garder : ${usd(garde)}  →  " +
                    if (ecart >= 0) "tu bats le marché de ${usd(ecart)}" else "le marché te bat de ${usd(-ecart)}",
                color = couleur(ecart), fontSize = 13.sp,
            )
            HorizontalDivider(color = C.trait, modifier = Modifier.padding(vertical = 4.dp))
            Row {
                Colonne("Dollars libres", usd(p.usdtDispo), Modifier.weight(1f))
                Colonne("BNB détenus", bnb(p.bnb), Modifier.weight(1f))
                Colonne("Prix moyen", if (p.bnb > 0) prix(p.prixMoyen) else "—", Modifier.weight(1f))
            }
            Text("Frais payés : ${usd(p.fraisTotal)}", color = C.doux, fontSize = 12.sp)
        }

        val robots by vm.robots.collectAsStateWithLifecycle()
        if (robots.isNotEmpty()) Classement(valeur, p.capital, robots.associate { it.cle to it.valeur }, "Toi contre les robots")

        Carte {
            Choix(listOf("1 min", "5 min", "15 min", "1 h"), listOf("1m", "5m", "15m", "1h").indexOf(intervalle)) {
                vm.changerIntervalle(listOf("1m", "5m", "15m", "1h")[it])
            }
            Graphique(
                bougies = bougies, msBougie = dureeIntervalle(intervalle), prixActuel = m.cotation?.dernier,
                prixMoyen = p.prixMoyen, ordres = p.ordres, transactions = p.transactions,
                modifier = Modifier.fillMaxWidth().height(280.dp).padding(top = 8.dp),
                sigmaHeure = m.volatilite24h?.let { it / sqrt(24.0) },
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = { feuille = true }, modifier = Modifier.weight(1f).height(52.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = C.vert, contentColor = Color.White),
            ) { Text("Acheter", fontSize = 17.sp, fontWeight = FontWeight.Bold) }
            Button(
                onClick = { feuille = false }, modifier = Modifier.weight(1f).height(52.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = C.rouge, contentColor = Color.White),
            ) { Text("Vendre", fontSize = 17.sp, fontWeight = FontWeight.Bold) }
        }

        if (p.ordres.isNotEmpty()) {
            Carte {
                Etiquette("Ordres en attente")
                p.ordres.forEach { o ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${o.type.libelle} à ${prix(o.prix)}", color = when (o.type) {
                                TypeOrdre.ACHAT_LIMITE -> C.bleu
                                TypeOrdre.VENTE_LIMITE -> C.vert
                                TypeOrdre.STOP_LOSS -> C.rouge
                            }, fontSize = 15.sp)
                            Text(
                                if (o.type == TypeOrdre.ACHAT_LIMITE) usd(o.quantite) else bnb(o.quantite),
                                color = C.doux, fontSize = 12.sp,
                            )
                        }
                        IconButton(onClick = { vm.annulerOrdre(o.id) }) { Icon(Icons.Filled.Close, "Annuler", tint = C.doux) }
                    }
                }
            }
        }

        Carte {
            Etiquette("Tes opérations")
            if (p.transactions.isEmpty()) Text("Aucune pour l'instant. Tu peux aussi ne rien faire : c'est une stratégie.",
                color = C.doux, fontSize = 14.sp)
            p.transactions.asReversed().forEach { t ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text((if (t.achat) "Achat" else "Vente") + " · " + bnb(t.quantite),
                            color = if (t.achat) C.vert else C.rouge, fontSize = 14.sp)
                        Text("${heure(t.t)} · ${t.origine} · frais ${usd(t.fraisUsdt)}", color = C.doux, fontSize = 12.sp)
                    }
                    Text(prix(t.prix), color = C.texte, fontSize = 14.sp)
                }
            }
        }

        TextButton(onClick = { confirmerFin = true }, modifier = Modifier.fillMaxWidth()) {
            Text("Terminer la partie maintenant", color = C.doux)
        }
    }

    feuille?.let { achat -> FeuilleOrdre(vm, p, m, achat) { feuille = null } }

    if (confirmerFin) {
        AlertDialog(
            onDismissRequest = { confirmerFin = false },
            containerColor = C.carte,
            title = { Text("Terminer maintenant ?") },
            text = { Text("La partie s'arrête au prix actuel. Tes BNB sont comptés à leur valeur du moment.") },
            confirmButton = { TextButton({ confirmerFin = false; vm.terminerMaintenant() }) { Text("Terminer", color = C.or) } },
            dismissButton = { TextButton({ confirmerFin = false }) { Text("Continuer", color = C.doux) } },
        )
    }
}

@Composable
private fun Classement(valeurJoueur: Double, capital: Double, robots: Map<String, Double>, titre: String) {
    val lignes = (robots.map { (cle, v) ->
        val d = Robots.DEFS.firstOrNull { it.first == cle }
        val nom = if (cle == Robots.MA_REGLE) "🧪  Ta règle" else "${d?.third ?: "🤖"}  ${d?.second ?: cle}"
        Triple(nom, v, false)
    } + Triple("🧑  Toi", valeurJoueur, true)).sortedByDescending { it.second }
    Carte {
        Etiquette(titre)
        lignes.forEachIndexed { i, (nom, v, toi) ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                    .background(if (toi) C.or.copy(alpha = 0.12f) else Color.Transparent)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${i + 1}", color = C.doux, fontSize = 14.sp, modifier = Modifier.width(22.dp))
                Text(nom, color = if (toi) C.or else C.texte, fontSize = 15.sp,
                    fontWeight = if (toi) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f))
                Text(pct(v / capital - 1), color = couleur(v - capital), fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun Colonne(titre: String, valeur: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(titre, color = C.doux, fontSize = 12.sp)
        Text(valeur, color = C.texte, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

// ───────────────────────── Passer un ordre ─────────────────────────

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FeuilleOrdre(vm: AreneViewModel, p: Partie, m: Marche, achat: Boolean, fermer: () -> Unit) {
    val etat = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val types = if (achat) listOf("Au marché", "Limite") else listOf("Au marché", "Limite", "Stop-loss")
    var type by remember { mutableIntStateOf(0) }
    var prixTexte by remember { mutableStateOf(m.cotation?.let { String.format(Locale.US, "%.2f", it.dernier) } ?: "") }
    var part by remember { mutableFloatStateOf(1f) }
    val c = m.cotation
    val accent = if (achat) C.vert else C.rouge

    val dispo = if (achat) p.usdtDispo else p.bnb
    val quantite = dispo * part
    val prixSaisi = prixTexte.replace(',', '.').toDoubleOrNull()
    val prixExec = when {
        type == 0 && c != null -> if (achat) c.ask * (1 + GLISSEMENT) else c.bid * (1 - GLISSEMENT)
        type == 2 -> prixSaisi?.let { it * (1 - GLISSEMENT) }
        else -> prixSaisi
    }

    ModalBottomSheet(onDismissRequest = fermer, sheetState = etat, containerColor = C.carte) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(if (achat) "Acheter du BNB" else "Vendre du BNB", color = accent, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Choix(types, type) { type = it }
            if (c != null) Text(
                "Achat possible à ${prix(c.ask)} · vente possible à ${prix(c.bid)}",
                color = C.doux, fontSize = 13.sp,
            )
            if (type > 0) {
                OutlinedTextField(
                    value = prixTexte, onValueChange = { prixTexte = it },
                    label = { Text(if (type == 2) "Vendre si le prix descend à" else if (achat) "Acheter si le prix descend à" else "Vendre si le prix monte à") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = accent, focusedLabelColor = accent, cursorColor = accent,
                        unfocusedBorderColor = C.trait,
                    ),
                )
                if (c != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val ecarts = if (type == 2 || achat) listOf(-0.005, -0.01, -0.02, -0.05) else listOf(0.005, 0.01, 0.02, 0.05)
                    ecarts.forEach { e ->
                        Pastille(String.format(Locale.FRANCE, "%+.1f %%", e * 100)) {
                            prixTexte = String.format(Locale.US, "%.2f", c.dernier * (1 + e))
                        }
                    }
                }
            }
            Column {
                Row {
                    Text(if (achat) "Montant" else "Quantité", color = C.doux, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Text(if (achat) usd(quantite) else bnb(quantite), color = C.texte, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                Slider(
                    value = part, onValueChange = { part = it },
                    colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = C.carte2),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0.25f, 0.5f, 0.75f, 1f).forEach { f ->
                        Box(Modifier.weight(1f)) { Pastille("${(f * 100).toInt()} %", plein = true) { part = f } }
                    }
                }
                Text(
                    if (achat) "Disponible : ${usd(p.usdtDispo)}" else "Disponible : ${bnb(p.bnb)}",
                    color = C.doux, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp),
                )
            }
            val sigmaH = m.volatilite24h?.let { it / sqrt(24.0) }
            if (type == 2 && c != null && sigmaH != null) {
                val heures = ((p.fin - System.currentTimeMillis()) / 3_600_000.0).coerceIn(1.0, 24.0)
                Pastille("🧠 Stop intelligent : 1,5 × l'agitation prévue", plein = true) {
                    prixTexte = String.format(Locale.US, "%.2f", c.bid * (1 - 1.5 * sigmaH * sqrt(heures)))
                }
                if (prixSaisi != null && prixSaisi > c.bid * (1 - sigmaH)) Text(
                    "⚠️ Stop très serré : le prix bouge normalement de ±${String.format(Locale.FRANCE, "%.2f", sigmaH * 100)} % en une heure, il risque de sauter sur du simple bruit.",
                    color = C.or, fontSize = 12.sp,
                )
            }
            if (prixExec != null && prixExec > 0 && quantite > 0) {
                val recu = if (achat) quantite / prixExec * (1 - FRAIS) else quantite * prixExec * (1 - FRAIS)
                val frais = if (achat) quantite * FRAIS else quantite * prixExec * FRAIS
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(C.carte2).padding(12.dp)) {
                    Text("Tu recevras ≈ " + if (achat) bnb(recu) else usd(recu), color = C.texte, fontSize = 15.sp)
                    Text("Frais ≈ ${usd(frais)}" + if (type == 0) " · prix d'exécution ≈ ${prix(prixExec)}" else "",
                        color = C.doux, fontSize = 12.sp)
                    if (achat) {
                        // Pour être rentable, il faut revendre assez haut pour payer les frais d'achat ET de vente
                        val seuil = prixExec / (1 - FRAIS) / (1 - FRAIS) / (1 - GLISSEMENT)
                        Text("Rentable seulement si tu revends au-dessus de ${prix(seuil)} (${pct(seuil / prixExec - 1)})",
                            color = C.or, fontSize = 12.sp)
                    } else if (p.bnb > 0) {
                        val res = recu - quantite * p.prixMoyen
                        Text("Résultat de cette vente ≈ ${usdSigne(res)} (frais compris)", color = couleur(res), fontSize = 12.sp)
                    }
                    if (type == 2 && p.bnb > 0) {
                        val perte = prixExec / p.prixMoyen - 1
                        Text("Si le stop se déclenche : ${pct(perte)} par rapport à ton prix moyen", color = couleur(perte), fontSize = 12.sp)
                    }
                }
            }
            Button(
                onClick = {
                    when {
                        type == 0 && achat -> vm.acheterMarche(quantite)
                        type == 0 -> vm.vendreMarche(quantite)
                        prixSaisi == null -> { vm.message.value = "Indique un prix"; return@Button }
                        achat -> vm.placerOrdre(TypeOrdre.ACHAT_LIMITE, prixSaisi, quantite)
                        type == 1 -> vm.placerOrdre(TypeOrdre.VENTE_LIMITE, prixSaisi, quantite)
                        else -> vm.placerOrdre(TypeOrdre.STOP_LOSS, prixSaisi, quantite)
                    }
                    fermer()
                },
                enabled = quantite > 0 && c != null,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.White),
            ) {
                Text(
                    when {
                        type == 0 -> if (achat) "Acheter maintenant" else "Vendre maintenant"
                        type == 2 -> "Placer le stop-loss"
                        else -> "Placer l'ordre limite"
                    },
                    fontSize = 16.sp, fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun Pastille(texte: String, plein: Boolean = false, action: () -> Unit) {
    Box(
        (if (plein) Modifier.fillMaxWidth() else Modifier)
            .clip(RoundedCornerShape(8.dp)).border(1.dp, C.trait, RoundedCornerShape(8.dp))
            .clickable(onClick = action).padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) { Text(texte, color = C.texte, fontSize = 13.sp) }
}

// ───────────────────────── Résultat ─────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EcranResultat(vm: AreneViewModel, p: Partie) {
    val r = Resume.de(p)
    val verdict = when {
        r.trades == 0 -> "Tu n'as rien fait : tes dollars n'ont pas bougé."
        r.gagne && r.batLeMarche -> "Bravo : tu as gagné ET battu le marché."
        r.gagne -> "Gagné… mais ne rien faire aurait rapporté plus."
        r.batLeMarche -> "Perdu, mais moins que le marché : tu as limité la casse."
        else -> "Perdu, et le marché a fait mieux que toi."
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(12.dp))
        Text("Partie terminée", color = C.doux, fontSize = 15.sp)
        Text(pct(r.resultat), color = couleur(r.resultat), fontSize = 52.sp, fontWeight = FontWeight.Bold)
        Text("${usd(r.capital)}  →  ${usd(r.valeur)}", color = C.texte, fontSize = 17.sp)
        Text(verdict, color = C.texte, fontSize = 17.sp, textAlign = TextAlign.Center, fontWeight = FontWeight.Medium)
        Carte {
            Ligne("Acheter et garder", "${pct(r.resultatMarche)} (${usd(r.garde)})", couleur(r.resultatMarche))
            Ligne("Toi face au marché", usdSigne(r.valeur - r.garde), couleur(r.valeur - r.garde))
            Ligne("Prix du BNB", "${prix(r.prixDepart)} → ${prix(r.prixFinal)}")
            Ligne("Opérations", "${r.trades}")
            Ligne("Frais payés", usd(r.frais))
            Ligne("Pire chute en cours de partie", pct(r.chuteMax), if (r.chuteMax < -0.05) C.rouge else C.texte)
            Ligne("Durée", duree(r.fin - r.debut))
        }
        if (r.robots.isNotEmpty()) Classement(r.valeur, r.capital, r.robots, "Classement final")
        else Text("Calcul du classement des robots…", color = C.doux, fontSize = 13.sp)
        if (r.badges.isNotEmpty()) FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth(),
        ) {
            r.badges.forEach { b ->
                Text(b, color = C.texte, fontSize = 14.sp, modifier = Modifier.clip(RoundedCornerShape(20.dp))
                    .background(C.carte2).padding(horizontal = 12.dp, vertical = 7.dp))
            }
        }
        Button(
            onClick = vm::fermerResultat, modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = C.or, contentColor = Color.Black),
        ) { Text("Nouvelle partie", fontSize = 17.sp, fontWeight = FontWeight.Bold) }
    }
}

@Composable
internal fun Ligne(titre: String, valeur: String, coul: Color = C.texte) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(titre, color = C.doux, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Text(valeur, color = coul, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

// ───────────────────────── Historique ─────────────────────────

@Composable
fun EcranHistorique(vm: AreneViewModel) {
    val h by vm.historique.collectAsStateWithLifecycle()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Historique", color = C.texte, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        if (h.isEmpty()) {
            Text("Aucune partie terminée pour l'instant. Lance-toi !", color = C.doux, fontSize = 15.sp)
            return@Column
        }
        val jouees = h.filter { it.trades > 0 }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Stat("Parties", "${h.size}", Modifier.weight(1f))
            Stat("Gagnées", if (jouees.isEmpty()) "—" else "${jouees.count { it.gagne } * 100 / jouees.size} %", Modifier.weight(1f))
            Stat("Marché battu", if (jouees.isEmpty()) "—" else "${jouees.count { it.batLeMarche } * 100 / jouees.size} %", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Stat("Meilleure", pct(h.maxOf { it.resultat }), Modifier.weight(1f))
            Stat("Pire", pct(h.minOf { it.resultat }), Modifier.weight(1f))
            Stat("Frais payés", usd(h.sumOf { it.frais }), Modifier.weight(1f))
        }
        h.forEach { r ->
            Carte {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(jour(r.debut), color = C.texte, fontSize = 15.sp)
                        Text("${duree(r.fin - r.debut)} · ${r.trades} opération(s) · marché ${pct(r.resultatMarche)}",
                            color = C.doux, fontSize = 12.sp)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(pct(r.resultat), color = couleur(r.resultat), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        if (r.trades > 0) Text(if (r.batLeMarche) "marché battu" else "battu par le marché",
                            color = if (r.batLeMarche) C.or else C.doux, fontSize = 12.sp)
                        r.rang?.let { Text(if (it == 1) "1er face aux robots" else "${it}e face aux robots", color = C.doux, fontSize = 12.sp) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun Stat(titre: String, valeur: String, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(C.carte).padding(12.dp)) {
        Text(titre, color = C.doux, fontSize = 12.sp)
        Text(valeur, color = C.texte, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
}
