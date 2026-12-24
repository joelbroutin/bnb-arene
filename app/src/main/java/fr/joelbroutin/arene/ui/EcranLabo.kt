package fr.joelbroutin.arene.ui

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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.joelbroutin.arene.AreneViewModel
import fr.joelbroutin.arene.EtatLabo
import fr.joelbroutin.arene.data.RapportLabo
import fr.joelbroutin.arene.data.ResultatStrategie
import fr.joelbroutin.arene.data.Robots
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ln

private val COULEURS_LABO = listOf(
    Color(0xFFEAECEF), Color(0xFFF0B90B), Color(0xFF4FA3FF), Color(0xFF2EBD85),
    Color(0xFFFF6B9A), Color(0xFFB38CFF), Color(0xFFFF9548),
)

private fun dateCourte(ms: Long) = SimpleDateFormat("d MMM yy", Locale.FRANCE).format(Date(ms))
private fun pct1(x: Double) = String.format(Locale.FRANCE, "%.1f %%", x * 100)

@Composable
fun EcranLabo(vm: AreneViewModel) {
    val etat by vm.labo.collectAsStateWithLifecycle()
    val choix by vm.choixLabo.collectAsStateWithLifecycle()
    val dateReglages by vm.dateReglages.collectAsStateWithLifecycle()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column {
            Text("Labo", color = C.texte, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text("Teste les stratégies classiques sur le vrai historique du BNB, frais compris, et vérifie si elles battent le hasard.",
                color = C.doux, fontSize = 14.sp)
        }
        Choix(AreneViewModel.LABO_OPTIONS.map { it.second.substringBefore(" ·") }, choix, vm::choisirLabo)
        Text(AreneViewModel.LABO_OPTIONS[choix].second.substringAfter("· ").replaceFirstChar { it.uppercase() } +
            if (AreneViewModel.LABO_OPTIONS[choix].first == Robots.INTERVALLE) " · les robots adopteront les réglages trouvés" else "",
            color = C.doux, fontSize = 13.sp)

        val enCours = etat is EtatLabo.EnCours
        Button(
            onClick = vm::lancerLabo, enabled = !enCours,
            modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = C.or, contentColor = Color.Black),
        ) { Text(if (enCours) "Analyse en cours…" else "Lancer l'analyse", fontSize = 16.sp, fontWeight = FontWeight.Bold) }

        when (val e = etat) {
            EtatLabo.Vide -> Carte {
                Text("Comment ça marche", fontWeight = FontWeight.SemiBold, color = C.texte)
                listOf(
                    "Chaque stratégie est réglée au mieux sur 70 % de l'historique.",
                    "Puis jugée sur les 30 % restants, qu'elle n'a jamais vus.",
                    "Elle est rejouée sur 200 faux marchés aux variations mélangées : si elle y fait aussi bien, c'était de la chance.",
                    "L'analyse prend de quelques secondes à une minute.",
                ).forEach { Text("•  $it", color = C.doux, fontSize = 14.sp) }
                if (dateReglages > 0) Text("Robots réglés par le Labo le ${jour(dateReglages)}", color = C.or, fontSize = 13.sp)
            }
            is EtatLabo.EnCours -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(color = C.or, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Text(e.message, color = C.doux, fontSize = 14.sp)
            }
            is EtatLabo.Erreur -> Text("Analyse impossible : ${e.message}", color = C.rouge, fontSize = 14.sp)
            is EtatLabo.Pret -> Rapport(e.rapport)
        }
        Text("Outil d'étude, pas un conseil en investissement.", color = C.doux, fontSize = 12.sp)
    }
}

@Composable
private fun Rapport(r: RapportLabo) {
    val ref = r.reference.test
    val meilleure = r.resultats.drop(1).maxByOrNull { it.test.sharpe }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("${r.nbBougies} bougies · entraînement du ${dateCourte(r.debutEntrainement)} au ${dateCourte(r.debutTest)} · test jusqu'au ${dateCourte(r.fin)}",
            color = C.doux, fontSize = 12.sp)

        // Verdict
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.carte).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (r.gagnantes.isNotEmpty()) {
                Text("${r.gagnantes.joinToString()} bat l'achat-garde, au-delà du hasard.", color = C.vert,
                    fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text("Piste intéressante, à confirmer sur d'autres périodes avant d'y croire.", color = C.texte, fontSize = 14.sp)
            } else {
                Text("Aucune stratégie ne bat l'achat-garde de façon fiable.", color = C.or,
                    fontWeight = FontWeight.Bold, fontSize = 16.sp)
                meilleure?.let {
                    Text("La meilleure sur le test (${it.strategie.titre}, ${pct(it.test.total)}) ne fait pas mieux qu'un marché mélangé au hasard.",
                        color = C.texte, fontSize = 14.sp)
                }
            }
            Text("Deviner la direction : ${pct1(r.precisionDirection)} de bonnes réponses, contre ${pct1(r.baseDirection)} en pariant toujours dans le même sens.",
                color = C.texte, fontSize = 14.sp)
            Text("La volatilité, elle, se prévoit : mouvement typique ±${String.format(Locale.FRANCE, "%.2f", r.sigma * 100)} % par bougie.",
                color = C.texte, fontSize = 14.sp)
        }

        // Courbes
        Carte {
            Etiquette("Que serait devenu 1 $ sur la période de test")
            val series = r.resultats.map { it.strategie.titre to it.courbe } + ("Modèle de direction" to r.courbeDirection)
            Courbes(series.map { it.second }, Modifier.fillMaxWidth().height(200.dp))
            series.forEachIndexed { i, (nom, c) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(COULEURS_LABO[i % COULEURS_LABO.size]))
                    Spacer(Modifier.width(8.dp))
                    Text(nom, color = C.texte, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Text(String.format(Locale.FRANCE, "%.2f $", c.last()), color = couleur(c.last() - 1), fontSize = 13.sp)
                }
            }
        }

        Etiquette("Stratégies : réglées sur le passé, jugées sur l'inconnu")
        r.resultats.forEach { CarteStrategie(it, r.seuil, ref.sharpe) }

        Etiquette("Prédire la direction à la prochaine bougie")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat("Précision", pct1(r.precisionDirection), Modifier.weight(1f))
            Stat("Pari fixe", pct1(r.baseDirection), Modifier.weight(1f))
            Stat("Écart", String.format(Locale.FRANCE, "%+.1f σ", r.zDirection), Modifier.weight(1f))
        }
        Text("En suivant le modèle à chaque bougie, frais compris : ${pct(r.gainDirection)}. " +
            if (r.zDirection > 2) "Écart significatif : à creuser." else "Écart non significatif (il faudrait plus de +2 σ).",
            color = C.doux, fontSize = 13.sp)

        Etiquette("Prévoir l'agitation du marché")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat("Par bougie", "±${String.format(Locale.FRANCE, "%.2f", r.sigma * 100)} %", Modifier.weight(1f))
            Stat("±1σ vérifié", pct1(r.dans1), Modifier.weight(1f))
            Stat("±2σ vérifié", pct1(r.dans2), Modifier.weight(1f))
        }
        Text("Fourchette probable à la prochaine bougie : ${prix(r.dernierPrix * (1 - r.sigma))} – ${prix(r.dernierPrix * (1 + r.sigma))}. " +
            "Attendu ≈ 68 % et 95 %. Lien volatilité prévue / réelle : ${String.format(Locale.FRANCE, "%+.2f", r.corVolatilite)} ; " +
            "lien mouvement précédent / suivant : ${String.format(Locale.FRANCE, "%+.2f", r.corDirection)}. L'agitation se prévoit, le sens presque pas.",
            color = C.doux, fontSize = 13.sp)

        Etiquette("Ce que ça veut dire pour tes parties")
        Carte {
            val allerRetour = 2 * (fr.joelbroutin.arene.data.COUT_ORDRE) * 100
            listOf(
                "Un aller-retour coûte ≈ ${String.format(Locale.FRANCE, "%.2f", allerRetour)} % en frais et glissement, " +
                    "contre ±${String.format(Locale.FRANCE, "%.2f", r.sigma * 100)} % de mouvement typique par bougie : trader souvent part perdant.",
                "Place tes stops au-delà du bruit : au moins 1,5 fois l'agitation prévue sur ta durée de détention.",
                "Si aucune stratégie ne bat le hasard, la plus dure à battre reste souvent « acheter et ne rien faire ».",
            ).forEach { Text("•  $it", color = C.texte, fontSize = 14.sp) }
        }
    }
}

@Composable
private fun CarteStrategie(r: ResultatStrategie, seuil: Double, sharpeRef: Double) {
    val t = r.test
    Carte {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(r.strategie.titre, color = C.texte, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            when {
                r.p == null -> Text("référence", color = C.or, fontSize = 13.sp)
                r.p < seuil && t.sharpe > sharpeRef -> Text("au-delà du hasard", color = C.vert, fontSize = 13.sp)
                else -> Text("hasard ? p = ${String.format(Locale.FRANCE, "%.2f", r.p)}", color = C.doux, fontSize = 13.sp)
            }
        }
        Text(r.strategie.desc, color = C.doux, fontSize = 12.sp)
        if (r.params.isNotEmpty()) Text("Réglage retenu : " + r.params.entries.joinToString { (k, v) ->
            "$k ${if (v % 1.0 == 0.0) v.toInt().toString() else v.toString()}"
        }, color = C.doux, fontSize = 12.sp)
        Row(Modifier.padding(top = 4.dp)) {
            Mini("Gain test", pct(t.total), couleur(t.total), Modifier.weight(1f))
            Mini("Pire chute", pct(t.chuteMax), C.texte, Modifier.weight(1f))
            Mini("Trades", "${t.trades}", C.texte, Modifier.weight(1f))
            Mini("Sharpe", String.format(Locale.FRANCE, "%.2f → %.2f", r.sharpeEntrainement, t.sharpe), C.texte, Modifier.weight(1.3f))
        }
    }
}

@Composable
private fun Mini(titre: String, valeur: String, coul: Color, modifier: Modifier) {
    Column(modifier) {
        Text(titre, color = C.doux, fontSize = 11.sp)
        Text(valeur, color = coul, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

/** Courbes de capital en échelle logarithmique, la première (référence) plus épaisse. */
@Composable
private fun Courbes(series: List<List<Double>>, modifier: Modifier) {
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
            val pas = maxOf(1, s.size / 400)
            val chemin = Path()
            var i = 0
            while (i < s.size) {
                val x = size.width * i / (s.size - 1)
                if (i == 0) chemin.moveTo(x, y(s[i])) else chemin.lineTo(x, y(s[i]))
                i += pas
            }
            chemin.lineTo(size.width, y(s.last()))
            drawPath(chemin, COULEURS_LABO[k % COULEURS_LABO.size], style = Stroke(if (k == 0) 4f else 2.5f))
        }
    }
}
