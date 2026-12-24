package fr.joelbroutin.arene

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat

/** Prévient quand la partie de 24 h est terminée, même si l'appli est fermée. */
class FinPartieReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = notifier(context)

    companion object {
        private const val CANAL = "fin_partie"

        private fun intention(ctx: Context) = PendingIntent.getBroadcast(
            ctx, 1, Intent(ctx, FinPartieReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        fun programmer(ctx: Context, quand: Long) {
            ctx.getSystemService(AlarmManager::class.java)?.set(AlarmManager.RTC_WAKEUP, quand, intention(ctx))
        }

        fun annuler(ctx: Context) {
            ctx.getSystemService(AlarmManager::class.java)?.cancel(intention(ctx))
        }

        @SuppressLint("MissingPermission")
        fun notifier(ctx: Context) {
            if (Build.VERSION.SDK_INT >= 33 &&
                ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            nm.createNotificationChannel(
                NotificationChannel(CANAL, "Fin de partie", NotificationManager.IMPORTANCE_DEFAULT)
            )
            val ouvrir = PendingIntent.getActivity(
                ctx, 0, Intent(ctx, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val n = NotificationCompat.Builder(ctx, CANAL)
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle("Ta partie BNB est terminée")
                .setContentText("Ouvre l'appli pour voir si tu as battu le marché.")
                .setContentIntent(ouvrir)
                .setAutoCancel(true)
                .build()
            nm.notify(1, n)
        }
    }
}
