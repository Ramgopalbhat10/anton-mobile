package `in`.mrgb.anton.push

import org.junit.Assert.*
import org.junit.Test
import java.util.Base64

class WebPushTest {
    /** The worked example in RFC 8291, section 5. */
    private val keys = WebPushKeys.load("q1dXpw3UpT5VOmu_cf_v6ih07Aems3njxI-JWgLcM94.BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4.BTBZMqHH6r4Tts7J_aSIgg")!!
    private val message = Base64.getUrlDecoder().decode("DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A_yl95bQpu6cVPTpK4Mqgkf1CXztLVBSt2Ks3oZwbuwXPXLWyouBWLVWGNWQexSgSxsj_Qulcy4a-fN")

    @Test fun opensTheRfcExample() = assertEquals("When I grow up, I want to be a watermelon", keys.open(message)?.decodeToString())

    @Test fun refusesATamperedOrForeignMessage() {
        assertNull(keys.open(message.copyOf().also { it[it.lastIndex] = (it.last() + 1).toByte() }))
        assertNull(WebPushKeys.generate().open(message))
        assertNull(keys.open(ByteArray(3)))
    }

    @Test fun keysSurviveSavingAndHaveTheirWireSizes() {
        val made = WebPushKeys.generate()
        val back = WebPushKeys.load(made.save())!!
        assertEquals(made.p256dh, back.p256dh)
        assertEquals(87, made.p256dh.length)
        assertEquals(22, made.authSecret.length)
    }
}
