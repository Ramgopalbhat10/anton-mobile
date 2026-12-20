package `in`.mrgb.anton.ui.components

import `in`.mrgb.anton.data.api.TaskSkillDto
import org.junit.Assert.assertEquals
import org.junit.Test

class SkillsTest {
    @Test fun mergedPullRequestsReadAsTheWebWritesThem() {
        assertEquals(listOf("1 merged PR", "3 merged PRs"), listOf(1, 3).map(::mergedPrsText))
    }

    @Test fun aChipSaysHowTheSkillCameIn() {
        assertEquals("tdd · asked", skillChipLabel(TaskSkillDto("tdd", named = true, activated = true, trigger = "user_named", mergedShare = 0.6)))
        assertEquals("pdf", skillChipLabel(TaskSkillDto("pdf", activated = true, trigger = "agent_chose")))
        assertEquals("xlsx · not used", skillChipLabel(TaskSkillDto("xlsx", named = true, mergedShare = 0.0)))
    }
}
