package `in`.mrgb.anton.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import `in`.mrgb.anton.data.api.ServerConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.store by preferencesDataStore(name = "anton")

/**
 * Server connection + notification defaults. The Cloudflare Access service-token
 * pair lives here; DataStore keeps it out of backups' plain files. (If the device
 * is lost, rotate the token in the Zero Trust dashboard.)
 */
class SettingsStore(private val context: Context) {

    private object K {
        val BASE_URL = stringPreferencesKey("base_url")
        val CF_ID = stringPreferencesKey("cf_client_id")
        val CF_SECRET = stringPreferencesKey("cf_client_secret")
        val DEFAULT_MODEL = stringPreferencesKey("default_model")
        val PLAN_FIRST = booleanPreferencesKey("plan_first")
    }

    val config: Flow<ServerConfig> = context.store.data.map {
        ServerConfig(
            baseUrl = it[K.BASE_URL] ?: "https://code.mrgb.in",
            cfClientId = it[K.CF_ID] ?: "",
            cfClientSecret = it[K.CF_SECRET] ?: "",
        )
    }

    val defaultModel: Flow<String?> = context.store.data.map { it[K.DEFAULT_MODEL] }
    val planFirst: Flow<Boolean> = context.store.data.map { it[K.PLAN_FIRST] ?: true }

    suspend fun setServer(url: String, cfId: String, cfSecret: String) {
        context.store.edit {
            it[K.BASE_URL] = url
            it[K.CF_ID] = cfId
            it[K.CF_SECRET] = cfSecret
        }
    }

    suspend fun setDefaultModel(v: String) = context.store.edit { it[K.DEFAULT_MODEL] = v }
    suspend fun setPlanFirst(v: Boolean) = context.store.edit { it[K.PLAN_FIRST] = v }
}
