package `in`.mrgb.anton.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SettingsImportTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun readsWhatDataStoreWrote() = runBlocking {
        val file = File(folder.root, "anton.preferences_pb")
        val secret = "s".repeat(300)
        PreferenceDataStoreFactory.create { file }.edit {
            it[stringPreferencesKey("base_url")] = "https://anton.example/é"
            it[stringPreferencesKey("cf_client_secret")] = secret
            it[stringPreferencesKey("cf_client_id")] = ""
            it[booleanPreferencesKey("plan_first")] = false
        }
        assertEquals(
            mapOf("base_url" to "https://anton.example/é", "cf_client_secret" to secret, "cf_client_id" to "", "plan_first" to false),
            dataStoreValues(file.readBytes()),
        )
    }
}
