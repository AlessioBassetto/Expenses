package it.alessiobassetto.expenses.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import it.alessiobassetto.expenses.R

/** Canali e invio delle notifiche locali. Nessuna notifica passa da server: le crea il telefono. */
object Notifications {

    const val CHANNEL_DEADLINES = "deadlines"
    const val CHANNEL_SALARY = "salary"
    const val CHANNEL_BACKUP = "backup"
    const val CHANNEL_UPDATES = "updates"

    const val ID_DEADLINES = 1001
    const val ID_SALARY = 1002
    const val ID_BACKUP = 1003
    const val ID_UPDATE = 1004

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL_DEADLINES, "Scadenze", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Abbonamenti, rate e scadenze in arrivo o da pagare oggi"
                },
                NotificationChannel(CHANNEL_SALARY, "Stipendio", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Promemoria per inserire lo stipendio nel giorno di paga"
                },
                NotificationChannel(CHANNEL_BACKUP, "Backup", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Promemoria mensile per salvare un backup"
                },
                NotificationChannel(CHANNEL_UPDATES, "Aggiornamenti", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Nuova versione trovata dal controllo settimanale, se l'hai attivato"
                },
            ),
        )
    }

    fun canNotify(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /**
     * [lines] compaiono espanse; sullo schermo di blocco si vede solo [publicText], senza importi.
     */
    fun show(
        context: Context,
        id: Int,
        channel: String,
        title: String,
        text: String,
        lines: List<String>,
        publicText: String,
        target: Intent,
    ) {
        if (!canNotify(context)) return
        val pending = PendingIntent.getActivity(
            context,
            id,
            target,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val publicVersion = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_bell)
            .setContentTitle("Expenses")
            .setContentText(publicText)
            .build()
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_bell)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
        if (lines.size > 1) {
            builder.setStyle(NotificationCompat.InboxStyle().also { style -> lines.take(7).forEach(style::addLine) })
        } else {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(text))
        }
        try {
            NotificationManagerCompat.from(context).notify(id, builder.build())
        } catch (_: SecurityException) {
            // Permesso revocato tra il controllo e l'invio: la notifica salta, l'avviso resta nell'app.
        }
    }

    fun cancel(context: Context, id: Int) = NotificationManagerCompat.from(context).cancel(id)
}
