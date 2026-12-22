package `in`.mrgb.anton

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.foundation.clickable
import `in`.mrgb.anton.ui.components.AntonSheet
import `in`.mrgb.anton.ui.components.ErrorNotice
import `in`.mrgb.anton.ui.components.LocalTaskMenu
import `in`.mrgb.anton.ui.components.TaskMenuActions
import `in`.mrgb.anton.ui.components.TaskMenuSheet
import `in`.mrgb.anton.ui.components.EmptyState
import `in`.mrgb.anton.ui.components.SectionLabel
import `in`.mrgb.anton.ui.components.contentWidth
import `in`.mrgb.anton.data.api.quote
import `in`.mrgb.anton.push.rememberPushSetup
import `in`.mrgb.anton.ui.screens.*
import `in`.mrgb.anton.ui.theme.Anton
import `in`.mrgb.anton.ui.theme.AntonTheme
import `in`.mrgb.anton.vm.*

/** Flat in-app navigation — this app is a list and a thread, not a stack. */
private sealed class Screen {
    data object Home : Screen()
    data object Tasks : Screen()
    data object Projects : Screen()
    data object Inbox : Screen()
    data object Settings : Screen()
    data class Thread(val id: String, val review: Boolean = false) : Screen()
    /** A task's pull request: [url], or the one its work is on; [bugs] opens on what reviews found. */
    data class Pull(val id: String, val url: String? = null, val bugs: Boolean = false) : Screen()
    data class Incognito(val id: String) : Screen()
    data class Project(val id: String) : Screen()
    data class Coordinator(val id: String, val name: String) : Screen()
}

/** Words another screen hands a task: sent, or left in its composer, once its thread opens. */
private class Handover(val text: String? = null, val send: Boolean = false)

class MainActivity : ComponentActivity() {
    /** The task a tapped notice or an anton://task/<id> link asks for, until the app has opened it. */
    private val asked = mutableStateOf<String?>(null)

    private fun taskOf(intent: android.content.Intent?): String? =
        intent?.data?.takeIf { it.scheme == "anton" && it.host == "task" }?.lastPathSegment?.takeIf { Regex("[\\w-]+").matches(it) }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        taskOf(intent)?.let { asked.value = it }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app is dark whatever the system theme, so the bars always need light icons.
        val bars = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        // A recreated activity still holds the intent it was started with; only the first start opens it.
        if (savedInstanceState == null) asked.value = taskOf(intent)
        val images = (application as AntonApp).images
        setContent {
            AntonTheme {
                Surface(Modifier.fillMaxSize(), color = Anton.Canvas) {
                    `in`.mrgb.anton.ui.components.MediaHost(images) { App(asked.value) { asked.value = null } }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun App(asked: String?, onOpened: () -> Unit) {
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as AntonApp
    val back = remember { mutableStateListOf<Screen>(Screen.Home) }
    val handovers = remember { mutableStateMapOf<String, Handover>() }
    var newTask by rememberSaveable { mutableStateOf(false) }
    val screen = back.last()
    val push: (Screen) -> Unit = { back.add(it) }
    LaunchedEffect(asked) {
        asked?.let { id -> if ((back.last() as? Screen.Thread)?.id != id) back.add(Screen.Thread(id)); onOpened() }
    }
    BackHandler(enabled = back.size > 1) { back.removeAt(back.lastIndex) }

    val tabIndex = when (screen) {
        is Screen.Tasks -> 1
        is Screen.Inbox -> 2
        is Screen.Projects, is Screen.Project, is Screen.Coordinator -> 3
        else -> 0
    }
    val nav: (Int) -> Unit = {
        // Tab taps reset the stack to that tab's root, over Home: back from any tab goes there.
        back.clear()
        back.add(Screen.Home)
        when (it) {
            1 -> back.add(Screen.Tasks)
            2 -> back.add(Screen.Inbox)
            3 -> back.add(Screen.Projects)
        }
    }

    val taskActions = viewModel<TaskActionsViewModel>(factory = factory { TaskActionsViewModel(app.repository) })
    val hidden = taskActions.hidden.collectAsState().value
    val actionError = taskActions.error.collectAsState().value
    val inboxVm = viewModel<InboxViewModel>(factory = factory { InboxViewModel(app.repository) })
    val unread = inboxVm.inbox.collectAsState().value.unread.loud > 0
    var menuTask by remember { mutableStateOf<`in`.mrgb.anton.data.api.SessionDto?>(null) }
    val auto = app.repository.auto.collectAsState().value
    // Pixel-class gesture nav + camera cutout: keep headers/FAB/tab bar inside the safe area.
    CompositionLocalProvider(LocalTaskMenu provides { taskActions.loadSpaces(); menuTask = it }, LocalInboxUnread provides unread) {
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
    when (val s = screen) {
        is Screen.Home -> {
            val tasks = tasksVm(app)
            val vm = viewModel<HomeViewModel>(factory = factory { HomeViewModel(app.repository) })
            val plans = vm.plans.collectAsState().value
            val rows = tasks.sessions.collectAsState().value
            LaunchedEffect(rows) { vm.readPlans(rows) }
            LaunchedEffect(Unit) { taskActions.loadSpaces() }
            val spaces = taskActions.spaces.collectAsState().value
            HomeScreen(
                sessions = rows.filter { it.id !in hidden }.map { if (it.planMode) it.copy(plan = plans[it.id]) else it },
                loaded = tasks.loaded.collectAsState().value, error = tasks.error.collectAsState().value,
                placeOf = { t -> t.spaceId?.let { id -> spaces.firstOrNull { it.id == id }?.name } ?: t.repo.substringAfterLast('/').ifBlank { "Chat" } },
                period = vm.period.collectAsState().value, events = vm.events.collectAsState().value,
                topSkills = tasks.topSkills.collectAsState().value,
                actions = HomeActions(
                    open = { push(Screen.Thread(it.id)) },
                    answer = { t, text -> handovers[t.id] = Handover(text, send = true); push(Screen.Thread(t.id)) },
                    approve = { t -> handovers[t.id] = Handover(); push(Screen.Thread(t.id)) },
                    checks = { t -> push(Screen.Pull(t.id, t.prUrl)) },
                    openId = { push(Screen.Thread(it)) },
                    allRunning = { tasks.setTab(TasksTab.Running); nav(1) },
                ),
                onPeriod = vm::show, onRefresh = { tasks.refresh(); vm.refresh() },
                onSettings = { push(Screen.Settings) }, onNew = { newTask = true }, onNav = nav,
            )
        }
        is Screen.Tasks -> {
            val vm = tasksVm(app)
            TasksScreen(
                sessions = vm.sessions.collectAsState().value.filter { it.id !in hidden },
                tab = vm.tab.collectAsState().value,
                query = vm.query.collectAsState().value,
                onTab = vm::setTab,
                onQuery = vm::setQuery,
                onOpen = { push(Screen.Thread(it)) },
                onNew = { newTask = true },
                onRefresh = vm::refresh,
                error = vm.error.collectAsState().value,
                tabIndex = tabIndex, onNav = nav,
            )
        }
        is Screen.Projects -> {
            val vm = projectsVm(app)
            ProjectsScreen(
                spaces = vm.spaces.collectAsState().value,
                error = vm.error.collectAsState().value,
                onRefresh = vm::refresh,
                onOpen = { push(Screen.Project(it)) },
                tabIndex = tabIndex, onNav = nav, onNew = { newTask = true },
            )
        }
        is Screen.Project -> {
            val vm = projectsVm(app)
            LifecycleStartEffect(s.id) {
                val job = vm.watch(s.id)
                onStopOrDispose { job.cancel() }
            }
            ProjectDetailScreen(
                space = vm.detail.collectAsState().value,
                threads = vm.threads.collectAsState().value.filter { it.id !in hidden },
                onBack = { back.removeAt(back.lastIndex) },
                onOpenThread = { push(Screen.Thread(it)) },
                onOpenCoordinator = { push(Screen.Coordinator(s.id, it)) },
            )
        }
        is Screen.Coordinator -> {
            val vm = projectsVm(app)
            LifecycleStartEffect(s.id) {
                val job = vm.watch(s.id)
                onStopOrDispose { job.cancel() }
            }
            CoordinatorScreen(
                spaceId = s.id,
                name = s.name,
                messages = vm.coordinatorMessages.collectAsState().value,
                threads = vm.threads.collectAsState().value,
                threadsLoaded = vm.threadsLoaded.collectAsState().value,
                cardActions = vm.cardActions.collectAsState().value,
                onStopThread = { vm.stopCoordinatorThread(it) },
                onReviewThread = { push(Screen.Thread(it, review = true)) },
                onOpenThread = { push(Screen.Thread(it)) },
                sending = vm.coordinatorDraft(s.id).sending,
                draft = vm.coordinatorDraft(s.id),
                model = vm.coordinatorModel.collectAsState().value ?: "",
                reasoning = vm.coordinatorReasoning.collectAsState().value,
                models = vm.models.collectAsState().value,
                onModel = { model, level -> vm.setCoordinatorModel(s.id, model, level) },
                onLoadModels = vm::loadModels,
                onSend = { text, draft -> vm.sendCoordinator(s.id, text, draft) },
                onAnswer = { vm.answerCoordinator(s.id, it) },
                onBack = { back.removeAt(back.lastIndex) },
                older = vm.coordinatorOlder.collectAsState().value,
                onLoadOlder = { vm.loadOlderCoordinator(s.id) },
            )
        }
        is Screen.Thread -> {
            val vm = threadVm(app, s.id)
            LaunchedEffect(s.id, unread) { inboxVm.markTaskRead(s.id) }
            LaunchedEffect(s.id, handovers[s.id]) {
                handovers.remove(s.id)?.let { h ->
                    if (h.text == null) vm.approvePlan()
                    else if (h.send && vm.draft.text.isNotBlank()) vm.answer(h.text)
                    // In the composer first, so a failed send leaves it there.
                    else { vm.draft.edit(if (vm.draft.text.isBlank()) h.text else "${vm.draft.text.trimEnd()}\n\n${h.text}"); if (h.send) vm.send(h.text) }
                }
            }
            val reviewVm = reviewVm(app, s.id)
            val cfg = app.store.config.collectAsState(initial = null).value
            CompositionLocalProvider(LocalAuto provides auto) { ThreadScreen(
                bundle = vm.bundle.collectAsState().value,
                messages = vm.messages.collectAsState().value,
                diffs = vm.diffs.collectAsState().value,
                models = vm.models.collectAsState().value,
                reasoning = vm.reasoning.collectAsState().value,
                sending = vm.draft.sending,
                draft = vm.draft,
                initialShowDiffs = s.review,
                webUrl = "${cfg?.normalized ?: "https://code.mrgb.in"}/agents/${s.id}",
                joins = vm.joins.collectAsState().value,
                settlements = vm.settlements.collectAsState().value,
                todos = vm.todos.collectAsState().value,
                skills = vm.skills.collectAsState().value,
                onBack = { back.removeAt(back.lastIndex) },
                onSend = vm::send,
                onAnswer = vm::answer,
                onAbort = vm::abort,
                onStop = vm::stop,
                onModel = vm::setModel,
                onLoadModels = vm::loadModels,
                older = vm.older.collectAsState().value,
                onLoadOlder = { vm.loadOlder() },
                onAuto = vm.onAuto.collectAsState().value,
                desk = vm.desk.collectAsState().value,
                approval = vm.approval.collectAsState().value,
                onApprovePlan = { vm.approvePlan() },
                review = reviewVm.state.collectAsState().value,
                findingActions = FindingActions(reviewVm::fix, reviewVm::setStatus) { f -> handovers[s.id] = Handover(f.quote()) },
                onOpenPull = { url, bugs -> push(Screen.Pull(s.id, url, bugs)) },
                onSendQueue = reviewVm::sendQueueNow, onClearQueue = reviewVm::clearQueue,
            ) }
        }
        is Screen.Pull -> {
            val vm = reviewVm(app, s.id)
            DisposableEffect(s) { vm.openPull(s.url, s.bugs); onDispose { vm.closePull() } }
            PullScreen(
                vm.state.collectAsState().value,
                onBack = { back.removeAt(back.lastIndex) },
                onSelect = vm::select, onRefresh = { vm.refresh(); vm.openPull(vm.state.value.item?.url) },
                onLoadDiff = { vm.loadDiff() }, onMerge = vm::merge, onFixAll = vm::fixAll,
                actions = FindingActions(vm::fix, vm::setStatus) { f ->
                    handovers[s.id] = Handover(f.quote())
                    back.removeAt(back.lastIndex)
                    if ((back.last() as? Screen.Thread)?.id != s.id) back.add(Screen.Thread(s.id))
                },
                initialTab = if (s.bugs) PullTab.Bugs else PullTab.Overview,
            )
        }
        is Screen.Incognito -> {
            val vm = incognitoVm(app, s.id)
            IncognitoScreen(
                messages = vm.messages.collectAsState().value,
                settlements = vm.settlements.collectAsState().value,
                models = vm.models.collectAsState().value,
                model = vm.model.collectAsState().value ?: "",
                reasoning = vm.reasoning.collectAsState().value,
                sending = vm.draft.sending,
                draft = vm.draft,
                onBack = { back.removeAt(back.lastIndex) },
                onSend = vm::send,
                onAnswer = vm::answer,
                onStop = vm::stop,
                onModel = vm::setModel,
                onLoadModels = vm::loadModels,
                onClose = vm::close,
            )
        }
        is Screen.Inbox -> {
            val tasks = tasksVm(app).sessions.collectAsState().value
            LaunchedEffect(Unit) { taskActions.loadSpaces() }
            val spaces = taskActions.spaces.collectAsState().value
            InboxScreen(
                inbox = inboxVm.inbox.collectAsState().value,
                loaded = inboxVm.loaded.collectAsState().value,
                error = inboxVm.error.collectAsState().value,
                placeOf = { n ->
                    if (n.spaceId != null) spaces.firstOrNull { it.id == n.spaceId }?.name ?: "Project"
                    else tasks.firstOrNull { it.id == n.sessionId }?.let { it.repo.substringAfterLast('/').ifBlank { "Chat" } } ?: "Task"
                },
                onRefresh = { inboxVm.refresh() },
                onOpen = { n ->
                    inboxVm.markRead(n)
                    if (n.answerable) inboxVm.openAnswer(n) else n.sessionId?.let { push(Screen.Thread(it)) }
                },
                onReadAll = { inboxVm.markAllRead() },
                tabIndex = tabIndex, onNav = nav, onNew = { newTask = true },
            )
        }
        is Screen.Settings -> {
            val vm = settingsVm(app)
            LaunchedEffect(Unit) { vm.loadPush() }
            val turnOn = rememberPushSetup(onDistributor = { vm.turnPushOn(it) }, onNote = { vm.pushNote.value = it })
            val cfg = vm.config.collectAsState().value
            CompositionLocalProvider(LocalAuto provides auto) { SettingsScreen(
                baseUrl = cfg.baseUrl, cfId = cfg.cfClientId, cfSecret = cfg.cfClientSecret,
                push = vm.pushState.collectAsState().value,
                pushFinished = vm.pushFinished.collectAsState().value,
                pushNote = vm.pushNote.collectAsState().value,
                planFirst = vm.planFirst.collectAsState().value,
                defaultModel = vm.defaultModel.collectAsState().value,
                models = vm.models.collectAsState().value,
                onDefaultModel = vm::setDefaultModel, onLoadModels = vm::loadModels,
                onServer = vm::setServer,
                onPush = { on -> if (on) turnOn() else vm.turnPushOff() },
                onPushFinished = { vm.setPushFinished(it) }, onPushTest = { vm.testPush() },
                onTogglePlanFirst = vm::setPlanFirst,
                onBack = { back.removeAt(back.lastIndex) },
            ) }
        }
    }
    actionError?.let { text ->
        Box(Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp).padding(bottom = 76.dp).clickable { taskActions.error.value = null }) { ErrorNotice(text) }
    }
    }
    }

    inboxVm.open.collectAsState().value?.let { answer ->
        InboxAnswerSheet(
            answer, onAnswer = { inboxVm.answer(it) }, onApprove = { inboxVm.approve() },
            onOpenTask = { inboxVm.closeAnswer(); answer.notice.sessionId?.let { push(Screen.Thread(it)) } },
            onDismiss = { inboxVm.closeAnswer() },
        )
    }

    menuTask?.let { task ->
        TaskMenuSheet(
            task, taskActions.spaces.collectAsState().value,
            TaskMenuActions(
                rename = { taskActions.rename(task.id, it) },
                pin = { taskActions.pin(task.id, it) },
                resolve = { taskActions.resolve(task.id, it) },
                move = { taskActions.move(task.id, it) },
                delete = {
                    if ((back.last() as? Screen.Thread)?.id == task.id && back.size > 1) back.removeAt(back.lastIndex)
                    taskActions.delete(task.id)
                },
            ),
            onDismiss = { menuTask = null },
        )
    }

    if (newTask) {
        val vm = newTaskVm(app)
        LaunchedEffect(vm.creation.completedId) {
            vm.creation.consumeCompleted()?.let { done ->
                newTask = false
                push(if (done.incognito) Screen.Incognito(done.id) else Screen.Thread(done.id))
            }
        }
        AntonSheet(onDismiss = { newTask = false }, title = "New task") {
            CompositionLocalProvider(LocalAuto provides auto) { NewTaskSheet(
                repos = vm.repos.collectAsState().value,
                branches = vm.branches.collectAsState().value,
                defaultBranch = vm.defaultBranch.collectAsState().value,
                models = vm.models.collectAsState().value,
                planFirst = vm.planFirst.collectAsState().value,
                creating = vm.creation.draft.sending,
                state = vm.creation,
                startModel = vm.startModel.collectAsState().value,
                onRepo = vm::pickRepo,
                onPlanFirst = vm::setPlanFirst,
                onStart = { vm.start() },
                onDismiss = { newTask = false },
            ) }
        }
    }
}

@Composable private fun tasksVm(app: AntonApp) = viewModel<TasksViewModel>(factory = factory { TasksViewModel(app.repository) })
@Composable private fun projectsVm(app: AntonApp) = viewModel<ProjectsViewModel>(factory = factory { ProjectsViewModel(app.repository) })
@Composable private fun threadVm(app: AntonApp, id: String) = viewModel<ThreadViewModel>(key = "thread-$id", factory = factory { ThreadViewModel(app.repository, id) })
@Composable private fun reviewVm(app: AntonApp, id: String) = viewModel<ReviewViewModel>(key = "review-$id", factory = factory { ReviewViewModel(app.repository, id) })
@Composable private fun incognitoVm(app: AntonApp, id: String) = viewModel<IncognitoViewModel>(key = "incognito-$id", factory = factory { IncognitoViewModel(app.repository, id) })
@Composable private fun settingsVm(app: AntonApp) = viewModel<SettingsViewModel>(factory = factory { SettingsViewModel(app.store, app.repository, app.push) })
@Composable private fun newTaskVm(app: AntonApp) = viewModel<NewTaskViewModel>(factory = factory { NewTaskViewModel(app.repository, app.store) })

private fun <T : ViewModel> factory(create: () -> T) = object : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <M : ViewModel> create(modelClass: Class<M>): M = create() as M
}
