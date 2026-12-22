package `in`.mrgb.anton.data.api

import org.junit.Assert.assertEquals
import org.junit.Test

class ModelsResponseTest {
    private val all = listOf(ModelDto("a/off"), ModelDto("a/on"), ModelDto("a/on[1m]", variant = ModelVariantDto(of = "a/on", context = "1m")))

    @Test fun `only enabled base models and their variants are offered`() {
        val r = ModelsResponse(all, enabled = listOf("a/on")).marked()
        assertEquals(listOf(false, true, true), r.models.map { it.offered })
        assertEquals(listOf(true, true, true), ModelsResponse(all).marked().models.map { it.offered })
    }

    @Test fun `a new task starts on your choice, then the server default, then the first offered`() {
        val r = ModelsResponse(all, default = "a/on[1m]", enabled = listOf("a/on")).marked()
        assertEquals("a/on", r.startsOn("a/on"))
        assertEquals("a/on[1m]", r.startsOn("a/gone"))
        assertEquals("a/on", r.copy(default = null).startsOn(null))
    }
}
