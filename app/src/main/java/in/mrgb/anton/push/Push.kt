package `in`.mrgb.anton.push

import android.app.BroadcastOptions
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import `in`.mrgb.anton.data.api.AntonApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/** Where notifications stand on this phone. */
enum class PushState { Off, Connecting, On, Failed }

/**
 * Notifications through UnifiedPush (spec AND_3.1.0), spoken directly instead of through its library: the phone's
 * distributor app (such as ntfy) hands out an endpoint, Anton's server sends sealed notices to it as it does to a
 * browser, and the distributor passes them to [PushReceiver].
 */
class Push(private val context: Context, private val api: AntonApi) {
    private val prefs = context.getSharedPreferences("push", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private val _state = MutableStateFlow(
        when {
            token == null -> PushState.Off
            prefs.getString(ENDPOINT, null) != null -> PushState.On
            else -> PushState.Connecting
        },
    )
    val state = _state.asStateFlow()

    private val token: String? get() = prefs.getString(TOKEN, null)
    private val distributor: String? get() = prefs.getString(DISTRIBUTOR, null)

    /** A distributor's messages carry the token only it and this app know. */
    fun knows(given: String?): Boolean = given != null && given == token

    /** Registers with [from], the distributor you chose; its endpoint arrives in [onEndpoint]. */
    suspend fun turnOn(from: String) {
        val vapid = api.push().publicKey
        if (vapid.isBlank()) { _state.value = PushState.Failed; return }
        prefs.edit().putString(DISTRIBUTOR, from).putString(TOKEN, token ?: UUID.randomUUID().toString())
            .putString(KEYS, keys().save()).putString(VAPID, vapid).apply()
        if (_state.value != PushState.On) _state.value = PushState.Connecting
        register()
    }

    /** Asked again at each start with the same token, so an endpoint that changed meanwhile arrives. */
    fun resume() { if (token != null) register() }

    private fun register() = send(Intent("org.unifiedpush.android.distributor.REGISTER").putExtra("message", "Anton").putExtra("vapid", prefs.getString(VAPID, null)))

    suspend fun turnOff() {
        val endpoint = prefs.getString(ENDPOINT, null)
        send(Intent("org.unifiedpush.android.distributor.UNREGISTER"))
        prefs.edit().clear().apply()
        _state.value = PushState.Off
        endpoint?.let { runCatching { api.removePushDevice(it) } }
    }

    suspend fun onEndpoint(endpoint: String) = lock.withLock {
        val old = prefs.getString(ENDPOINT, null)
        try {
            api.addPushDevice(endpoint, keys(), "${Build.MANUFACTURER} ${Build.MODEL}".trim(), old.takeIf { it != endpoint })
            prefs.edit().putString(ENDPOINT, endpoint).apply()
            _state.value = PushState.On
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.value = PushState.Failed
        }
    }

    suspend fun sendTest() { api.testPush(prefs.getString(ENDPOINT, null) ?: error("Not registered")) }

    fun onFailed() { _state.value = PushState.Failed }

    /** The distributor dropped us: the server's copy of the endpoint is dead too. */
    suspend fun onUnregistered() {
        val endpoint = prefs.getString(ENDPOINT, null)
        prefs.edit().clear().apply()
        _state.value = PushState.Off
        endpoint?.let { runCatching { api.removePushDevice(it) } }
    }

    fun open(message: ByteArray): ByteArray? = prefs.getString(KEYS, null)?.let { WebPushKeys.load(it) }?.open(message)

    fun ack(id: String) = send(Intent("org.unifiedpush.android.distributor.MESSAGE_ACK").putExtra("id", id))

    private fun keys(): WebPushKeys = prefs.getString(KEYS, null)?.let { WebPushKeys.load(it) }
        ?: WebPushKeys.generate().also { prefs.edit().putString(KEYS, it.save()).apply() }

    private fun send(intent: Intent) {
        intent.setPackage(distributor ?: return).putExtra("token", token ?: return)
        // The distributor learns who asks from the system: a shared identity from Android 14, a pending intent before.
        if (Build.VERSION.SDK_INT >= 34) {
            context.sendBroadcast(intent, null, BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle())
        } else {
            val dummy = Intent().setPackage("org.unifiedpush.dummy_app")
            context.sendBroadcast(intent.putExtra("pi", PendingIntent.getBroadcast(context, 0, dummy, PendingIntent.FLAG_IMMUTABLE)))
        }
    }

    private companion object {
        const val TOKEN = "token"; const val DISTRIBUTOR = "distributor"; const val ENDPOINT = "endpoint"
        const val KEYS = "keys"; const val VAPID = "vapid"
    }
}
