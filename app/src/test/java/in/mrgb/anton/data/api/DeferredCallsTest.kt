package `in`.mrgb.anton.data.api

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class DeferredCallsTest {
    private fun part(tool: String, input: String) = Transcript.conversationOf(
        Json.parseToJsonElement(
            """{"messages":[{"id":"m","role":"assistant","parts":[{"type":"dynamic-tool","toolName":"$tool","toolCallId":"c","state":"output-available","input":$input,"output":{"path":"../outputs/shot.png"}}]}]}""",
        ),
    ).messages.single().parts.single()

    @Test fun `call_tool reads as the call it made`() {
        val p = part("call_tool", """{"name":"screenshot","arguments":{"url":"http://localhost:3000"}}""")
        assertEquals("screenshot", p.name)
        assertEquals("http://localhost:3000", p.input.field("url"))
        assertEquals(listOf("shot.png"), Outputs.ofReply(listOf(p)))
    }

    @Test fun `a call_tool without a name stays itself`() {
        assertEquals("call_tool", part("call_tool", "{}").name)
    }

    @Test fun `other tools keep their own input`() {
        val p = part("bash", """{"name":"x","command":"ls"}""")
        assertEquals("bash", p.name)
        assertEquals("ls", p.input.field("command"))
    }
}
