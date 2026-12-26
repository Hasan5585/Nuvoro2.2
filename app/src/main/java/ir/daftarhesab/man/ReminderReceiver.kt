package ir.daftarhesab.man

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!enabled(context)) return
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) { schedule(context); return }
        val limit = Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, 1) }.time
        val tomorrow = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(limit)
        fun isNear(date: String) = date.isNotBlank() && date.replace('/', '-') <= tomorrow
        val store = Store(context)
        val dues = store.dues().count { it.remaining > 0 && isNear(it.dueDate) }
        val checks = store.checks().count { it.status == "در انتظار" && isNear(it.dueDate) }
        store.close()
        if (dues + checks == 0) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel("dues", "یادآور سررسید", NotificationManager.IMPORTANCE_DEFAULT))
            Notification.Builder(context, "dues")
        } else @Suppress("DEPRECATION") Notification.Builder(context)
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        manager.notify(1, builder.setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("سررسیدهای امروز، فردا یا گذشته")
            .setContentText("بدهی و طلب: $dues — چک: $checks")
            .setContentIntent(open).setAutoCancel(true).build())
    }

    companion object {
        private fun prefs(context: Context) = context.getSharedPreferences("reminders", Context.MODE_PRIVATE)
        fun enabled(context: Context) = prefs(context).getBoolean("on", false)
        fun setEnabled(context: Context, on: Boolean) {
            prefs(context).edit().putBoolean("on", on).apply()
            if (on) schedule(context) else (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending(context))
        }
        private fun pending(context: Context) = PendingIntent.getBroadcast(context, 1,
            Intent(context, ReminderReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        fun schedule(context: Context) {
            val next = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 9); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
                if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_MONTH, 1)
            }
            (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager)
                .setInexactRepeating(AlarmManager.RTC_WAKEUP, next.timeInMillis, AlarmManager.INTERVAL_DAY, pending(context))
        }
    }
}
