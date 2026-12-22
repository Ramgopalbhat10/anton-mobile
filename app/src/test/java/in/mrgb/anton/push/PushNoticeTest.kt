package `in`.mrgb.anton.push

import `in`.mrgb.anton.data.TaskAttachmentServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test

class PushNoticeTest {
    @Test fun aNoticeNamesItsTask() {
        fun task(url: String) = PushNotice(url = url).taskId
        assertEquals("abc-1", task("/agents/abc-1"))
        assertEquals("t_2", task("/projects/s1/threads/t_2"))
        assertNull(task("/"))
        assertNull(task("https://evil.example/agents/abc"))
        assertNull(PushNotice.of("not json".toByteArray()))
    }

    @Test fun registeringSendsTheKeysAndRemovingNamesTheEndpointsHash() = runBlocking {
        TaskAttachmentServer().use { server ->
            val keys = WebPushKeys.generate()
            server.api.addPushDevice("https://ntfy.sh/up1", keys, "Pixel", null)
            server.api.removePushDevice("https://ntfy.sh/up1")
            val (add, remove) = server.requests.toList()
            val body = Json.parseToJsonElement(add.body.readUtf8()).jsonObject
            assertEquals(setOf("endpoint", "keys", "name"), body.keys)
            assertEquals(keys.p256dh, body["keys"]!!.jsonObject["p256dh"]!!.jsonPrimitive.content)
            assertEquals("DELETE", remove.method)
            val hash = java.security.MessageDigest.getInstance("SHA-256").digest("https://ntfy.sh/up1".toByteArray())
            assertEquals("/api/push/devices/" + java.util.Base64.getUrlEncoder().encodeToString(hash).take(16), remove.path)
        }
    }
}
