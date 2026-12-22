package `in`.mrgb.anton.push

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.IBinder
import `in`.mrgb.anton.AntonApp
import `in`.mrgb.anton.MainActivity
import `in`.mrgb.anton.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What the server seals into a push (anton-v2 src/services/notify/push.ts `Notice`). */
@Serializable
data class PushNotice(val kind: String = "", val title: String = "", val body: String = "", val url: String = "", val tag: String = "") {
    /** The task a notice is about: `/agents/<id>` or `/projects/<space>/threads/<id>`. */
    val taskId: String? get() = Regex("^/(?:agents|projects/[^/]+/threads)/([\\w-]+)$").find(url)?.groupValues?.get(1)

    companion object {
        private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
        fun of(bytes: ByteArray): PushNotice? = runCatching { json.decodeFromString<PushNotice>(bytes.decodeToString()) }.getOrNull()
    }
}

/** The distributor's messages. Exported, as they come from another app; anything without our token is ignored. */
class PushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val push = (context.applicationContext as AntonApp).push
        if (!push.knows(intent.getStringExtra("token"))) return
        val id = intent.getStringExtra("id")
        val done = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    "org.unifiedpush.android.connector.NEW_ENDPOINT" ->
                        intent.getStringExtra("endpoint")?.takeIf { it.startsWith("https://") }?.let { push.onEndpoint(it) }
                    "org.unifiedpush.android.connector.MESSAGE" ->
                        intent.getByteArrayExtra("bytesMessage")?.let { push.open(it) }?.let { PushNotice.of(it) }?.let { show(context, it) }
                    "org.unifiedpush.android.connector.REGISTRATION_FAILED" -> push.onFailed()
                    "org.unifiedpush.android.connector.UNREGISTERED" -> push.onUnregistered()
                }
                id?.let { push.ack(it) }
            } finally {
                done.finish()
            }
        }
    }

    private fun show(context: Context, notice: PushNotice) {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = context.getSystemService(NotificationManager::class.java)
        val quiet = notice.kind == "finished"
        val channel = if (quiet) NotificationChannel("finished", "Finished", NotificationManager.IMPORTANCE_DEFAULT)
        else NotificationChannel("needs-you", "Needs you", NotificationManager.IMPORTANCE_HIGH)
        manager.createNotificationChannel(channel)
        val open = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        notice.taskId?.let { open.data = Uri.parse("anton://task/$it") }
        manager.notify(
            notice.tag.ifBlank { "anton" }, 1,
            Notification.Builder(context, channel.id)
                .setSmallIcon(R.drawable.ic_notice).setColor(0xFF6E72F7.toInt())
                .setContentTitle(notice.title.ifBlank { "Anton" }).setContentText(notice.body)
                .setStyle(Notification.BigTextStyle().bigText(notice.body)).setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(context, notice.tag.hashCode(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                .build(),
        )
    }
}

/** The spec has a distributor bind to this while it delivers, so Android lets the app run then. */
class PushRaiseService : Service() {
    override fun onBind(intent: Intent?): IBinder = Binder()
}
