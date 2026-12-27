package com.iskcon.bbt

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.iskcon.bbt.ui.screens.live.request
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import kotlin.coroutines.resume

/**
 * Phone notifications through Firebase. The server sends them to the phones where a person is logged in.
 * While the app is closed Android shows them; while it is open [PushService] does.
 */
object Push {
    /** A notification was tapped: the screen to open and the message's id. Taken by LiveScreen once someone is logged in. */
    var opened by mutableStateOf<Pair<String, Int>?>(null)
    /** Goes up when a message arrives while the app is open, so the bell refreshes at once. */
    var arrived by mutableIntStateOf(0)

    fun prefs(context: Context) = context.getSharedPreferences("bbt_push", Context.MODE_PRIVATE)

    /** False in a build made without app/google-services.json (and in the test build). */
    private fun ready(context: Context) = FirebaseApp.getApps(context).isNotEmpty()

    fun createChannels(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannels(
            listOf(
                NotificationChannel("shifts", "Shifts and reminders", NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel("work", "Books, orders and approvals", NotificationManager.IMPORTANCE_HIGH)
            )
        )
    }

    fun allowed(context: Context): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled()

    /** Reads what a tapped notification asks for, once. */
    fun take(intent: Intent?) {
        val target = intent?.getStringExtra("target") ?: return
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) opened = target to (intent.getStringExtra("id")?.toIntOrNull() ?: 0)
        intent.removeExtra("target")
    }

    /** Tells the server that this login uses this phone (again after an app update, a new login or a new phone token). False: try again soon. */
    suspend fun register(context: Context, session: String): Boolean {
        if (!ready(context)) return true
        val token = FirebaseMessaging.getInstance().token.await() ?: return false
        send(context, session, token)
        return true
    }

    suspend fun send(context: Context, session: String, token: String) {
        val mark = (token + session).hashCode().toString() + "/" + BuildConfig.VERSION_CODE
        if (prefs(context).getString("sent", "") == mark) return
        request("/me/device", session, JSONObject().put("token", token))
        prefs(context).edit().putString("sent", mark).apply()
    }

    /** Nobody is logged in: this phone gives up its token, so it stays quiet even if the logout never reached the server. */
    suspend fun forget(context: Context) {
        if (!ready(context) || !prefs(context).contains("sent")) return
        NotificationManagerCompat.from(context).cancelAll()
        if (FirebaseMessaging.getInstance().deleteToken().done()) prefs(context).edit().remove("sent").apply()
    }

    private suspend fun <T> Task<T>.await(): T? = suspendCancellableCoroutine { c -> addOnCompleteListener { c.resume(if (it.isSuccessful) it.result else null) } }
    private suspend fun Task<Void>.done(): Boolean = suspendCancellableCoroutine { c -> addOnCompleteListener { c.resume(it.isSuccessful) } }
}

class PushService : FirebaseMessagingService() {
    /** Runs on a background thread. If the phone is offline now, the next app start sends the token. */
    override fun onNewToken(token: String) {
        Push.prefs(this).edit().putString("sent", "").apply()
        val session = getSharedPreferences("bbt_auth", MODE_PRIVATE).getString("token", "").orEmpty()
        if (session.isNotEmpty()) runCatching { runBlocking { Push.send(this@PushService, session, token) } }
    }

    /** Called only while the app is open on the screen. */
    override fun onMessageReceived(message: RemoteMessage) {
        Push.arrived++
        val n = message.notification ?: return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED && !Push.allowed(this)) return
        val id = message.data["id"].orEmpty()
        val open = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra("target", message.data["target"]).putExtra("id", id)
        val tap = PendingIntent.getActivity(this, id.hashCode(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        runCatching {
            @Suppress("MissingPermission")
            NotificationManagerCompat.from(this).notify(n.tag ?: "n$id", 0, NotificationCompat.Builder(this, n.channelId ?: "work")
                .setSmallIcon(R.drawable.ic_notification).setColor(ContextCompat.getColor(this, R.color.bbt_gold))
                .setContentTitle(n.title).setContentText(n.body).setStyle(NotificationCompat.BigTextStyle().bigText(n.body))
                .setPriority(NotificationCompat.PRIORITY_HIGH).setAutoCancel(true).setContentIntent(tap).build())
        }
    }
}
