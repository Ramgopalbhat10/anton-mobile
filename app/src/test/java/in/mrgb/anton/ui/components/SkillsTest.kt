package `in`.mrgb.anton.ui.components

import `in`.mrgb.anton.data.api.TaskSkillDto
import org.junit.Assert.assertEquals
import org.junit.Test

class SkillsTest {
    @Test fun creditReadsAsTheWebWritesIt() {
        assertEquals(listOf("0", "<0.1", "0.6", "2.4"), listOf(0.0, 0.01, 0.6, 2.44).map(::creditText))
    }

    @Test fun aChipSaysHowTheSkillCameInAndWhatItWroteOnceMerged() {
        assertEquals("tdd · asked · 60%", skillChipLabel(TaskSkillDto("tdd", named = true, activated = true, trigger = "user_named", mergedShare = 0.6)))
        assertEquals("pdf", skillChipLabel(TaskSkillDto("pdf", activated = true, trigger = "agent_chose")))
        assertEquals("xlsx · not used", skillChipLabel(TaskSkillDto("xlsx", named = true, mergedShare = 0.0)))
    }
}
