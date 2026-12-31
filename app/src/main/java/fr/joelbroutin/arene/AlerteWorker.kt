package fr.joelbroutin.arene

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import fr.joelbroutin.arene.data.Atelier
import fr.joelbroutin.arene.data.Binance
import fr.joelbroutin.arene.data.Stockage
import fr.joelbroutin.arene.data.dureeIntervalleLong
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Toutes les 15 minutes environ, rejoue la règle de l'Atelier sur les dernières bougies clôturées du BNB.
 * Si elle change d'avis (entrer / sortir), une notification prévient le joueur, appli fermée.
 */
class AlerteWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val stock = Stockage(applicationContext)
        if (!stock.alerteActive) return Result.success()
        val r = stock.regle
        val intervalle = stock.alerteIntervalle
        val besoin = maxOf(r.tendance, r.long, r.momentum, if (r.calme || r.tailleVol) 230 else 0, 30) + 60
        return try {
            val maintenant = System.currentTimeMillis()
            val b = Binance.bougies(intervalle, minOf(1000, besoin))
                .filter { it.t + dureeIntervalleLong(intervalle) <= maintenant } // bougies clôturées seulement
            if (b.size < besoin - 70) return Result.retry()
            val c = DoubleArray(b.size) { b[it].c }
            val dedans = Atelier.positions(c, r).last() > 0
            val avant = stock.alerteEtat
            val prix = c.last()
            stock.alerteEtat = if (dedans) 1 else 0
            stock.alerteMaj = maintenant
            stock.alertePrix = prix
            if (avant != -1 && avant != stock.alerteEtat) notifier(applicationContext, dedans, prix)
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val NOM = "alerte_regle"
        private const val CANAL = "alerte_regle"

        fun programmer(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<AlerteWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(NOM, ExistingPeriodicWorkPolicy.UPDATE, req)
        }

        fun annuler(ctx: Context) = WorkManager.getInstance(ctx).cancelUniqueWork(NOM)

        @SuppressLint("MissingPermission")
        private fun notifier(ctx: Context, dedans: Boolean, prix: Double) {
            if (Build.VERSION.SDK_INT >= 33 &&
                ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            nm.createNotificationChannel(NotificationChannel(CANAL, "Avis de ta règle", NotificationManager.IMPORTANCE_DEFAULT))
            val ouvrir = PendingIntent.getActivity(
                ctx, 2, Intent(ctx, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val p = String.format(Locale.FRANCE, "%,.2f $", prix)
            val n = NotificationCompat.Builder(ctx, CANAL)
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle(if (dedans) "🧪 Ta règle passe à l'achat" else "🧪 Ta règle sort du marché")
                .setContentText(if (dedans) "Toutes tes conditions sont réunies, BNB à $p. En démo seulement." else "Une condition est tombée (ou le stop), BNB à $p.")
                .setContentIntent(ouvrir)
                .setAutoCancel(true)
                .build()
            nm.notify(2, n)
        }
    }
}
