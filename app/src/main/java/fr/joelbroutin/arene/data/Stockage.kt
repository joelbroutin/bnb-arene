package fr.joelbroutin.arene.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Tout reste sur le téléphone. */
class Stockage(ctx: Context) {
    private val sp = ctx.getSharedPreferences("arene", Context.MODE_PRIVATE)

    fun chargerPartie(): Partie? =
        sp.getString("partie", null)?.let { runCatching { partieDe(JSONObject(it)) }.getOrNull() }

    fun sauverPartie(p: Partie?) {
        sp.edit().apply {
            if (p == null) remove("partie") else putString("partie", jsonPartie(p).toString())
        }.apply()
    }

    fun chargerHistorique(): List<Resume> = runCatching {
        val a = JSONArray(sp.getString("historique", "[]"))
        (0 until a.length()).map { resumeDe(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    fun sauverHistorique(l: List<Resume>) {
        val a = JSONArray()
        l.forEach { a.put(jsonResume(it)) }
        sp.edit().putString("historique", a.toString()).apply()
    }

    var capitalChoisi: Int
        get() = sp.getInt("capital", 1)
        set(v) = sp.edit().putInt("capital", v).apply()

    var dureeChoisie: Int
        get() = sp.getInt("duree", 2)
        set(v) = sp.edit().putInt("duree", v).apply()

    private fun jsonPartie(p: Partie) = JSONObject().apply {
        put("id", p.id); put("debut", p.debut); put("fin", p.fin); put("capital", p.capital)
        put("prixDepart", p.prixDepart); put("usdt", p.usdt); put("bnb", p.bnb); put("coutBnb", p.coutBnb)
        put("fraisTotal", p.fraisTotal); put("sommet", p.sommet); put("chuteMax", p.chuteMax)
        put("verifieJusqu", p.verifieJusqu); put("terminee", p.terminee); put("prixFinal", p.prixFinal)
        put("robots", JSONObject(p.robots))
        put("ordres", JSONArray().apply {
            p.ordres.forEach {
                put(JSONObject().put("id", it.id).put("type", it.type.name).put("prix", it.prix)
                    .put("quantite", it.quantite).put("cree", it.cree))
            }
        })
        put("transactions", JSONArray().apply {
            p.transactions.forEach {
                put(JSONObject().put("t", it.t).put("achat", it.achat).put("prix", it.prix)
                    .put("quantite", it.quantite).put("frais", it.fraisUsdt).put("origine", it.origine))
            }
        })
    }

    private fun partieDe(o: JSONObject): Partie {
        val ord = o.getJSONArray("ordres")
        val tr = o.getJSONArray("transactions")
        return Partie(
            id = o.getLong("id"), debut = o.getLong("debut"), fin = o.getLong("fin"),
            capital = o.getDouble("capital"), prixDepart = o.getDouble("prixDepart"),
            usdt = o.getDouble("usdt"), bnb = o.getDouble("bnb"), coutBnb = o.getDouble("coutBnb"),
            fraisTotal = o.getDouble("fraisTotal"), sommet = o.getDouble("sommet"), chuteMax = o.getDouble("chuteMax"),
            verifieJusqu = o.getLong("verifieJusqu"), terminee = o.getBoolean("terminee"),
            prixFinal = o.getDouble("prixFinal"),
            robots = carte(o.optJSONObject("robots")),
            ordres = (0 until ord.length()).map {
                val x = ord.getJSONObject(it)
                Ordre(x.getLong("id"), TypeOrdre.valueOf(x.getString("type")), x.getDouble("prix"),
                    x.getDouble("quantite"), x.getLong("cree"))
            },
            transactions = (0 until tr.length()).map {
                val x = tr.getJSONObject(it)
                Transaction(x.getLong("t"), x.getBoolean("achat"), x.getDouble("prix"), x.getDouble("quantite"),
                    x.getDouble("frais"), x.getString("origine"))
            },
        )
    }

    private fun jsonResume(r: Resume) = JSONObject().apply {
        put("id", r.id); put("debut", r.debut); put("fin", r.fin); put("capital", r.capital)
        put("valeur", r.valeur); put("garde", r.garde); put("trades", r.trades); put("frais", r.frais)
        put("chuteMax", r.chuteMax); put("prixDepart", r.prixDepart); put("prixFinal", r.prixFinal)
        put("robots", JSONObject(r.robots))
    }

    private fun resumeDe(o: JSONObject) = Resume(
        o.getLong("id"), o.getLong("debut"), o.getLong("fin"), o.getDouble("capital"), o.getDouble("valeur"),
        o.getDouble("garde"), o.getInt("trades"), o.getDouble("frais"), o.getDouble("chuteMax"),
        o.getDouble("prixDepart"), o.getDouble("prixFinal"), carte(o.optJSONObject("robots")),
    )

    private fun carte(o: JSONObject?): Map<String, Double> =
        o?.keys()?.asSequence()?.associateWith { o.getDouble(it) } ?: emptyMap()

    /** Réglages des robots trouvés par le Labo (clé de stratégie → paramètres). */
    var reglagesRobots: Map<String, Map<String, Double>>
        get() = runCatching {
            val o = JSONObject(sp.getString("reglages_robots", "{}") ?: "{}")
            o.keys().asSequence().associateWith { carte(o.getJSONObject(it)) }
        }.getOrDefault(emptyMap())
        set(v) {
            val o = JSONObject()
            v.forEach { (k, p) -> o.put(k, JSONObject(p)) }
            sp.edit().putString("reglages_robots", o.toString()).apply()
        }

    var dateReglagesRobots: Long
        get() = sp.getLong("date_reglages_robots", 0L)
        set(v) = sp.edit().putLong("date_reglages_robots", v).apply()

    /** La règle construite dans l'Atelier, et si elle joue dans les parties. */
    var regle: Regle
        get() = Regle.de(sp.getString("regle", null)) ?: Regle()
        set(v) { sp.edit().putString("regle", v.json()).apply() }
    var regleEnJeu: Boolean
        get() = sp.getBoolean("regle_en_jeu", false)
        set(v) { sp.edit().putBoolean("regle_en_jeu", v).apply() }

    // Alertes de la règle (appli fermée)
    var alerteActive: Boolean
        get() = sp.getBoolean("alerte_active", false)
        set(v) { sp.edit().putBoolean("alerte_active", v).apply() }
    var alerteIntervalle: String
        get() = sp.getString("alerte_intervalle", "4h") ?: "4h"
        set(v) { sp.edit().putString("alerte_intervalle", v).apply() }
    /** -1 = pas encore vérifié, 0 = dehors, 1 = investi. */
    var alerteEtat: Int
        get() = sp.getInt("alerte_etat", -1)
        set(v) { sp.edit().putInt("alerte_etat", v).apply() }
    var alerteMaj: Long
        get() = sp.getLong("alerte_maj", 0L)
        set(v) { sp.edit().putLong("alerte_maj", v).apply() }
    var alertePrix: Double
        get() = sp.getString("alerte_prix", "0")?.toDoubleOrNull() ?: 0.0
        set(v) { sp.edit().putString("alerte_prix", v.toString()).apply() }
}
