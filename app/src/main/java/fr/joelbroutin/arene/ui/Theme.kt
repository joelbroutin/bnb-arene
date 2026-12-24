package fr.joelbroutin.arene.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object C {
    val fond = Color(0xFF0E1116)
    val carte = Color(0xFF171B22)
    val carte2 = Color(0xFF20252E)
    val trait = Color(0xFF2B313B)
    val texte = Color(0xFFEAECEF)
    val doux = Color(0xFF848E9C)
    val or = Color(0xFFF0B90B)
    val vert = Color(0xFF2EBD85)
    val rouge = Color(0xFFF6465D)
    val bleu = Color(0xFF4FA3FF)
}

fun couleur(x: Double) = if (x >= 0) C.vert else C.rouge

@Composable
fun AreneTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = C.or, onPrimary = Color.Black,
            background = C.fond, onBackground = C.texte,
            surface = C.carte, onSurface = C.texte,
            surfaceVariant = C.carte2, onSurfaceVariant = C.doux,
            surfaceContainer = C.carte, surfaceContainerLow = C.carte, surfaceContainerHigh = C.carte2,
            surfaceContainerHighest = C.carte2, secondaryContainer = C.carte2, onSecondaryContainer = C.texte,
            outline = C.trait, outlineVariant = C.trait,
        ),
        content = content,
    )
}

private val FR = Locale.FRANCE
fun usd(x: Double) = String.format(FR, "%,.2f $", x)
fun usdSigne(x: Double) = String.format(FR, "%+,.2f $", x)
fun prix(x: Double) = String.format(FR, "%,.2f", x)
fun pct(x: Double) = String.format(FR, "%+.2f %%", x * 100)
fun bnb(x: Double) = String.format(FR, "%.4f BNB", x)
fun heure(ms: Long): String = SimpleDateFormat("HH:mm:ss", FR).format(Date(ms))
fun jour(ms: Long): String = SimpleDateFormat("EEE d MMM · HH:mm", FR).format(Date(ms))

fun duree(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    return when {
        h > 0 -> "$h h ${"%02d".format(m)} min"
        m > 0 -> "$m min ${"%02d".format(s % 60)} s"
        else -> "${s % 60} s"
    }
}
