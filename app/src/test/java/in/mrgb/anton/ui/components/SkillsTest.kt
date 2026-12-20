package `in`.mrgb.anton.ui.components

import `in`.mrgb.anton.data.api.SkillRowDto
import `in`.mrgb.anton.data.api.TaskSkillDto
import org.junit.Assert.assertEquals
import org.junit.Test

class SkillsTest {
    @Test fun creditReadsAsTheWebWritesIt() {
        assertEquals(listOf("0", "<0.01", "0.15", "0.6", "2.4"), listOf(0.0, 0.004, 0.15, 0.6, 2.44).map(::creditText))
        assertEquals("0.15 of 1 PR", mergedText(SkillRowDto(skill = "a", credit = 0.15, mergedShaped = 1)))
        assertEquals("2.4 of 3 PRs", mergedText(SkillRowDto(skill = "b", credit = 2.44, mergedShaped = 3)))
    }

    @Test fun aChipSaysHowTheSkillCameInAndWhatItWroteOnceMerged() {
        assertEquals("tdd · asked · 60%", skillChipLabel(TaskSkillDto("tdd", named = true, activated = true, trigger = "user_named", mergedShare = 0.6)))
        assertEquals("pdf", skillChipLabel(TaskSkillDto("pdf", activated = true, trigger = "agent_chose")))
        assertEquals("xlsx · not used", skillChipLabel(TaskSkillDto("xlsx", named = true, mergedShare = 0.0)))
    }
}
