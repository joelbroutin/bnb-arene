package fr.joelbroutin.arene.data

import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.ln
import kotlin.math.sqrt

data class Bougie(val t: Long, val o: Double, val h: Double, val l: Double, val c: Double)

/** Meilleur prix acheteur (bid), meilleur prix vendeur (ask) et dernier échange. */
data class Cotation(val bid: Double, val ask: Double, val dernier: Double, val t: Long)

fun dureeIntervalleLong(i: String): Long = if (i == "1d") 86_400_000L else dureeIntervalle(i)

fun dureeIntervalle(i: String): Long = when (i) {
    "1m" -> 60_000L
    "5m" -> 300_000L
    "15m" -> 900_000L
    "1h" -> 3_600_000L
    "4h" -> 14_400_000L
    else -> 60_000L
}

/** Données publiques de Binance : aucune clé, aucun compte. */
object Binance {
    const val SYMBOLE = "BNBUSDT"
    private val REST = listOf("https://api.binance.com", "https://data-api.binance.vision")
    private val WS = listOf("wss://stream.binance.com:9443", "wss://data-stream.binance.vision")

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    @Volatile private var restIdx = 0

    private suspend fun get(chemin: String): String = withContext(Dispatchers.IO) {
        var erreur: Exception? = null
        for (k in REST.indices) {
            val i = (restIdx + k) % REST.size
            try {
                val req = Request.Builder().url(REST[i] + chemin).build()
                client.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    restIdx = i
                    return@withContext r.body?.string() ?: ""
                }
            } catch (e: Exception) {
                erreur = e
            }
        }
        throw erreur ?: IOException("Réseau indisponible")
    }

    suspend fun bougies(intervalle: String, limite: Int = 120, debut: Long? = null, fin: Long? = null, symbole: String = SYMBOLE): List<Bougie> {
        val q = StringBuilder("/api/v3/klines?symbol=$symbole&interval=$intervalle&limit=$limite")
        if (debut != null) q.append("&startTime=").append(debut)
        if (fin != null) q.append("&endTime=").append(fin)
        val arr = JSONArray(get(q.toString()))
        return (0 until arr.length()).map { i ->
            val k = arr.getJSONArray(i)
            Bougie(
                k.getLong(0), k.getString(1).toDouble(), k.getString(2).toDouble(),
                k.getString(3).toDouble(), k.getString(4).toDouble()
            )
        }
    }

    /** Toutes les bougies d'une minute entre deux instants (pour rattraper le temps passé appli fermée). */
    suspend fun minutesEntre(debut: Long, fin: Long): List<Bougie> {
        val out = mutableListOf<Bougie>()
        var curseur = debut
        while (curseur < fin) {
            val lot = bougies("1m", 1000, curseur, fin)
            if (lot.isEmpty()) break
            out += lot
            curseur = lot.last().t + 60_000
            if (lot.size < 1000) break
        }
        return out
    }

    /** Historique complet depuis une date, par paquets de 1 000 bougies. */
    suspend fun historique(intervalle: String, depuis: Long, symbole: String = SYMBOLE, progression: (Int) -> Unit = {}): List<Bougie> {
        val out = mutableListOf<Bougie>()
        var curseur = depuis
        val maintenant = System.currentTimeMillis()
        val pas = dureeIntervalleLong(intervalle)
        while (curseur < maintenant) {
            val lot = bougies(intervalle, 1000, curseur, symbole = symbole)
            if (lot.isEmpty()) break
            out += lot.filter { it.t + pas <= maintenant } // bougies clôturées seulement
            curseur = lot.last().t + pas
            progression(out.size)
            if (lot.size < 1000) break
        }
        return out
    }

    suspend fun cotation(): Cotation {
        val o = JSONObject(get("/api/v3/ticker/bookTicker?symbol=$SYMBOLE"))
        val b = o.getString("bidPrice").toDouble()
        val a = o.getString("askPrice").toDouble()
        return Cotation(b, a, (a + b) / 2, System.currentTimeMillis())
    }

    suspend fun variation24h(): Double =
        JSONObject(get("/api/v3/ticker/24hr?symbol=$SYMBOLE")).getString("priceChangePercent").toDouble() / 100

    /** Mouvement typique attendu sur 24 h (volatilité EWMA sur les bougies horaires). */
    suspend fun volatilite24h(): Double {
        val c = bougies("1h", 300).map { it.c }
        val r = (1 until c.size).map { ln(c[it] / c[it - 1]) }
        if (r.size < 40) return 0.0
        var v = r.take(30).map { it * it }.average()
        for (x in r) v = 0.94 * v + 0.06 * x * x
        return sqrt(v * 24)
    }

    private fun urlFlux(i: Int) = "${WS[i % WS.size]}/stream?streams=bnbusdt@bookTicker/bnbusdt@aggTrade"

    /** Flux temps réel : appelle [surCotation] à chaque mise à jour (depuis un thread réseau). */
    class Flux(
        private val surCotation: (Cotation) -> Unit,
        private val surEtat: (Boolean) -> Unit,
    ) {
        private var ws: WebSocket? = null
        private var essai = 0
        @Volatile private var actif = false
        @Volatile private var bid = 0.0
        @Volatile private var ask = 0.0
        @Volatile private var dernier = 0.0
        private val handler = Handler(Looper.getMainLooper())

        fun demarrer() {
            if (actif) return
            actif = true
            connecter()
        }

        fun arreter() {
            actif = false
            handler.removeCallbacksAndMessages(null)
            ws?.close(1000, null)
            ws = null
            surEtat(false)
        }

        private fun connecter() {
            if (!actif) return
            val req = Request.Builder().url(urlFlux(essai)).build()
            ws = client.newWebSocket(req, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    surEtat(true)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    try {
                        val o = JSONObject(text)
                        val d = o.getJSONObject("data")
                        if (o.optString("stream").endsWith("bookTicker")) {
                            bid = d.getString("b").toDouble()
                            ask = d.getString("a").toDouble()
                            if (dernier == 0.0) dernier = (bid + ask) / 2
                        } else {
                            dernier = d.getString("p").toDouble()
                        }
                        if (bid > 0 && ask > 0) surCotation(Cotation(bid, ask, dernier, System.currentTimeMillis()))
                    } catch (_: Exception) {
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (webSocket != ws) return
                    surEtat(false)
                    essai++
                    if (actif) handler.postDelayed({ connecter() }, 3000)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (webSocket == ws) surEtat(false)
                }
            })
        }
    }
}
