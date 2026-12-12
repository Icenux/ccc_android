package io.github.icenux.ccc

import androidx.compose.animation.togetherWith

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import io.github.icenux.ccc.notify.ApkInstaller
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.SnackbarHostState
import io.github.icenux.ccc.ui.UpdateOutcomeDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.icenux.ccc.ui.AgentsActions
import io.github.icenux.ccc.ui.AgentsScreen
import io.github.icenux.ccc.ui.AnalyticsScreen
import io.github.icenux.ccc.ui.AppViewModel
import io.github.icenux.ccc.ui.CccSettingsScreen
import io.github.icenux.ccc.ui.RoutinesActions
import io.github.icenux.ccc.ui.RoutinesScreen
import io.github.icenux.ccc.ui.PipelineRunScreen
import io.github.icenux.ccc.ui.PipelineScreen
import io.github.icenux.ccc.ui.PipelinesActions
import io.github.icenux.ccc.ui.PipelinesScreen
import io.github.icenux.ccc.ui.NotesActions
import io.github.icenux.ccc.ui.NotesScreen
import io.github.icenux.ccc.ui.SubagentsActions
import io.github.icenux.ccc.ui.SubagentsScreen
import io.github.icenux.ccc.notify.WatchService
import io.github.icenux.ccc.ui.SettingsActions
import io.github.icenux.ccc.ui.TerminalActions
import io.github.icenux.ccc.ui.TerminalScreen
import io.github.icenux.ccc.ui.ApprovalsScreen
import io.github.icenux.ccc.ui.ConversationActions
import io.github.icenux.ccc.ui.ConversationScreen
import io.github.icenux.ccc.ui.ConversationsActions
import io.github.icenux.ccc.ui.ConversationsScreen
import io.github.icenux.ccc.ui.TasksActions
import io.github.icenux.ccc.ui.PAGE_QUEUE
import io.github.icenux.ccc.ui.Screen
import io.github.icenux.ccc.ui.AppShell
import io.github.icenux.ccc.ui.ShellState
import io.github.icenux.ccc.ui.ShellActions
import io.github.icenux.ccc.ui.ConversationDetailScreen
import io.github.icenux.ccc.ui.DetailActions
import io.github.icenux.ccc.ui.SubagentRunScreen
import io.github.icenux.ccc.ui.NewConversationSheet
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import io.github.icenux.ccc.data.Language
import io.github.icenux.ccc.ui.SetupActions
import io.github.icenux.ccc.ui.SetupContent
import io.github.icenux.ccc.ui.SetupScreen
import io.github.icenux.ccc.ui.SetupState
import io.github.icenux.ccc.ui.theme.CccTheme

/** The longest export handed to the share sheet as text (characters; two bytes each in the intent). */
private const val SHARE_TEXT_LIMIT = 150_000

class MainActivity : ComponentActivity() {
    private val model: AppViewModel by viewModels()

    override fun attachBaseContext(newBase: android.content.Context) = super.attachBaseContext(Language.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Watching resumes whenever the app is opened (after an update or a force-stop nothing else restarts it).
        WatchService.sync(this)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        // The events stream only while the app is on screen.
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = model.setForeground(true)
            override fun onStop(owner: LifecycleOwner) = model.setForeground(false)
        })
        setContent {
            val effects by model.effects.collectAsStateWithLifecycle()
            CccTheme(effects) { App(model) }
        }
        openFrom(intent)
    }

    // A notification tapped: its conversation.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
    }

    private fun openFrom(intent: Intent?) {
        val id = intent?.getIntExtra(WatchService.EXTRA_CONVERSATION, -1) ?: -1
        if (id >= 0) {
            intent?.removeExtra(WatchService.EXTRA_CONVERSATION)
            model.openFromNotification(id)
        }
    }
}

@Composable
private fun App(model: AppViewModel) {
    val screens by model.screens.collectAsStateWithLifecycle()
    val home by model.home.collectAsStateWithLifecycle()
    val devices by model.devices.collectAsStateWithLifecycle()
    val invite by model.invite.collectAsStateWithLifecycle()
    val conversation by model.conversation.collectAsStateWithLifecycle()
    val overview by model.overview.collectAsStateWithLifecycle()
    val runsState by model.subagents.collectAsStateWithLifecycle()
    val newConversation by model.newConversation.collectAsStateWithLifecycle()
    val message by model.message.collectAsStateWithLifecycle()
    val search by model.search.collectAsStateWithLifecycle()
    val share by model.share.collectAsStateWithLifecycle()
    val tasks by model.tasks.collectAsStateWithLifecycle()
    val accounts by model.accounts.collectAsStateWithLifecycle()
    val agents by model.more.agents.collectAsStateWithLifecycle()
    val routines by model.more.routines.collectAsStateWithLifecycle()
    val pipelines by model.more.pipelines.collectAsStateWithLifecycle()
    val subagents by model.more.subagents.collectAsStateWithLifecycle()
    val notes by model.more.notes.collectAsStateWithLifecycle()
    val sessions by model.more.sessions.collectAsStateWithLifecycle()
    val analytics by model.more.analytics.collectAsStateWithLifecycle()
    val accountUsage by model.more.accountUsage.collectAsStateWithLifecycle()
    val cccSettings by model.more.settings.collectAsStateWithLifecycle()
    val terminal by model.more.terminal.collectAsStateWithLifecycle()
    val notifications by model.notifications.collectAsStateWithLifecycle()
    val alertKinds by model.alertKinds.collectAsStateWithLifecycle()
    val persistent by model.persistent.collectAsStateWithLifecycle()
    val listDetails by model.listDetails.collectAsStateWithLifecycle()
    val appUpdate by model.appUpdate.collectAsStateWithLifecycle()
    val updateOutcome by model.updateOutcome.collectAsStateWithLifecycle()
    val install by model.install.collectAsStateWithLifecycle()
    val newVersion by model.newVersion.collectAsStateWithLifecycle()
    val nameOf = { id: Int -> (home.conversations + home.archived).firstOrNull { it.id == id }?.name.orEmpty() }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    // An export: save it as a .md file (system file picker, no storage permission needed) or share it.
    var pending by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<io.github.icenux.ccc.data.Export?>(null) }
    val save = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        val export = pending
        if (uri != null && export != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(export.markdown.toByteArray()) }
            }
        }
        pending = null
    }
    // Android 13+: after signing in, the system asks once whether the app may notify; on a yes, watching starts.
    val askNotifications = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) model.setNotifications(true)
    }
    val loggedIn = screens.firstOrNull() != io.github.icenux.ccc.ui.Screen.Setup
    LaunchedEffect(loggedIn) {
        if (loggedIn && !model.notificationsAsked && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED) {
            model.notificationsAsked = true
            askNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    LaunchedEffect(share) {
        share?.let { export ->
            model.shared()
            pending = export
        }
    }
    pending?.let { export ->
        // Shared as text it travels inside the intent, which holds about a megabyte: a long conversation would
        // crash the app (TransactionTooLargeException) instead of opening the share sheet. It can still be saved.
        val shareable = export.markdown.length <= SHARE_TEXT_LIMIT
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pending = null },
            title = { androidx.compose.material3.Text(export.filename) },
            text = if (shareable) null else {
                { androidx.compose.material3.Text(androidx.compose.ui.res.stringResource(R.string.export_too_long)) }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { save.launch(export.filename) }) {
                    androidx.compose.material3.Text(androidx.compose.ui.res.stringResource(R.string.export_save))
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(enabled = shareable, onClick = {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/markdown"
                        putExtra(Intent.EXTRA_SUBJECT, export.filename)
                        putExtra(Intent.EXTRA_TITLE, export.filename)
                        putExtra(Intent.EXTRA_TEXT, export.markdown)
                    }
                    pending = null
                    try {
                        context.startActivity(Intent.createChooser(send, export.filename))
                    } catch (e: RuntimeException) {
                        // Nothing to share with, or the system refused the intent after all: say so, do not crash.
                        scope.launch { snackbar.showSnackbar(context.getString(R.string.export_share_failed)) }
                    }
                }) { androidx.compose.material3.Text(androidx.compose.ui.res.stringResource(R.string.export_share)) }
            },
        )
    }
    // The downloaded app: to the system installer — which first needs the one-time "install unknown apps" allowance.
    LaunchedEffect(install) {
        install?.let { apk ->
            model.installStarted()
            if (!context.packageManager.canRequestPackageInstalls()) {
                // Nothing may suspend before the settings screen opens: installStarted() above changes this
                // effect's key, so the effect is cancelled at its first suspension (a waiting snackbar here
                // meant the settings never opened and the update silently did nothing).
                model.installWaitsForPermission(apk)
                context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
                scope.launch { snackbar.showSnackbar(context.getString(R.string.app_allow_install)) }
                return@let
            }
            // Off the main thread (it copies the whole APK into the installer's session), and from the screen's
            // scope: this effect is cancelled at its first suspension, as said above.
            // A failure is reported by the installer itself (ApkInstaller.problem).
            scope.launch { ApkInstaller.installOffMain(context, apk) }
        }
    }
    // The system's "Install?" screen, opened from the app's own window (not from the receiver: MIUI blocks that).
    LaunchedEffect(Unit) { ApkInstaller.confirm.collect { context.startActivity(it) } }
    // Back from the "install unknown apps" settings: carry on with the download that waited for it.
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
        model.installPermissionChecked(context.packageManager.canRequestPackageInstalls(), context.getString(R.string.app_install_not_allowed))
    }
    LaunchedEffect(message) {
        message?.let {
            // messageShown() changes this effect's key, so the effect is cancelled at its first suspension — and
            // a snackbar shown from it went away the moment it appeared. The screen's own scope shows it whole.
            model.messageShown()
            scope.launch { snackbar.showSnackbar(it) }
        }
    }
    updateOutcome?.let { UpdateOutcomeDialog(it, model::updateOutcomeShown) }
    BackHandler(enabled = screens.size > 1) { model.back() }

    val effects by model.effects.collectAsStateWithLifecycle()
    val swipeTabs by model.swipeTabs.collectAsStateWithLifecycle()
    val servers by model.servers.collectAsStateWithLifecycle()
    val enterSends by model.enterSends.collectAsStateWithLifecycle()
    val top = screens.last()
    // The new-conversation sheet slides over the screen below it.
    val base = if (top == Screen.NewConversation && screens.size > 1) screens[screens.size - 2] else top
    val previousDepth = remember { androidx.compose.runtime.mutableIntStateOf(screens.size) }
    androidx.compose.runtime.SideEffect { previousDepth.intValue = screens.size }

    @Composable
    fun ScreenContent(screen: Screen) {
     when (screen) {
        Screen.Setup -> SetupScreen(
            state = SetupState(
                server = model.server,
                signedIn = screens.size > 1,
                listDetails = listDetails,
                devices = devices,
                invite = invite,
                currentServer = model.server,
                language = model.language,
            ),
            actions = SetupActions(
                listDetail = model::setListDetail,
                connect = model::connect,
                signOut = model::signOut,
                devices = model::loadDevices,
                scan = model::scanned,
                pair = model::pair,
                inviteDismissed = model::inviteDismissed,
                language = { model.setLanguage(it); (context as? android.app.Activity)?.recreate() },
            ),
            snackbar = snackbar,
            onBack = if (screens.size > 1) model::back else null,
        )
        Screen.AddServer -> SetupScreen(
            state = SetupState(server = "", signedIn = false, listDetails = listDetails, invite = invite),
            actions = SetupActions(
                listDetail = model::setListDetail,
                connect = model::connect,
                signOut = model::signOut,
                scan = model::scanned,
                pair = model::pair,
                inviteDismissed = model::inviteDismissed,
            ),
            snackbar = snackbar,
            onBack = model::back,
            adding = true,
        )
        Screen.Conversations -> if (home.unreachable && !home.loaded) {
            // The paired ccc doesn't answer and nothing was loaded (#72): the person decides instead of waiting.
            io.github.icenux.ccc.ui.ServerUnreachable(
                server = model.server,
                onRetry = model::retryServer,
                onChangeServer = model::changeServer,
            )
        } else ConversationsScreen(
            state = home,
            listDetails = listDetails,
            newVersion = newVersion,
            snackbar = snackbar,
            sessions = sessions,
            appUpdate = appUpdate,
            routines = routines,
            search = search,
            actions = ConversationsActions(
                open = { model.open(Screen.Conversation(it)) },
                openQueue = { model.open(Screen.ConversationDetail(it)) },
                openTasks = { model.open(Screen.ConversationDetail(it, PAGE_QUEUE)) },
                addTask = model::addTaskTo,
                decide = model::decide,
                new = { model.open(Screen.NewConversation) },
                refresh = model::pullToRefresh,
                search = model::search,
                tab = model::showTab,
                archiveNotes = { model.goTo(Screen.NotesArchive) },
                openAnalytics = { model.open(Screen.Analytics) }.takeIf { home.me.admin },
                filter = model::setFilter,
                filterState = model::toggleFilterState,
                updateApp = model::updateApp,
                nextWaiting = model::openNextWaiting,
                renameGroup = model::renameGroup,
                deleteGroup = model::deleteGroup,
                routines = { model.open(Screen.Routines) },
                enableRoutine = model.more::enableRoutine,
                promptSession = { id, prompt, then -> model.more.promptSession(id, prompt, context.getString(R.string.prompt_queued), then) },
                applyUpdate = model::applyUpdate,
                restartCcc = model::restartCcc,
                archive = model::archive,
                delete = model::delete,
            ),
        )
        is Screen.Conversation -> conversation?.takeIf { it.id == screen.id }?.let {
          // The chat's pictures come from ccc (#113).
          io.github.icenux.ccc.ui.ProvideImages(io.github.icenux.ccc.ui.ImageSource(screen.id, model::image)) {
            ConversationScreen(
                state = it,
                presets = home.promptPresets,
                ownGroups = home.ownGroups,
                enterSends = enterSends,
                snackbar = snackbar,
                drafts = model.drafts,
                actions = ConversationActions(
                    back = model::back,
                    send = model::send,
                    sendNow = model::sendNow,
                    retry = model::retry,
                    loadOlder = model::loadOlder,
                    decide = model::decide,
                    archive = { archived -> model.archive(screen.id, archived) },
                    delete = { model.delete(screen.id) },
                    setGroup = { name -> model.setGroup(screen.id, name) },
                    rename = { name -> model.rename(screen.id, name) },
                    export = { model.export(screen.id) },
                    usePreset = model::usePreset,
                    mention = model::mention,
                    tasks = { model.open(Screen.ConversationDetail(screen.id, PAGE_QUEUE)) },
                    agents = { model.open(Screen.Agents(screen.id)) },
                    terminal = { model.open(Screen.Terminal(screen.id)) },
                    answerPrompt = model::answerPrompt,
                    peekUsage = model::peekUsage,
                    connectStatusline = model::connectStatusline,
                    sendImages = model::sendImages,
                    loadCommands = model::loadCommands,
                ),
            )
          }
        }
        is Screen.Agents -> agents?.takeIf { it.id == screen.id }?.let {
            val more = model.more
            AgentsScreen(
                state = it,
                name = nameOf(screen.id),
                firstTab = screen.tab,
                snackbar = snackbar,
                actions = AgentsActions(
                    back = model::back,
                    review = more::requestReview,
                    stopReview = more::stopReview,
                    applyReview = more::applyReview,
                    goal = more::startGoal,
                    stopGoal = more::stopGoal,
                    workflow = more::startWorkflow,
                    answer = more::answerWorkflow,
                    stopWorkflow = more::stopWorkflow,
                    openChat = { model.open(Screen.Conversation(screen.id)) },
                ),
            )
        }
        Screen.Routines -> RoutinesScreen(
            state = routines,
            conversations = home.conversations,
            snackbar = snackbar,
            actions = RoutinesActions(
                back = model::back,
                save = model.more::saveRoutine,
                delete = model.more::deleteRoutine,
                enable = model.more::enableRoutine,
                run = model.more::runRoutine,
            ),
        )
        Screen.Pipelines, is Screen.Pipeline, is Screen.PipelineRun -> {
            val actions = PipelinesActions(
                back = model::back,
                open = { model.open(Screen.Pipeline(it)) },
                openRun = { model.open(Screen.PipelineRun(it)) },
                run = model.more::runPipeline,
                stop = model.more::stopPipelineRun,
                answer = model.more::answerPipelineRun,
            )
            when (screen) {
                is Screen.Pipeline -> PipelineScreen(pipelines, screen.name, snackbar, actions)
                is Screen.PipelineRun -> PipelineRunScreen(pipelines, screen.id, snackbar, actions)
                else -> PipelinesScreen(pipelines, snackbar, actions)
            }
        }
        Screen.Subagents -> SubagentsScreen(
            state = subagents,
            folders = home.conversations.distinctBy { it.path }.map { it.path to "${it.name} · ${it.path}" },
            snackbar = snackbar,
            actions = SubagentsActions(
                back = model::back,
                folder = model.more::loadSubagents,
                edit = model.more::editSubagent,
                closeEdit = model.more::closeSubagent,
                save = model.more::saveSubagent,
                create = { agent, then -> model.more.createSubagent(agent, context.getString(R.string.subagent_restart), then) },
                delete = model.more::deleteSubagent,
                prompt = model.more::subagentPrompt,
            ),
        )
        Screen.Notes, Screen.NotesArchive -> NotesScreen(
            state = notes,
            snackbar = snackbar,
            actions = NotesActions(
                back = model::back,
                search = model.more::loadNotes,
                open = model.more::openNote,
                create = model.more::newNote,
                close = model.more::closeNote,
                save = { note, content, then -> model.more.saveNote(note, content, { name -> context.getString(R.string.note_conflict_saved, name) }, then) },
                rename = model.more::renameNote,
                delete = model.more::deleteNote,
                archive = model.more::archiveNote,
                archiveConversations = { model.goTo(io.github.icenux.ccc.ui.HomeTab.ARCHIVE) },
            ),
        )
        Screen.Analytics -> AnalyticsScreen(
            state = analytics,
            usage = home.usage,
            accounts = accountUsage,
            snackbar = snackbar,
            onBack = model::back,
            onMonth = { year, month -> model.more.loadAnalytics(year, month) },
            onArchive = { model.more.archiveAnalytics(context.getString(R.string.archived_months)) },
        )
        Screen.CccSettings -> CccSettingsScreen(
            language = model.language,
            onLanguage = { model.setLanguage(it); (context as? android.app.Activity)?.recreate() },
            notifications = notifications,
            alertKinds = alertKinds,
            persistent = persistent,
            effects = effects,
            enterSends = enterSends,
            swipeTabs = swipeTabs,
            admin = home.me.admin,
            connection = {
                SetupContent(
                    Modifier.fillMaxWidth(),
                    SetupState(
                        server = model.server,
                        signedIn = true,
                        listDetails = listDetails,
                        devices = devices,
                        invite = invite,
                        currentServer = model.server,
                        servers = servers,
                    ),
                    SetupActions(
                        listDetail = model::setListDetail,
                        connect = model::connect,
                        signOut = model::signOut,
                        devices = model::loadDevices,
                        scan = model::scanned,
                        pair = model::pair,
                        inviteDismissed = model::inviteDismissed,
                        switchServer = model::switchServer,
                        forgetServer = model::forgetServer,
                        addServer = model::addServer,
                    ),
                    showLanguage = false,
                )
            },
            state = cccSettings,
            presets = home.promptPresets,
            snackbar = snackbar,
            actions = SettingsActions(
                back = model::back,
                save = { changes, then -> model.more.changeSettings(changes, context.getString(R.string.settings_saved), then) },
                action = { model.more.settingsAction(it, context.getString(R.string.done)) },
                savePresets = model::savePromptPresets,
                deleteLaunchPreset = model.more::deleteLaunchPreset,
                notifications = model::setNotifications,
                alertKinds = model::setAlertKinds,
                persistent = model::setPersistent,
                effects = model::setEffects,
                enterSends = model::setEnterSends,
                swipeTabs = model::setSwipeTabs,
            ),
        )
        is Screen.Terminal -> terminal?.takeIf { it.id == screen.id }?.let {
            TerminalScreen(
                state = it,
                name = nameOf(screen.id),
                snackbar = snackbar,
                actions = TerminalActions(
                    back = model::back,
                    paste = model.more::terminalPaste,
                    keys = model.more::terminalKeys,
                    type = model.more::terminalType,
                ),
                drafts = model.drafts,
            )
        }
        Screen.Approvals -> ApprovalsScreen(
            permissions = home.permissions,
            snackbar = snackbar,
            onBack = model::back,
            onOpen = { model.open(Screen.Conversation(it)) },
            onDecide = model::decide,
        )
        Screen.NewConversation -> Unit
        is Screen.ConversationDetail -> ConversationDetailScreen(
            conversation = (home.conversations + home.archived).firstOrNull { it.id == screen.id },
            permissions = home.permissions.filter { it.conversationId == screen.id },
            overview = overview?.takeIf { it.id == screen.id }?.overview,
            subagentRuns = overview?.takeIf { it.id == screen.id }?.subagents,
            tasks = tasks?.takeIf { it.id == screen.id }?.tasks,
            snackbar = snackbar,
            runs = runsState?.takeIf { it.id == screen.id },
            firstPage = screen.page,
            actions = DetailActions(
                back = model::back,
                chat = { model.open(Screen.Conversation(screen.id)) },
                goal = { model.open(Screen.Agents(screen.id, 1)) },
                openRun = { model.open(Screen.SubagentRunDetail(screen.id, it.id)) },
                decide = model::decide,
                tasks = TasksActions(
                    add = model::addTask,
                    edit = model::editTask,
                    remove = model::removeTask,
                    move = model::moveTask,
                    paused = model::setPaused,
                    autoContinue = model::setAutoContinue,
                    switchAccount = model::setSwitchAccount,
                ),
                pageShown = model::detailPage,
                moveToAccount = model::moveToAccount,
            ),
            accounts = accounts,
        )
        is Screen.SubagentRunDetail -> SubagentRunScreen(
            conversationName = (home.conversations + home.archived).firstOrNull { it.id == screen.id }?.name.orEmpty(),
            state = runsState?.takeIf { it.id == screen.id && it.runId == screen.agentId },
            onBack = model::back,
            onOpenRun = { model.open(Screen.SubagentRunDetail(screen.id, it)) },
        )
     }
    }

    AppShell(
        state = ShellState(
            screen = base,
            home = home,
            server = model.server,
            liveSessions = sessions?.size,
            swipeTabs = swipeTabs,
            servers = servers,
        ),
        actions = ShellActions(
            tab = { model.goTo(it) },
            screen = { model.goTo(it) },
            switchServer = model::switchServer,
            addServer = model::addServer,
        ),
    ) {
        androidx.compose.animation.AnimatedContent(
            targetState = base,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                val forward = screens.size >= previousDepth.intValue
                val shift = if (forward) 1 else -1
                (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220)) +
                    androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(220)) { it / 14 * shift })
                    .togetherWith(
                        androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(160)) +
                            androidx.compose.animation.slideOutHorizontally(androidx.compose.animation.core.tween(160)) { -it / 14 * shift },
                    )
            },
            label = "screens",
            // Turning a page of a conversation's overview is no new screen (no transition, its pager stays).
            contentKey = { (it as? Screen.ConversationDetail)?.copy(page = 0) ?: it },
        ) { screen -> ScreenContent(screen) }
        if (top == Screen.NewConversation) {
            NewConversationSheet(
                state = newConversation,
                snackbar = snackbar,
                onBack = model::back,
                onLoadSessions = model::loadSessions,
                onLoadMcpServers = model::loadMcpServers,
                onLoadAgents = model::loadAgents,
                onAccount = model::chooseAccount,
                onCreate = model::create,
            )
        }
    }
}
