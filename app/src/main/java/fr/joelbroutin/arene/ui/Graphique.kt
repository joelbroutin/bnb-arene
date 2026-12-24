package fr.joelbroutin.arene.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.joelbroutin.arene.data.Bougie
import fr.joelbroutin.arene.data.Ordre
import fr.joelbroutin.arene.data.Transaction
import fr.joelbroutin.arene.data.TypeOrdre
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Graphique en bougies avec, par-dessus : le prix actuel, ton prix moyen d'achat,
 * tes ordres en attente et tes achats/ventes passés.
 */
@Composable
fun Graphique(
    bougies: List<Bougie>,
    msBougie: Long,
    prixActuel: Double?,
    prixMoyen: Double,
    ordres: List<Ordre>,
    transactions: List<Transaction>,
    modifier: Modifier = Modifier,
    sigmaHeure: Double? = null,
) {
    val peinture = remember { android.graphics.Paint().apply { isAntiAlias = true } }
    Canvas(modifier) {
        peinture.textSize = 10.sp.toPx()
        if (bougies.size < 2) {
            peinture.color = C.doux.toArgb()
            drawContext.canvas.nativeCanvas.drawText("Chargement du graphique…", 16.dp.toPx(), size.height / 2, peinture)
            return@Canvas
        }
        val vis = bougies.takeLast(70)
        val ref = prixActuel ?: vis.last().c
        var lo = vis.minOf { it.l }
        var hi = vis.maxOf { it.h }
        // On inclut les lignes proches (prix moyen, ordres) sans écraser le graphique
        (ordres.map { it.prix } + listOf(prixMoyen)).filter { it > 0 && abs(it / ref - 1) < 0.06 }.forEach {
            lo = min(lo, it); hi = max(hi, it)
        }
        // Zone normale : là où le prix reste 2 fois sur 3 dans l'heure qui vient
        val zone = if (sigmaHeure != null && sigmaHeure > 0 && prixActuel != null)
            Pair(prixActuel * (1 - sigmaHeure), prixActuel * (1 + sigmaHeure)) else null
        zone?.let { lo = min(lo, it.first); hi = max(hi, it.second) }
        val marge = (hi - lo).coerceAtLeast(ref * 0.001) * 0.08
        lo -= marge; hi += marge
        val axe = 54.dp.toPx()
        val W = size.width - axe
        val H = size.height
        fun y(v: Double) = (H * (1 - (v - lo) / (hi - lo))).toFloat()
        val pas = W / vis.size
        val nat = drawContext.canvas.nativeCanvas

        // Grille
        peinture.color = C.doux.toArgb()
        for (k in 0..4) {
            val v = lo + (hi - lo) * (k + 0.5) / 5
            val yy = y(v)
            drawLine(C.trait, Offset(0f, yy), Offset(W, yy), 1f)
            nat.drawText(prix(v), W + 6.dp.toPx(), yy + 4.dp.toPx(), peinture)
        }

        zone?.let { (bas, haut) ->
            drawRect(C.bleu.copy(alpha = 0.10f), Offset(0f, y(haut)), Size(W, y(bas) - y(haut)))
            peinture.color = C.bleu.copy(alpha = 0.8f).toArgb()
            nat.drawText("zone normale (1 h)", W - 110.dp.toPx(), y(haut) + 12.dp.toPx(), peinture)
        }

        // Bougies
        vis.forEachIndexed { i, b ->
            val x = pas * i + pas / 2
            val coul = if (b.c >= b.o) C.vert else C.rouge
            drawLine(coul, Offset(x, y(b.h)), Offset(x, y(b.l)), 1.2f)
            val haut = y(max(b.o, b.c))
            val bas = y(min(b.o, b.c))
            drawRect(coul, Offset(x - pas * 0.36f, haut), Size(pas * 0.72f, max(bas - haut, 1.5f)))
        }

        val tirets = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
        fun ligne(v: Double, coul: Color, texte: String) {
            if (v < lo || v > hi) return
            val yy = y(v)
            drawLine(coul, Offset(0f, yy), Offset(W, yy), 2f, pathEffect = tirets)
            peinture.color = coul.toArgb()
            nat.drawText(texte, 4.dp.toPx(), yy - 4.dp.toPx(), peinture)
        }
        if (prixMoyen > 0) ligne(prixMoyen, C.or, "ton prix moyen ${prix(prixMoyen)}")
        ordres.forEach { o ->
            when (o.type) {
                TypeOrdre.ACHAT_LIMITE -> ligne(o.prix, C.bleu, "achat limite ${prix(o.prix)}")
                TypeOrdre.VENTE_LIMITE -> ligne(o.prix, C.vert, "vente limite ${prix(o.prix)}")
                TypeOrdre.STOP_LOSS -> ligne(o.prix, C.rouge, "stop ${prix(o.prix)}")
            }
        }

        // Tes trades
        val t0 = vis.first().t
        val t1 = vis.last().t + msBougie
        transactions.filter { it.t in t0 until t1 }.forEach { tr ->
            val i = ((tr.t - t0) / msBougie).toInt()
            val x = pas * i + pas / 2
            fleche(x, y(tr.prix), tr.achat, 7.dp.toPx())
        }

        // Prix actuel
        prixActuel?.let { p ->
            if (p in lo..hi) {
                val yy = y(p)
                drawLine(C.texte.copy(alpha = 0.6f), Offset(0f, yy), Offset(W, yy), 1f, pathEffect = tirets)
                drawRect(C.texte, Offset(W + 2.dp.toPx(), yy - 8.dp.toPx()), Size(axe - 2.dp.toPx(), 16.dp.toPx()))
                peinture.color = C.fond.toArgb()
                nat.drawText(prix(p), W + 6.dp.toPx(), yy + 4.dp.toPx(), peinture)
            }
        }
    }
}

private fun DrawScope.fleche(x: Float, y: Float, achat: Boolean, t: Float) {
    val p = Path()
    if (achat) {
        p.moveTo(x, y + 3f); p.lineTo(x - t, y + 3f + t * 1.4f); p.lineTo(x + t, y + 3f + t * 1.4f)
    } else {
        p.moveTo(x, y - 3f); p.lineTo(x - t, y - 3f - t * 1.4f); p.lineTo(x + t, y - 3f - t * 1.4f)
    }
    p.close()
    drawPath(p, if (achat) C.vert else C.rouge)
    drawPath(p, C.fond, style = androidx.compose.ui.graphics.drawscope.Stroke(2f))
}
