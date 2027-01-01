package fr.joelbroutin.arene.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.joelbroutin.arene.AreneViewModel
import fr.joelbroutin.arene.EtatAtelier
import fr.joelbroutin.arene.data.Perf
import fr.joelbroutin.arene.data.RapportAtelier
import fr.joelbroutin.arene.data.Recherche
import fr.joelbroutin.arene.data.Regle
import fr.joelbroutin.arene.data.Robots
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ln
import kotlin.math.roundToInt

private fun dateA(ms: Long) = SimpleDateFormat("MMM yyyy", Locale.FRANCE).format(Date(ms))
private fun f2(x: Double) = String.format(Locale.FRANCE, "%.2f", x)
private fun pct0(x: Double) = String.format(Locale.FRANCE, "%+.0f %%", x * 100)

@Composable
fun EcranAtelier(vm: AreneViewModel) {
    val r by vm.regle.collectAsStateWithLifecycle()
    val etat by vm.atelier.collectAsStateWithLifecycle()
    val choix by vm.choixAtelier.collectAsStateWithLifecycle()
    val enJeu by vm.regleEnJeu.collectAsStateWithLifecycle()
    val historique by vm.historique.collectAsStateWithLifecycle()
    val alerte by vm.alerteActive.collectAsStateWithLifecycle()
    val alerteIntervalle by vm.alerteIntervalle.collectAsStateWithLifecycle()
    val avis by vm.alerteAvis.collectAsStateWithLifecycle()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) { vm.majAvis() }
    val intervalle = AreneViewModel.ATELIER_OPTIONS[choix].first
    val unite = AreneViewModel.UNITES.getValue(intervalle)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column {
            Text("Atelier", color = C.texte, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text("Construis ta propre règle, puis passe-la aux six épreuves qui démasquent les stratégies chanceuses.",
                color = C.doux, fontSize = 14.sp)
        }

        // ───── Construction ─────
        Etiquette("1. Ta règle : investi quand toutes les conditions actives sont vraies")
        Condition("Tendance", "Prix au-dessus de sa moyenne", r.tendance > 0, { vm.modifierRegle(r.copy(tendance = if (it) 100 else 0)) }) {
            Curseur("Moyenne sur ${r.tendance} $unite", r.tendance, 5..300) { vm.modifierRegle(r.copy(tendance = it)) }
        }
        Condition("Croisement", "Moyenne courte au-dessus de la longue", r.court > 0, {
            vm.modifierRegle(if (it) r.copy(court = 20, long = 100) else r.copy(court = 0, long = 0))
        }) {
            Curseur("Courte : ${r.court} $unite", r.court, 2..100) { vm.modifierRegle(r.copy(court = it, long = maxOf(r.long, it + 5))) }
            Curseur("Longue : ${r.long} $unite", r.long, 10..300) { vm.modifierRegle(r.copy(long = maxOf(it, r.court + 5))) }
        }
        Condition("Momentum", "En hausse sur la période", r.momentum > 0, { vm.modifierRegle(r.copy(momentum = if (it) 30 else 0)) }) {
            Curseur("Sur ${r.momentum} $unite", r.momentum, 2..300) { vm.modifierRegle(r.copy(momentum = it)) }
        }
        Condition("Pas de surchauffe", "RSI sous un seuil", r.rsiMax > 0, { vm.modifierRegle(r.copy(rsiMax = if (it) 75 else 0)) }) {
            Curseur("RSI sous ${r.rsiMax}", r.rsiMax, 55..95) { vm.modifierRegle(r.copy(rsiMax = it)) }
        }
        Condition("Marché calme", "Agitation récente sous sa moyenne", r.calme, { vm.modifierRegle(r.copy(calme = it)) }) {}

        Etiquette("2. Protection et taille")
        Condition("Stop suiveur", "Sortir si le prix recule sous le plus haut depuis l'achat", r.stop > 0, { vm.modifierRegle(r.copy(stop = if (it) 10 else 0)) }) {
            Curseur("Recul de ${r.stop} %", r.stop, 1..40) { vm.modifierRegle(r.copy(stop = it)) }
        }
        Condition("Taille selon l'agitation", "Investir moins quand le marché s'agite plus que d'habitude", r.tailleVol, { vm.modifierRegle(r.copy(tailleVol = it)) }) {}

        Carte {
            Etiquette("En clair")
            Text("Je suis investi quand ${r.phrases(unite).joinToString(", et ")}." +
                (if (r.stop > 0) " Je sors si le prix recule de ${r.stop} % depuis son plus haut." else "") +
                (if (r.tailleVol) " J'investis moins quand ça s'agite." else ""),
                color = C.texte, fontSize = 15.sp)
            val reglages = listOf(r.tendance > 0, r.court > 0, r.momentum > 0, r.rsiMax > 0, r.calme, r.stop > 0, r.tailleVol).count { it }
            if (reglages >= 4) Text("$reglages réglages : plus il y en a, plus la règle risque de coller au passé.", color = C.or, fontSize = 13.sp)
        }

        // ───── Test ─────
        Etiquette("3. Le crible")
        Choix(AreneViewModel.ATELIER_OPTIONS.map { it.second.substringBefore(" ·") }, choix, vm::choisirAtelier)
        Text("Historique : ${AreneViewModel.ATELIER_OPTIONS[choix].second.substringAfter("· ")} · BNB, puis BTC, ETH, SOL et XRP pour vérifier",
            color = C.doux, fontSize = 13.sp)
        val enCours = etat is EtatAtelier.EnCours
        Button(
            onClick = vm::testerRegle, enabled = !enCours,
            modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = C.or, contentColor = Color.Black),
        ) { Text(if (enCours) "Épreuves en cours…" else "Passer ma règle au crible", fontSize = 16.sp, fontWeight = FontWeight.Bold) }
        OutlinedButton(
            onClick = vm::chercherRegle, enabled = !enCours,
            modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(12.dp),
        ) { Text("🔎 Laisser l'appli chercher la meilleure règle", color = C.or, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }

        when (val e = etat) {
            EtatAtelier.Vide -> Carte {
                Text("Les six épreuves", fontWeight = FontWeight.SemiBold, color = C.texte)
                listOf(
                    "Hors échantillon : jugée sur une période qu'elle n'a pas vue.",
                    "Le hasard : rejouée sur 200 faux marchés mélangés.",
                    "Les autres cryptos : un vrai effet se retrouve ailleurs.",
                    "Les voisins : des réglages proches doivent donner des résultats proches.",
                    "Les frais doublés : un avantage fragile disparaît.",
                    "Année par année : pas un seul coup de chance.",
                ).forEach { Text("•  $it", color = C.doux, fontSize = 14.sp) }
            }
            is EtatAtelier.EnCours -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(color = C.or, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Text(e.message, color = C.doux, fontSize = 14.sp)
            }
            is EtatAtelier.Erreur -> Text("Test impossible : ${e.message}", color = C.rouge, fontSize = 14.sp)
            is EtatAtelier.Pret -> RapportRegle(e.rapport)
            is EtatAtelier.Trouvee -> Trouvee(e.recherche, unite, vm::adopterTrouvee)
        }

        // ───── En direct ─────
        Etiquette("4. L'épreuve du réel")
        Carte {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("🧪 Faire jouer ma règle dans mes parties", color = C.texte, fontWeight = FontWeight.SemiBold)
                    Text("Elle affronte les robots en direct, sur le vrai prix. Le seul test qu'aucun backtest ne remplace.",
                        color = C.doux, fontSize = 13.sp)
                }
                Switch(enJeu, vm::mettreEnJeu, colors = SwitchDefaults.colors(checkedTrackColor = C.or, checkedThumbColor = Color.Black))
            }
            val parties = historique.filter { Robots.MA_REGLE in it.robots && "achat_garde" in it.robots }
            if (parties.isNotEmpty()) {
                val gain = parties.map { it.robots.getValue(Robots.MA_REGLE) / it.capital - 1 }
                val garde = parties.map { it.robots.getValue("achat_garde") / it.capital - 1 }
                val gagnees = parties.indices.count { gain[it] > garde[it] }
                Text("En direct sur ${parties.size} partie(s) : ${pct(gain.average())} en moyenne, contre ${pct(garde.average())} en gardant. " +
                    "Meilleure que « garder » $gagnees fois sur ${parties.size}.",
                    color = couleur(gain.average() - garde.average()), fontSize = 14.sp)
                if (parties.size < 30) Text("Il faut une trentaine de parties avant de conclure quoi que ce soit.", color = C.doux, fontSize = 12.sp)
            } else if (enJeu) {
                Text("Lance une partie : ta règle apparaîtra dans le classement.", color = C.doux, fontSize = 13.sp)
            }
        }
        Carte {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("🔔 Me prévenir quand ma règle change d'avis", color = C.texte, fontWeight = FontWeight.SemiBold)
                    Text("Sur le vrai prix du BNB, en ${AreneViewModel.UNITES.getValue(if (alerte) alerteIntervalle else intervalle)}, même appli fermée (vérifié toutes les 15 min environ).",
                        color = C.doux, fontSize = 13.sp)
                }
                Switch(alerte, { oui ->
                    if (oui && Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    vm.activerAlerte(oui)
                }, colors = SwitchDefaults.colors(checkedTrackColor = C.or, checkedThumbColor = Color.Black))
            }
            if (alerte) {
                val (etatAvis, quand, prixAvis) = avis
                Text(
                    when (etatAvis) {
                        1 -> "Dernier avis : investi (BNB à ${prix(prixAvis)}, ${jour(quand)})"
                        0 -> "Dernier avis : en dehors du marché (BNB à ${prix(prixAvis)}, ${jour(quand)})"
                        else -> "Premier avis en cours : la règle note sa position actuelle sans te prévenir."
                    },
                    color = if (etatAvis == 1) C.vert else C.doux, fontSize = 13.sp,
                )
                Text("Un avis n'est pas un conseil : suis-le en démo, pas avec ton argent.", color = C.doux, fontSize = 12.sp)
            }
        }
        Text("Outil d'étude, pas un conseil en investissement.", color = C.doux, fontSize = 12.sp)
    }
}

@Composable
private fun Trouvee(t: Recherche, unite: String, adopter: () -> Unit) {
    val r = t.regle
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Carte {
            Etiquette("${t.essais} règles essayées sur le passé (jusqu'à ${dateA(t.finEntrainement)}), sur les 5 cryptos")
            Text("La meilleure : investi quand ${r.phrases(unite).joinToString(", et ")}." +
                (if (r.stop > 0) " Stop suiveur à ${r.stop} %." else "") + (if (r.tailleVol) " Taille selon l'agitation." else ""),
                color = C.texte, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text("Sur le passé, elle gagnait en moyenne ${f2(t.scoreEntrainement)} de rendement/risque de plus que « garder ». " +
                "Chercher parmi des centaines de règles fabrique de la chance : le vrai verdict, c'est le score de robustesse ci-dessous, calculé sur une période qu'elle n'a jamais vue.",
                color = C.doux, fontSize = 13.sp)
            Button(
                onClick = adopter, modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = C.or, contentColor = Color.Black),
            ) { Text("Enregistrer comme ma règle", fontWeight = FontWeight.Bold) }
            if (t.rapport.score < 50) Text("Score faible : même la meilleure du passé ne tient pas sur l'inconnu. Ça arrive souvent, et c'est une vraie information.",
                color = C.or, fontSize = 13.sp)
        }
        if (t.podium.size > 1) Carte {
            Etiquette("Les suivantes (gain sur « garder » dans le passé)")
            t.podium.drop(1).forEach { (rg, o) ->
                Text("•  ${rg.phrases(unite).joinToString(", ")}${if (rg.stop > 0) ", stop ${rg.stop} %" else ""} : ${f2(o)}", color = C.texte, fontSize = 13.sp)
            }
        }
        RapportRegle(t.rapport)
    }
}

@Composable
private fun Condition(titre: String, sousTitre: String, active: Boolean, basculer: (Boolean) -> Unit, reglages: @Composable () -> Unit) {
    Carte {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(titre, color = if (active) C.texte else C.doux, fontWeight = FontWeight.SemiBold)
                Text(sousTitre, color = C.doux, fontSize = 12.sp)
            }
            Switch(active, basculer, colors = SwitchDefaults.colors(checkedTrackColor = C.or, checkedThumbColor = Color.Black))
        }
        if (active) reglages()
    }
}

@Composable
private fun Curseur(libelle: String, valeur: Int, plage: IntRange, changer: (Int) -> Unit) {
    Text(libelle, color = C.or, fontSize = 13.sp)
    Slider(
        value = valeur.toFloat().coerceIn(plage.first.toFloat(), plage.last.toFloat()),
        onValueChange = { changer(it.roundToInt()) },
        valueRange = plage.first.toFloat()..plage.last.toFloat(),
        colors = SliderDefaults.colors(thumbColor = C.or, activeTrackColor = C.or),
    )
}

@Composable
private fun RapportRegle(r: RapportAtelier) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // Score
        Carte {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Jauge(r.score, Modifier.size(96.dp))
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text("Robustesse ${r.score}/100", color = C.texte, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(r.verdict, color = couleurScore(r.score), fontSize = 14.sp)
                }
            }
            Text("BNB, ${dateA(r.debut)} → ${dateA(r.fin)} · test sur la période après ${dateA(r.coupure)}", color = C.doux, fontSize = 12.sp)
        }

        // Courbe
        Carte {
            Etiquette("1 $ sur tout l'historique (échelle logarithmique)")
            CourbesAtelier(listOf(r.courbeGarder, r.courbe), Modifier.fillMaxWidth().height(180.dp))
            Legende(C.doux, "Garder", r.completGarder)
            Legende(C.or, "Ta règle", r.complet)
            val protection = r.complet.chuteMax - r.completGarder.chuteMax
            if (protection > 0.05) Text("Ta règle réduit la pire chute de ${(protection * 100).roundToInt()} points.", color = C.vert, fontSize = 13.sp)
        }

        // Épreuves
        Etiquette("Les six épreuves")
        r.epreuves.forEach { ep ->
            Carte {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(26.dp).clip(CircleShape).background(if (ep.reussie) C.vert else C.carte2), contentAlignment = Alignment.Center) {
                        Text(if (ep.reussie) "✓" else "✗", color = if (ep.reussie) Color.Black else C.rouge, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(ep.titre, color = C.texte, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text("${ep.points}/${ep.max}", color = C.doux, fontSize = 13.sp)
                }
                Text(ep.detail, color = C.doux, fontSize = 13.sp)
            }
        }

        // Marchés
        Carte {
            Etiquette("Rendement/risque, ta règle contre « garder »")
            r.marches.forEach { m ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(m.symbole.removeSuffix("USDT"), color = C.texte, fontSize = 14.sp, modifier = Modifier.width(52.dp))
                    Text("${f2(m.regle.sharpe)} / ${f2(m.garder.sharpe)}", color = if (m.ameliore) C.vert else C.texte, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Text("chute ${pct0(m.regle.chuteMax)} / ${pct0(m.garder.chuteMax)}", color = if (m.protege) C.vert else C.doux, fontSize = 12.sp)
                }
            }
        }

        // Portefeuille
        r.portefeuille?.let { pf ->
            Carte {
                Etiquette("Plus loin : la même règle sur ${pf.symboles.size} cryptos à parts égales, depuis ${dateA(pf.debut)}")
                CourbesAtelier(listOf(pf.courbeGarder, pf.courbe), Modifier.fillMaxWidth().height(150.dp))
                Legende(C.doux, "Garder les ${pf.symboles.size}", pf.garder)
                Legende(C.or, "Ta règle sur les ${pf.symboles.size}", pf.regle)
                Text(
                    if (pf.regle.sharpe > pf.regleBnb.sharpe)
                        "Répartie sur plusieurs cryptos, ta règle a un meilleur rendement/risque (${f2(pf.regle.sharpe)}) que sur le BNB seul (${f2(pf.regleBnb.sharpe)}) : c'est l'effet de la diversification."
                    else
                        "Ici, la diversification n'améliore pas le rendement/risque (${f2(pf.regle.sharpe)} contre ${f2(pf.regleBnb.sharpe)} sur le BNB seul) : les cryptos bougent trop ensemble.",
                    color = C.texte, fontSize = 13.sp,
                )
            }
        }

        // Réglage glissant
        r.glissant?.let { g ->
            Carte {
                Etiquette("Plus loin : se recaler chaque mois sur l'année écoulée (depuis ${dateA(g.debut)})")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Stat("Recalée", f2(g.glissant.sharpe), Modifier.weight(1f))
                    Stat("Fixe", f2(g.fixe.sharpe), Modifier.weight(1f))
                    Stat("Garder", f2(g.garder.sharpe), Modifier.weight(1f))
                }
                val changements = g.echelles.zipWithNext().count { (a, b) -> a != b }
                Text(
                    (if (g.utile) "Se recaler aide : le marché change de rythme, et la règle suit."
                    else "Se recaler n'apporte rien de net : le meilleur réglage d'hier n'est pas celui de demain.") +
                        " Réglage changé $changements fois sur ${g.echelles.size} mois. Rendement/risque, plus c'est haut mieux c'est.",
                    color = C.texte, fontSize = 13.sp,
                )
            }
        }

        // Années
        if (r.annees.isNotEmpty()) Carte {
            Etiquette("Année par année")
            r.annees.forEach { (a, regle, garder) ->
                Row {
                    Text("$a", color = C.texte, fontSize = 14.sp, modifier = Modifier.width(52.dp))
                    Text("règle ${pct0(regle)}", color = couleur(regle), fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Text("garder ${pct0(garder)}", color = C.doux, fontSize = 14.sp)
                }
            }
        }

        // Voisins
        if (r.voisins.isNotEmpty()) Carte {
            Etiquette("Réglages voisins (rendement/risque, « garder » = ${f2(r.completGarder.sharpe)})")
            r.voisins.forEach { (nom, s) ->
                Row {
                    Text(nom, color = C.texte, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Text(f2(s), color = if (s > r.completGarder.sharpe) C.vert else C.rouge, fontSize = 14.sp)
                }
            }
        }

        Carte {
            Etiquette("Et maintenant ?")
            listOf(
                if (r.score >= 75) "Active « Faire jouer ma règle » : une trentaine de parties en direct te dira si elle tient dans le réel."
                else "Retire une condition plutôt que d'en ajouter : les règles simples survivent mieux hors du passé.",
                "Un rendement/risque à peine au-dessus de « garder » ne vaut pas les heures passées à le suivre.",
                "Viser moins de casse est plus réaliste que viser plus de gains : regarde d'abord la pire chute.",
            ).forEach { Text("•  $it", color = C.texte, fontSize = 14.sp) }
        }
    }
}

private fun couleurScore(s: Int) = when {
    s >= 75 -> C.vert
    s >= 50 -> C.or
    else -> C.rouge
}

@Composable
private fun Jauge(score: Int, modifier: Modifier) {
    val coul = couleurScore(score)
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val epais = size.minDimension * 0.11f
            drawArc(C.carte2, 135f, 270f, false, style = Stroke(epais, cap = StrokeCap.Round))
            drawArc(coul, 135f, 270f * score / 100f, false, style = Stroke(epais, cap = StrokeCap.Round))
        }
        Text("$score", color = C.texte, fontSize = 28.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Legende(coul: Color, nom: String, p: Perf) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(coul))
        Spacer(Modifier.width(8.dp))
        Text(nom, color = C.texte, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text("${pct0(p.parAn)}/an · chute ${pct0(p.chuteMax)} · ${p.trades} achats", color = C.doux, fontSize = 12.sp)
    }
}

@Composable
private fun CourbesAtelier(series: List<List<Double>>, modifier: Modifier) {
    val couleurs = listOf(C.doux, C.or)
    Canvas(modifier) {
        val tous = series.flatten().filter { it > 0 }
        if (tous.isEmpty()) return@Canvas
        var lo = ln(tous.min())
        var hi = ln(tous.max())
        if (hi - lo < 1e-6) { lo -= 0.01; hi += 0.01 }
        fun y(v: Double) = (size.height * (1 - (ln(v.coerceAtLeast(1e-9)) - lo) / (hi - lo))).toFloat()
        drawLine(C.trait, Offset(0f, y(1.0)), Offset(size.width, y(1.0)), 1f)
        series.forEachIndexed { k, s ->
            if (s.size < 2) return@forEachIndexed
            val pas = maxOf(1, s.size / 500)
            val chemin = Path()
            var i = 0
            while (i < s.size) {
                val x = size.width * i / (s.size - 1)
                if (i == 0) chemin.moveTo(x, y(s[i])) else chemin.lineTo(x, y(s[i]))
                i += pas
            }
            chemin.lineTo(size.width, y(s.last()))
            drawPath(chemin, couleurs[k % couleurs.size], style = Stroke(if (k == 1) 4f else 2.5f))
        }
    }
}
