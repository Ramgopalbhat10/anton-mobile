package `in`.mrgb.anton

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.ide.common.rendering.api.SessionParams.RenderingMode
import com.android.resources.ScreenOrientation
import `in`.mrgb.anton.data.api.AskOptionDto
import `in`.mrgb.anton.data.api.CheckRunDto
import `in`.mrgb.anton.data.api.SkillRowDto
import `in`.mrgb.anton.data.api.TaskSkillDto
import `in`.mrgb.anton.data.api.DiffLine
import `in`.mrgb.anton.data.api.FileDiff
import `in`.mrgb.anton.data.api.MessageDto
import `in`.mrgb.anton.data.api.ModelDto
import `in`.mrgb.anton.data.api.PartDto
import `in`.mrgb.anton.data.api.PullRequestDto
import `in`.mrgb.anton.data.api.SessionBundleDto
import `in`.mrgb.anton.data.api.SessionDto
import `in`.mrgb.anton.data.api.SpaceDto
import `in`.mrgb.anton.data.api.TodoDto
import `in`.mrgb.anton.ui.components.AntonComposer
import `in`.mrgb.anton.ui.components.Badge
import `in`.mrgb.anton.ui.components.Artifact
import `in`.mrgb.anton.ui.components.ArtifactPanel
import `in`.mrgb.anton.ui.components.ChangesPanel
import `in`.mrgb.anton.ui.components.FileChip
import `in`.mrgb.anton.ui.components.SectionLabel
import `in`.mrgb.anton.ui.components.SelectChip
import `in`.mrgb.anton.ui.components.Tone
import `in`.mrgb.anton.ui.components.TodoList
import `in`.mrgb.anton.ui.components.contentWidth
import `in`.mrgb.anton.ui.screens.AgentMessage
import `in`.mrgb.anton.ui.screens.BottomBar
import `in`.mrgb.anton.ui.screens.CoordinatorScreen
import `in`.mrgb.anton.ui.screens.ModelPicker
import `in`.mrgb.anton.ui.screens.NewTaskSheet
import `in`.mrgb.anton.ui.screens.ProjectDetailScreen
import `in`.mrgb.anton.ui.screens.ProjectsScreen
import `in`.mrgb.anton.ui.screens.SettingsScreen
import `in`.mrgb.anton.ui.screens.TasksScreen
import `in`.mrgb.anton.ui.screens.TasksTab
import `in`.mrgb.anton.ui.screens.ThreadScreen
import `in`.mrgb.anton.ui.theme.Anton
import `in`.mrgb.anton.data.api.CheckDto
import `in`.mrgb.anton.data.api.CommitDto
import `in`.mrgb.anton.data.api.DiscussionDto
import `in`.mrgb.anton.data.api.FindingDto
import `in`.mrgb.anton.data.api.PullDto
import `in`.mrgb.anton.data.api.PullItemDto
import `in`.mrgb.anton.data.api.RecapEventDto
import `in`.mrgb.anton.data.api.RecapPeriod
import `in`.mrgb.anton.ui.screens.FindingActions
import `in`.mrgb.anton.ui.screens.FindingRows
import `in`.mrgb.anton.ui.screens.HomeActions
import `in`.mrgb.anton.ui.screens.HomeScreen
import `in`.mrgb.anton.ui.screens.MergeConfirm
import `in`.mrgb.anton.ui.screens.PullScreen
import `in`.mrgb.anton.ui.screens.PullTab
import `in`.mrgb.anton.vm.ReviewState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Rule
import org.junit.Test

/* ── fixtures ── */

private fun task(
    title: String,
    repo: String = "Chat",
    model: String = "gpt-6.1-terra[872k][fast]",
    createdAt: String = "2026-10-30T10:00:00Z",
    status: String = "idle",
    working: Boolean = false,
    threadState: String? = null,
    pr: PullRequestDto? = null,
) = SessionDto(
    id = "s-${title.hashCode()}",
    title = title,
    repo = repo,
    branch = if (repo == "Chat") "scratch" else "anton/some-branch-name-012345",
    model = model,
    status = status,
    working = working,
    threadState = threadState,
    createdAt = createdAt,
    prUrl = pr?.let { "https://github.com/Ramgopalbhat10/anton-v2/pull/134" },
    pullRequest = pr,
)

private val tasks = listOf(
    task("Research LinkedIn connector integration", "Ramgopalbhat10/anton-v2"),
    task("Run anton-v2", "Chat", "gpt-6.1-sol", status = "running", working = true),
    task(
        "Preparing questions for MongoDB search evaluation and ingest pipelines",
        "Ramgopalbhat10/notes",
        pr = PullRequestDto(
            state = "open", checks = "passing",
            runs = listOf(CheckRunDto("ci", "passed"), CheckRunDto("ui", "running")),
        ),
    ),
    task("Daily tech and AI news roundup · Oct 31", "Chat", "deepseek-v4.1-flash", threadState = "waiting"),
    task("Tool calling loop with MCP", "Chat", status = "stopped", threadState = "done"),
)

private val spaces = listOf(
    SpaceDto("space_a", "Automations", goal = "Daily automation runs", counts = mapOf("working" to 1, "done" to 16)),
    SpaceDto("space_b", "mrgb", goal = "My personal projects", counts = mapOf("waiting" to 2, "done" to 13)),
    SpaceDto("space_c", "Chats", goal = "General chat sessions", counts = mapOf("done" to 3)),
    SpaceDto("space_d", "Startup Idea", goal = "A space for discussing startup ideas and implementing them", counts = mapOf("done" to 2)),
)

private val models = listOf(
    ModelDto("openai/gpt-6.1-terra", "GPT-6.1 Terra", "openai", "openai", contextLength = 872_000),
    ModelDto("openai/gpt-6.1-terra-fast", "GPT-6.1 Terra Fast", "openai", "openai", contextLength = 872_000),
    ModelDto("anthropic/claude-sonnet-5-5", "Claude Sonnet 5.5", "anthropic", "anthropic", contextLength = 500_000),
    ModelDto("deepseek/deepseek-v4.1-flash", "DeepSeek V4.1 Flash", "deepseek", "deepseek", contextLength = 128_000),
    ModelDto("deepseek/deepseek-v4.1-pro", "DeepSeek V4.1 Pro", "deepseek", "deepseek", contextLength = 128_000),
    ModelDto("xai/grok-4.7", "Grok 4.7", "xai", "xai", contextLength = 500_000),
    ModelDto("openai/gpt-6.1-sol", "GPT-6.1 Sol", "openai", "openai", contextLength = 400_000),
    ModelDto("devin/swe-2", "SWE-2", "devin", "Devin", contextLength = 262_000, subscription = "Devin"),
    ModelDto("antigravity/gemini-4-neon", "Gemini 4 Neon", "antigravity", "Antigravity", contextLength = 1_048_576, subscription = "Antigravity"),
)

private val threadMessages = listOf(
    MessageDto("u1", "user", parts = listOf(PartDto(type = "text", text = "Can you build these diagrams in pure SVG? The screenshot is a reference from cloudflare blog.\n\n<attachment name=\"cloudflare-screenshot.png\" path=\"uploads/cloudflare-screenshot.png\" kind=\"PNG\" size=\"42137\">\n…image…\n</attachment>\n\n<attachment name=\"brand-guide.pdf\" path=\"uploads/brand-guide.pdf\" kind=\"PDF\" size=\"1400321\">\n…text…\n</attachment>"))),
    MessageDto(
        "a1", "assistant", parts = listOf(
            PartDto(type = "reasoning", text = "The user wants a Cloudflare-blog-style diagram in pure SVG, no raster images. I'll hand-write the SVG with their palette."),
            PartDto(type = "tool", name = "write_file", state = "done", title = "Write renders/diagram.svg"),
            PartDto(type = "text", text = "I've started a thread with your screenshot as the reference. It'll build a sample diagram in pure SVG in the Cloudflare blog style."),
            PartDto(type = "tool", name = "task", state = "output-available", input = kotlinx.serialization.json.Json.parseToJsonElement("""{"agent":"explorer","prompt":"Inspect Android build requirements","description":"Inspect Android build requirements"}""")),
            PartDto(type = "tool", name = "run", state = "done", title = "Render PNG to verify"),
            PartDto(type = "reasoning", text = "Check the exported dimensions match the viewBox."),
            PartDto(type = "text", text = "The diagram renders correctly — card, nodes and edges match the reference."),
        ),
    ),
    MessageDto("u2", "user", parts = listOf(PartDto(type = "thread", title = "Improve projects screen", state = "idle", text = "Fixed the filename collision and updated **PR #134**."))),
    MessageDto("a2", "assistant", parts = listOf(PartDto(type = "text", text = "The [expense tracker](#thread-61f554e3) is ready, with a dashboard, budget tracking, and CSV export."))),
)

private val todoList = listOf(
    TodoDto("Inspect remaining migrations, types, UI primitives, icons, and existing project tests", "completed", "Read migrations.ts, signal/instrument primitives, icons.tsx, design-tokens.test.tsx, spaces.test.ts, and projects.test.tsx"),
    TodoDto("Add DB migration and src/db/space-todos.ts with space/thread deletion cleanup", "completed", "Added migration #46 in src/db/migrations.ts, src/db/space-todos.ts, and src/core/space-todos.ts with cascade cleanup when a space or a thread is deleted, checked by npm test"),
    TodoDto("Implement src/services/projects/todos.ts (CRUD, reorder, assign) and wire into spaces.ts", "in_progress"),
    TodoDto("Integrate To-dos into Coordinator (project-state, create_todo/update_todo tools)", "pending"),
    TodoDto("Add /api/spaces/:id/todos routes and web API, React Query hooks, live updates", "pending"),
)

private val diffFiles = listOf(
    FileDiff(
        "scripts/etl.py", "M", added = 6, removed = 3,
        lines = listOf(
            DiffLine(DiffLine.Kind.Hunk, 0, "@@ -12,6 +12,9 @@ def load()"),
            DiffLine(DiffLine.Kind.Context, 12, "    rows = read_csv(path)  # source table"),
            DiffLine(DiffLine.Kind.Remove, 13, "    return rows"),
            DiffLine(DiffLine.Kind.Add, 13, "    return [r for r in rows if r.ok]"),
            DiffLine(DiffLine.Kind.Add, 14, "    assert len(rows) > 0, \"empty input\""),
        ),
    ),
    FileDiff(
        "app/ui/screens/CheckoutScreen.kt", "M", added = 26, removed = 8,
        lines = listOf(
            DiffLine(DiffLine.Kind.Hunk, 0, "@@ -41,6 +41,9 @@ fun CheckoutScreen()"),
            DiffLine(DiffLine.Kind.Context, 41, "    ) {"),
            DiffLine(DiffLine.Kind.Context, 42, "        Column("),
            DiffLine(DiffLine.Kind.Remove, 43, "            Modifier.padding(16.dp),"),
            DiffLine(DiffLine.Kind.Add, 43, "            Modifier.padding(Space.gutter),"),
            DiffLine(DiffLine.Kind.Add, 44, "            verticalArrangement = Arrangement"),
            DiffLine(DiffLine.Kind.Add, 45, "                .spacedBy(Space.turn),"),
            DiffLine(DiffLine.Kind.Context, 46, "        ) {"),
            DiffLine(DiffLine.Kind.Hunk, 0, "@@ -88,7 +91,6 @@ fun CheckoutScreen()"),
            DiffLine(DiffLine.Kind.Context, 91, "        AntonCard(Modifier.fillMaxWidth()) {"),
            DiffLine(DiffLine.Kind.Remove, 92, "            Text(total, style = Type.H2)"),
            DiffLine(DiffLine.Kind.Add, 92, "            Text(total, style = Type.Title)"),
            DiffLine(DiffLine.Kind.Add, 93, "            Text(\"Total paid: \$total — saved to ledger\", style = Type.Meta, color = Anton.TextTertiary) // summary row"),
        ),
    ),
    FileDiff("app/ui/theme/Theme.kt", "M", added = 14, removed = 2, lines = listOf(DiffLine(DiffLine.Kind.Hunk, 0, "@@ -10,2 +10,3 @@"))),
    FileDiff(
        "app/src/test/SpacingTest.kt", "A", added = 8, removed = 0,
        lines = listOf(
            DiffLine(DiffLine.Kind.Hunk, 0, "@@ -0,0 +1,8 @@ new file"),
            DiffLine(DiffLine.Kind.Add, 1, "@Test"),
            DiffLine(DiffLine.Kind.Add, 2, "fun spacingScale() {"),
            DiffLine(DiffLine.Kind.Add, 3, "    assertEquals(18.dp, Space.gutter)"),
            DiffLine(DiffLine.Kind.Add, 4, "}"),
        ),
    ),
    FileDiff("app/ui/util/LegacyPadding.kt", "D", added = 0, removed = 2, lines = emptyList()),
)

private val prJson = Json.parseToJsonElement(
    """{"url":"https://github.com/Ramgopalbhat10/anton-v2/pull/134","state":"open","number":134,"title":"Improve projects screen","checks":"passing"}""",
).jsonObject

/* ── suite ── */

class UiSnapshots {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6,
        renderingMode = RenderingMode.SHRINK,
    )

    private fun snap(content: @Composable () -> Unit) = paparazzi.snapshot {
        Box(Modifier.fillMaxSize().background(Anton.Canvas)) { content() }
    }

    private fun fakeImage(rgb: Long) =
        android.graphics.Bitmap.createBitmap(120, 80, android.graphics.Bitmap.Config.ARGB_8888)
            .apply { eraseColor(rgb.toInt()) }
            .asImageBitmap()

    // Keep all snapshots under one rule/class: layoutlib font caches are process-global.
    @Test
    fun imageAttachmentAfterTaskCreationAndReload() = TaskAttachmentScenes(paparazzi).imageAttachmentAfterTaskCreationAndReload()

    @Test
    fun imageOnlyAttachmentAfterReload() = TaskAttachmentScenes(paparazzi).imageOnlyAttachmentAfterReload()

    @Test
    fun mixedAttachmentsAfterReload() = TaskAttachmentScenes(paparazzi).mixedAttachmentsAfterReload()

    @Test
    fun retryThreadDraft() = TaskAttachmentScenes(paparazzi).retryThreadDraft()

    @Test
    fun retryNewTaskDraft() = TaskAttachmentScenes(paparazzi).retryNewTaskDraft()

    @Test
    fun extensionlessImageViewer() = TaskAttachmentScenes(paparazzi).extensionlessImageViewer()

    @Test
    fun tasksScreen() = snap {
        TasksScreen(
            sessions = tasks, tab = TasksTab.All, query = "",
            onTab = {}, onQuery = {}, onOpen = {}, onNew = {}, onRefresh = {},
            tabIndex = 1, onNav = {},
        )
    }

    @Test
    fun threadPrSkills() = snap {
        ThreadScreen(
            bundle = SessionBundleDto(session = tasks[2], pullRequest = prJson),
            messages = threadMessages,
            diffs = diffFiles,
            models = models, reasoning = null, sending = false,
            webUrl = "https://code.mrgb.in",
            skills = listOf(
                TaskSkillDto("tdd", named = true, activated = true, trigger = "user_named", linesAdded = 120.0, mergedShare = 0.62),
                TaskSkillDto("frontend-design", activated = true, trigger = "agent_chose", linesAdded = 40.0, mergedShare = 0.21),
                TaskSkillDto("xlsx", named = true),
            ),
            onBack = {}, onSend = { _, _ -> }, onAbort = {}, onStop = {},
            onModel = { _, _ -> }, onLoadModels = {},
        )
    }

    @Test
    fun tasksScreenError() = snap {
        TasksScreen(
            sessions = tasks, tab = TasksTab.Running, query = "",
            onTab = {}, onQuery = {}, onOpen = {}, onNew = {}, onRefresh = {},
            error = "GET /api/mobile/sessions → HTTP 503", tabIndex = 1, onNav = {},
        )
    }

    @Test
    fun projectsScreen() = snap {
        ProjectsScreen(spaces = spaces, error = null, onRefresh = {}, onOpen = {}, tabIndex = 3, onNav = {})
    }

    @Test
    fun projectDetail() = snap {
        ProjectDetailScreen(
            space = spaces[0], threads = tasks,
            onBack = {}, onOpenThread = {}, onOpenCoordinator = {},
        )
    }

    @Test
    fun coordinatorView() = snap {
        CoordinatorScreen(
            spaceId = "space_b", name = "mrgb",
            messages = coordinatorFixture(),
            threads = coordinatorThreads,
            threadsLoaded = true,
            onReviewThread = {},
            sending = false, model = "openai/gpt-6.1-terra[fast]", reasoning = null,
            models = models,
            onModel = { _, _ -> }, onLoadModels = {}, onSend = { _, _ -> }, onBack = {},
        )
    }

    @Test
    fun coordinatorEntries() = CoordinatorScenes(paparazzi).entries()

    @Test
    fun coordinatorInteractions() = CoordinatorScenes(paparazzi).interactions()

    @Test
    fun coordinatorLargeText() = CoordinatorScenes(paparazzi).largeText()

    @Test
    fun coordinatorCreationCard() = CoordinatorCreationScenes(paparazzi).card()

    @Test
    fun coordinatorCreationStates() = CoordinatorCreationScenes(paparazzi).states()

    @Test
    fun coordinatorReportQuestionAndBody() = CoordinatorScenes(paparazzi).questionAndBody()

    @Test
    fun coordinatorReportQuestionLargeText() = CoordinatorScenes(paparazzi).questionAndBody(large = true)

    @Test
    fun threadView() = snap {
        ThreadScreen(
            bundle = SessionBundleDto(session = tasks[2], pullRequest = prJson),
            messages = threadMessages,
            diffs = diffFiles,
            models = models, reasoning = null, sending = false,
            webUrl = "https://code.mrgb.in",
            onBack = {}, onSend = { _, _ -> }, onAbort = {}, onStop = {},
            onModel = { _, _ -> }, onLoadModels = {},
        )
    }

    @Test
    fun threadJoined() = snap {
        val reply = MessageDto(
            "a1", "assistant", submissionId = "sub-1", hasUsage = true,
            parts = listOf(
                PartDto(type = "reasoning", text = "Checking the SDK sign-in path first."),
                PartDto(type = "tool", name = "bash", toolCallId = "bash-1", state = "output-available", input = kotlinx.serialization.json.Json.parseToJsonElement("""{"command":"cursor agent login --status"}""")),
                PartDto(type = "reasoning", text = "The local chat works; checking the account next."),
                PartDto(type = "text", text = "A regular Agent chat works on Plus — checking your account's entitlement now."),
            ),
        )
        ThreadScreen(
            bundle = SessionBundleDto(session = tasks[2]),
            messages = listOf(
                MessageDto("u1", "user", submissionId = "sub-1", parts = listOf(PartDto(type = "text", text = "Why the Cursor Plus error?"))),
                reply,
                MessageDto("u2", "user", submissionId = "sub-2", parts = listOf(PartDto(type = "text", text = "Also try Composer 2.5"))),
            ),
            diffs = emptyList(),
            models = models, reasoning = null, sending = false,
            webUrl = "https://code.mrgb.in",
            joins = listOf(`in`.mrgb.anton.data.api.JoinDto(text = "Also try Composer 2.5", afterTool = "bash-1")),
            settlements = listOf(
                `in`.mrgb.anton.data.api.SettlementDto("sub-1", "completed"),
                `in`.mrgb.anton.data.api.SettlementDto("sub-2", "completed", answeredBySubmissionId = "sub-1"),
            ),
            onBack = {}, onSend = { _, _ -> }, onAbort = {}, onStop = {},
            onModel = { _, _ -> }, onLoadModels = {},
        )
    }

    @Test
    fun threadPlan() = snap {
        val plan = "1. Add a `theme` field to settings\n2. Read it before the first paint\n3. Cover both themes in the UI tests"
        ThreadScreen(
            bundle = SessionBundleDto(session = tasks[2].copy(planMode = true, plan = plan, threadState = "waiting")),
            messages = listOf(
                MessageDto("u", "user", parts = listOf(PartDto(type = "text", text = "Add a light theme"))),
                MessageDto("a", "assistant", hasUsage = true, parts = listOf(PartDto(type = "plan", text = plan))),
            ),
            diffs = emptyList(),
            models = models, reasoning = null, sending = false,
            webUrl = "https://code.mrgb.in",
            onBack = {}, onSend = { _, _ -> }, onAbort = {}, onStop = {},
            onModel = { _, _ -> }, onLoadModels = {},
        )
    }

    @Test
    fun modelPickerAuto() = snap {
        `in`.mrgb.anton.ui.screens.ModelPicker(
            models, `in`.mrgb.anton.data.api.AUTO_MODEL, null, { _, _ -> },
            auto = `in`.mrgb.anton.data.api.AutoViewDto(true, models[0].id, models[1].id, models[1].id),
        )
    }

    @Test
    fun taskMenu() = snap {
        val spaces = listOf(`in`.mrgb.anton.data.api.SpaceDto("a", "Automations"), `in`.mrgb.anton.data.api.SpaceDto("b", "Website"))
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(20.dp)) {
            `in`.mrgb.anton.ui.components.TaskMenuPage.entries.forEach { page ->
                `in`.mrgb.anton.ui.components.TaskMenu(tasks[2].copy(spaceId = "a"), spaces, `in`.mrgb.anton.ui.components.TaskMenuActions(), page, {}, {})
            }
        }
    }

    private fun notice(id: String, kind: String, category: String, title: String, body: String, hoursAgo: Long, read: Boolean = false) =
        `in`.mrgb.anton.data.api.NoticeDto(id, kind, category, "s-$id", null, title, body, java.time.Instant.now().minusSeconds(hoursAgo * 3600).toString(), read)

    @Test
    fun inboxScreen() = snap {
        `in`.mrgb.anton.ui.screens.InboxScreen(
            inbox = `in`.mrgb.anton.data.api.InboxDto(listOf(
                notice("1", "question", "needs-you", "Add a light theme", "Should it follow the system setting?", 0),
                notice("2", "plan", "needs-you", "Move billing to the new API", "Plan ready. Approve it or ask for changes.", 0),
                notice("3", "merged", "done", "Fix the flaky upload test", "Pull request #212 merged.", 200, read = true),
                notice("4", "checks-failed", "failures", "Bump the SDK", "2 checks failed on #214.", 220),
            )),
            loaded = true, error = null, placeOf = { "anton-v2" }, onRefresh = {}, onOpen = {}, onReadAll = {}, tabIndex = 2, onNav = {},
        )
    }

    @Test
    fun inboxQuestion() = snap {
        `in`.mrgb.anton.ui.screens.InboxAnswerBody(
            `in`.mrgb.anton.vm.InboxAnswer(
                notice("1", "question", "needs-you", "Add a light theme", "", 0),
                task = tasks[2].copy(asking = "Should it follow the system setting?"),
                ask = PartDto(type = "ask", question = "Should it follow the system setting?", options = listOf(`in`.mrgb.anton.data.api.AskOptionDto("Follow the system", "Changes with the phone"), `in`.mrgb.anton.data.api.AskOptionDto("A switch in Settings"))),
                loaded = true,
            ), {}, {}, {},
        )
    }

    @Test
    fun inboxPlan() = snap {
        `in`.mrgb.anton.ui.screens.InboxAnswerBody(
            `in`.mrgb.anton.vm.InboxAnswer(notice("2", "plan", "needs-you", "Add a light theme", "", 0), task = tasks[2].copy(planMode = true, plan = "1. Add a `theme` field\n2. Read it before the first paint"), loaded = true),
            {}, {}, {},
        )
    }

    @Test
    fun approvalCards() = snap {
        val args = kotlinx.serialization.json.JsonObject(mapOf("job_id" to kotlinx.serialization.json.JsonPrimitive("nightly-sync"), "wait" to kotlinx.serialization.json.JsonPrimitive(true)))
        val call = `in`.mrgb.anton.data.api.ToolApprovalDto("tool_1", "composio__databricks__submit_run", "composio:databricks", args, "pending")
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp)) {
            `in`.mrgb.anton.ui.components.ToolApprovalCard(call, busy = false, error = null) {}
            `in`.mrgb.anton.ui.components.MailApprovalCard(
                `in`.mrgb.anton.data.api.MailApprovalDto("mail_1", "Release notes for Friday", listOf("team@example.com"), body = "Hi all,\n\nThe release goes out on Friday at 10:00.", state = "pending"),
                busy = false, error = null,
            ) {}
            `in`.mrgb.anton.ui.components.ToolApprovalCard(call.copy(state = "done", result = "ok"), busy = false, error = null) {}
        }
    }

    @Test
    fun threadTodos() = snap {
        ThreadScreen(
            bundle = SessionBundleDto(session = tasks[2].copy(working = true, threadState = "working")),
            messages = threadMessages,
            diffs = emptyList(),
            models = models, reasoning = null, sending = false,
            webUrl = "https://code.mrgb.in",
            todos = todoList,
            onBack = {}, onSend = { _, _ -> }, onAbort = {}, onStop = {},
            onModel = { _, _ -> }, onLoadModels = {},
        )
    }

    @Test
    fun todoList() = snap {
        Column(Modifier.fillMaxWidth()) {
            TodoList(todoList, working = true, modifier = Modifier.background(Anton.Overlay))
            TodoList(todoList.take(3).map { it.copy(status = if (it.status == "pending") "in_progress" else it.status) }, working = false, modifier = Modifier.padding(top = 12.dp).background(Anton.Overlay))
        }
    }

    @Test
    fun askAndSteps() = snap {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.contentWidth().padding(12.dp)) {
                AgentMessage(
                    MessageDto(
                        "a3", "assistant", parts = listOf(
                            PartDto(type = "reasoning", text = "Weighing whether to ask before continuing."),
                            PartDto(type = "ask", question = "Which format should the digest use?", options = listOf(AskOptionDto("HTML", "newspaper layout"), AskOptionDto("Markdown", "Keeps the digest readable in every client without extra rendering"), AskOptionDto("Plain text")), recommended = kotlinx.serialization.json.JsonPrimitive(1)),
                            PartDto(type = "text", text = "Pick a format and I'll wire the next run to it."),
                        ),
                    ),
                )
            }
        }
    }

    @Test
    fun settingsScreen() = snap {
        SettingsScreen(
            baseUrl = "https://code.mrgb.in", cfId = "3795279e….access", cfSecret = "••••••",
            push = `in`.mrgb.anton.push.PushState.On, pushFinished = false, pushNote = null, planFirst = true,
            defaultModel = "openai/gpt-6.1-terra",
            onServer = { _, _, _ -> },
            onPush = {}, onPushFinished = {}, onPushTest = {}, onTogglePlanFirst = {},
            onBack = {},
        )
    }

    @Test
    fun newTaskSheet() = snap {
        NewTaskSheet(
            repos = listOf("p1" to "Ramgopalbhat10/anton-v2", "p2" to "Ramgopalbhat10/notes", "p3" to "Ramgopalbhat10/mrgb-chat"),
            branches = listOf("main", "devin/mobile", "anton/feature-flags"),
            defaultBranch = "main",
            models = models, planFirst = true, creating = false,
            onRepo = {}, onPlanFirst = {}, onStart = {}, onDismiss = {},
        )
    }

    @Test
    fun modelPicker() = snap {
        ModelPicker(models = models, selected = "openai/gpt-6.1-terra", reasoning = null, onPick = { _, _ -> })
    }

    @Test
    fun components() = snap {
        Column(Modifier.padding(14.dp)) {
            SelectChip("openai/gpt-6.1-terra[fast]", {})
            Box(Modifier.padding(top = 8.dp)) { FileChip("pasted-092117.png", "PNG · 42 KB") }
            Box(Modifier.padding(top = 8.dp)) {
                AntonComposer(
                    placeholder = "Tell the coordinator what mrgb needs",
                    working = false, sending = false,
                    model = "openai/gpt-6.1-terra[fast]",
                    onSend = { _, _ -> }, onStop = {}, onOpenModel = {},
                )
            }
            SectionLabel("RECENT", count = 58, modifier = Modifier.padding(top = 12.dp))
            Badge("open", Tone.Success, mono = true)
        }
    }

    @Test
    fun composerAttachments() = snap {
        val draft = androidx.compose.runtime.remember { `in`.mrgb.anton.ui.components.MessageDraft() }
        androidx.compose.runtime.remember {
            draft.attachments.apply {
                images += `in`.mrgb.anton.ui.components.DraftImage(`in`.mrgb.anton.data.api.PendingUpload("screenshot-figma.png", "image/png", ByteArray(42_000)), fakeImage(0xff35507e))
                images += `in`.mrgb.anton.ui.components.DraftImage(`in`.mrgb.anton.data.api.PendingUpload("photo-site.png", "image/png", ByteArray(18_000)), fakeImage(0xff7a3b6e))
                files += `in`.mrgb.anton.data.api.PendingUpload("brand-guide.pdf", "application/pdf", ByteArray(1_400_000))
                files += `in`.mrgb.anton.data.api.PendingUpload("schema-notes.txt", "text/plain", ByteArray(3_100))
            }
        }
        Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.Bottom) {
            AntonComposer(
                placeholder = "Reply to Anton",
                working = false, sending = false,
                model = "openai/gpt-6.1-terra[fast]",
                onSend = { _, _ -> }, onStop = {}, onOpenModel = {},
                draft = draft,
            )
        }
    }

    @Test
    fun bottomBarStates() = snap {
        Column {
            BottomBar(selected = 0, onNav = {})
            Box(Modifier.padding(top = 4.dp)) { BottomBar(selected = 2, onNav = {}) }
        }
    }

    @Test
    fun changesView() = snap {
        ChangesPanel(files = diffFiles, onDismiss = {})
    }

    @Test
    fun artifactViewer() = snap {
        ArtifactPanel(
            items = listOf(Artifact("report.md", "/out/report.md"), Artifact("index.html", "/out/index.html"), Artifact("data.bin", "/out/data.bin")),
            start = 1, onDismiss = {},
        )
    }

    @Test
    fun taskListTabletCentered() {
        paparazzi.unsafeUpdateConfig(
            deviceConfig = DeviceConfig.NEXUS_10.copy(orientation = ScreenOrientation.LANDSCAPE),
        )
        snap {
            TasksScreen(
                sessions = tasks, tab = TasksTab.All, query = "",
                onTab = {}, onQuery = {}, onOpen = {}, onNew = {}, onRefresh = {},
                tabIndex = 1, onNav = {},
            )
        }
    }

    private fun home(sessions: List<SessionDto>, events: List<RecapEventDto>?) = snap {
        HomeScreen(
            sessions = sessions, loaded = true, error = null, placeOf = { it.repo.substringAfterLast('/') },
            period = RecapPeriod.Week, events = events,
            topSkills = listOf(SkillRowDto("tdd", 9, 14), SkillRowDto("frontend-design", 6, 11), SkillRowDto("pdf", 1, 3)),
            actions = HomeActions(), onPeriod = {}, onRefresh = {}, onSettings = {}, onNew = {}, onNav = {},
        )
    }

    private val week = listOf(
        RecapEventDto("1", "merged", "a", "Retry failed webhook deliveries", ago(3)), RecapEventDto("2", "merged", "b", "Move invoices to the new ledger", ago(20)),
        RecapEventDto("3", "done", "c", "Weekly dependency report", ago(30)), RecapEventDto("4", "question", "d", "Search evaluation set", ago(5)),
        RecapEventDto("5", "failed", "e", "Nightly import", ago(9)),
    )

    @Test
    fun homePlan() = home(
        listOf(
            waiting("Cache the project list", ago(6)).copy(planMode = true, plan = "1. Add an ETag to the list route\n2. Keep the last copy on disk\n3. Read it before the first draw\n4. Cover a stale copy with a test"),
            waiting("Which plan tier should trials land on?", ago(7)).copy(asking = "Trials can land on Team or Pro. Which one?"),
            waiting("Third", ago(8)),
            task("Run the ingest benchmarks on the new cluster", "Ramgopalbhat10/anton-v2", createdAt = ago(1), working = true, threadState = "working").copy(lastReply = "Running the third pass; the first two agree."),
        ),
        week,
    )

    private fun narrowLargeText() = paparazzi.unsafeUpdateConfig(DeviceConfig.PIXEL_6.copy(screenWidth = 945, fontScale = 1.3f))

    @Test
    fun homePlanNarrowLargeText() { narrowLargeText(); homePlan() }

    @Test
    fun mergeConfirmNarrowLargeText() { narrowLargeText(); mergeConfirm() }

    @Test
    fun homeQuestion() = home(listOf(waiting("Trial tier for new accounts", ago(7)).copy(asking = "Trials can land on **Team** or **Pro**. Team hides audit logs; Pro shows them for 14 days. Which one should new accounts get?")), emptyList())

    @Test
    fun homeChecks() = home(
        listOf(waiting("Upgrade the payments SDK", ago(2)).copy(prUrl = "https://github.com/a/b/pull/9", pullRequest = PullRequestDto("open", "failed", runs = listOf(CheckRunDto("unit tests", "failed"), CheckRunDto("lint", "passed"))))),
        null,
    )

    @Test
    fun homeEmpty() = home(emptyList(), emptyList())

    @Test
    fun threadDock() = snap {
        ThreadScreen(
            bundle = SessionBundleDto(session = tasks[2].copy(working = true, threadState = "working"), pullRequest = prJson),
            messages = threadMessages, diffs = diffFiles, models = models, reasoning = null, sending = false,
            webUrl = "https://code.mrgb.in", todos = todoList, review = review.copy(queue = listOf(4)),
            onBack = {}, onSend = { _, _ -> }, onAbort = {}, onStop = {}, onModel = { _, _ -> }, onLoadModels = {},
        )
    }

    private fun pullScreen(state: ReviewState, tab: PullTab = PullTab.Overview) = snap {
        PullScreen(state, {}, {}, {}, {}, { _, _ -> }, {}, FindingActions(), tab)
    }

    @Test fun pullOverview() = pullScreen(review)
    @Test fun pullReady() = pullScreen(review.copy(pull = pull.copy(checks = pull.checks.filter { it.status == "passed" }, approved = true)))
    @Test fun pullMergeFailed() = pullScreen(review.copy(mergeError = "GitHub did not merge it: Head branch was modified. Review and try the merge again."))
    @Test fun pullMerged() = pullScreen(review.copy(pull = pull.copy(state = "merged", mergedBy = "ram", mergedAt = ago(1))))
    @Test fun pullBugs() = pullScreen(review, PullTab.Bugs)
    @Test fun pullBugsWorking() = pullScreen(review.copy(session = review.session?.copy(working = true), queue = listOf(4)), PullTab.Bugs)
    @Test fun pullDiscussion() = pullScreen(review, PullTab.Discussion)
    @Test fun pullChanges() = pullScreen(review.copy(diff = diffFiles), PullTab.Changes)

    @Test
    fun mergeConfirm() = snap { Box(Modifier.background(Anton.Overlay).padding(top = 20.dp)) { MergeConfirm(pull, {}) {} } }

    @Test
    fun findingOpen() = snap {
        Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(16.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
            FindingRows(review.findings, review, FindingActions(), first = "f1")
            FindingRows(review.findings.drop(1).take(1), review, FindingActions(), first = "f3")
        }
    }
}

private fun ago(hours: Long) = java.time.Instant.now().minusSeconds(hours * 3600 + 60).toString()

private fun waiting(title: String, at: String) = task(title, "Ramgopalbhat10/anton-v2", createdAt = at, threadState = "waiting")

private val pull = PullDto(
    url = "https://github.com/Ramgopalbhat10/anton-v2/pull/134", number = 134, repo = "Ramgopalbhat10/anton-v2", title = "Retry failed webhook deliveries with backoff",
    body = "Deliveries that fail are tried again **five times** over an hour.\n\n- Keeps the order of events for one endpoint\n- Drops a delivery after the last try and says so",
    author = "ram", headBranch = "anton/webhook-retries-0a1b2c", headSha = "a".repeat(40), baseBranch = "main", createdAt = ago(5), additions = 212, deletions = 38, changedFiles = 2, mergeable = true,
    commits = listOf(CommitDto("4be1c0d2f", "Retry deliveries with backoff"), CommitDto("91aa07ce1", "Cover a delivery that never succeeds")),
    checks = listOf(CheckDto("lint", "passed", url = "https://x"), CheckDto("unit tests", "failed", "2 of 418 failed", "https://x"), CheckDto("build", "pending", "Running for 3m", "https://x")),
    discussion = listOf(
        DiscussionDto("1", "review", "maya", "Close. The backoff needs a cap before this lands.", at = ago(4), verdict = "changes requested"),
        DiscussionDto("2", "line", "maya", "This grows without a limit.", "src/webhooks/retry.ts", 48, ago(4), outdated = true),
        DiscussionDto("3", "line", "ram", "Capped at ten minutes.", "src/webhooks/retry.ts", 48, ago(2), replyTo = "2"),
    ),
)

private val review = ReviewState(
    session = SessionDto("s"), number = 134, pull = pull,
    pulls = listOf(PullItemDto(pull.url, pull.repo, 134, pull.title, "open", current = true)),
    findings = listOf(
        FindingDto("f1", "bug-1", 1, severity = "critical", kind = "security", title = "Webhook secret is written to the retry log", body = "`logRetry` prints the whole request, headers included.", exploit = "Anyone who can read logs can sign deliveries.", repro = "npm test -- retry-log", path = "src/webhooks/retry.ts", line = 48),
        FindingDto("f3", "bug-3", 3, severity = "high", title = "A second worker sends the same delivery twice", body = "Nothing claims the row.", path = "src/webhooks/worker.ts", line = 12, note = "Should a duplicate be dropped or merged?"),
        FindingDto("f4", "bug-4", 4, severity = "low", title = "Backoff ignores the Retry-After header", body = "The header is never read.", path = "src/webhooks/retry.ts", line = 61),
        FindingDto("f5", "bug-5", 5, severity = "medium", title = "Dead deliveries stay in the queue", body = "They are never removed.", status = "fixed", resolvedBy = "agent"),
        FindingDto("f6", "bug-6", 6, kind = "check", title = "Five tries may be too few for a long outage", body = "An hour is short."),
    ),
)
