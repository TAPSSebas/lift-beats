package app.liftbeats.spike

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.liftbeats.connect.ConnectActions
import app.liftbeats.connect.ConnectScreen
import app.liftbeats.connect.ConnectState
import app.liftbeats.connect.JoinDialogs
import app.liftbeats.connect.RoomStrip
import app.liftbeats.connect.TalkScreen
import app.liftbeats.design.Buzz
import app.liftbeats.design.LiftIcons
import app.liftbeats.design.LocalBuzz
import app.liftbeats.design.Space
import app.liftbeats.design.VoiceWave
import app.liftbeats.design.isLowWindow
import app.liftbeats.design.safeEdges
import app.liftbeats.design.safeSides
import app.liftbeats.library.Group
import app.liftbeats.music.*
import app.liftbeats.settings.SettingsActions
import app.liftbeats.settings.SettingsScreen
import app.liftbeats.settings.SettingsState
import app.liftbeats.settings.Stats
import app.liftbeats.settings.StatsScreen
import app.liftbeats.train.*

private enum class Tab(val route: String, val label: String, val icon: ImageVector) {
    MUSIC("music", "Music", LiftIcons.Music),
    TRAIN("train", "Train", LiftIcons.Dumbbell),
    CONNECT("connect", "Connect", LiftIcons.Connect),
    SETTINGS("settings", "Settings", LiftIcons.Settings),
}

private const val WORKOUT = "train/now"
private const val GROUP = "music/{group}/{name}"
private const val PLAYLIST = "playlist/{id}"
private const val PLAYER = "player"
private const val QUEUE = "queue"
private const val STATS = "stats"
private const val SPOTIFY = "spotify"

/** Only the page in front may lead somewhere, so a page that is already leaving cannot take the next one with it. */
private fun trainNav(nav: NavHostController, from: NavBackStackEntry) = object : TrainNav {
    private fun go(route: String) = nav.navigate(route) { launchSingleTop = true }
    override fun plan(id: Long) = go("train/plan/$id")
    override fun active() = go(WORKOUT)
    override fun history() = go("train/history")
    override fun workout(id: Long) = go("train/done/$id")
    override fun records() = go("train/records")
    override fun exercise(id: String) = go("train/exercise/$id")
    override fun board() = go("train/board")
    override fun pick(plan: Long?) = go("train/pick/${plan ?: 0}")
    override fun back() { if (nav.currentBackStackEntry == from) nav.popBackStack() }
}

private fun NavHostController.openTab(tab: Tab) = navigate(tab.route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
fun LiftApp(
    music: MusicState, musicActions: MusicActions, connect: ConnectState, room: ConnectActions, friendLevel: () -> Float,
    settings: SettingsState, options: SettingsActions,
    stats: Stats, today: Long, onClearStats: () -> Unit,
    train: TrainState, training: TrainActions,
    notice: String?, onNoticeSeen: () -> Unit, linkOpened: Boolean, onLinkAnswer: (Boolean) -> Unit,
) {
    val nav = rememberNavController()
    val route = nav.currentBackStackEntryAsState().value?.destination?.route
    val snackbar = remember { SnackbarHostState() }
    // The bar shows whichever player was used last.
    var spotifyInFront by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(music.spotify.playing, music.player.playing) {
        if (music.player.playing) spotifyInFront = false else if (music.spotify.playing) spotifyInFront = true
    }
    val openSpotify = { nav.navigate(SPOTIFY) { launchSingleTop = true } }
    // Felt when someone joins, so nobody has to watch the screen for it.
    val buzz = LocalBuzz.current
    var people by remember { mutableIntStateOf(connect.members.size) }
    LaunchedEffect(connect.members.size) {
        if (connect.members.size > people) buzz(Buzz.DONE)
        people = connect.members.size
    }
    LaunchedEffect(notice) {
        if (notice != null) {
            snackbar.showSnackbar(notice, withDismissAction = true, duration = if (notice.length > 60) SnackbarDuration.Long else SnackbarDuration.Short)
            onNoticeSeen()
        }
    }
    if (linkOpened) LinkDialog(connect.active) { yes ->
        onLinkAnswer(yes)
        if (yes) nav.openTab(Tab.CONNECT)
    }
    JoinDialogs(connect, room)
    if (connect.active && connect.pushOnly) {
        BackHandler {} // Too easy to do by accident. Sliding is the way out.
        HideBars()
        TalkScreen(connect, room::hold, friendLevel, { room.bigButton(false) })
        return
    }
    Scaffold(
        topBar = {
            // Stays for the whole session, so the page does not jump with every sentence.
            if (connect.active) VoiceWave(connect.friendTalking, friendLevel, Modifier.statusBarsPadding().windowInsetsPadding(safeSides).padding(horizontal = Space.screen))
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            val bars = @Composable { modifier: Modifier ->
                Column(modifier.padding(horizontal = Space.m, vertical = Space.xs), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    if (connect.active && route != Tab.CONNECT.route) RoomStrip(connect, { nav.openTab(Tab.CONNECT) }, onMute = room::mute)
                    if (route != WORKOUT && route != Tab.TRAIN.route) WorkoutStrip(train) { nav.openTab(Tab.TRAIN); nav.navigate(WORKOUT) { launchSingleTop = true } }
                    if ((spotifyInFront || music.player.song == null) && music.spotify.title != null) {
                        if (route != SPOTIFY) SpotifyBar(music.spotify, musicActions, openSpotify)
                    }
                    else if (music.player.song != null) MiniPlayer(music.player, musicActions, { nav.navigate(PLAYER) { launchSingleTop = true } })
                }
            }
            val tabs = @Composable { modifier: Modifier ->
                NavigationBar(modifier, containerColor = MaterialTheme.colorScheme.background) {
                    Tab.entries.forEach { tab ->
                        val selected = route == tab.route || (tab == Tab.MUSIC && (route == GROUP || route == PLAYLIST)) || (tab == Tab.TRAIN && route?.startsWith("train/") == true) || (tab == Tab.SETTINGS && route == STATS)
                        NavigationBarItem(
                            // Tapping Music inside an album goes back to the list.
                            selected, { if (selected) nav.popBackStack(tab.route, false) else nav.openTab(tab) },
                            { Icon(tab.icon, null) }, label = { Text(tab.label) },
                        )
                    }
                }
            }
            if (route == PLAYER || route == QUEUE) Unit
            else if (isLowWindow()) Row(Modifier.windowInsetsPadding(safeSides), verticalAlignment = Alignment.CenterVertically) { bars(Modifier.weight(1f)); tabs(Modifier.width(300.dp)) }
            else Column(Modifier.windowInsetsPadding(safeSides)) { bars(Modifier); tabs(Modifier) }
        },
        contentWindowInsets = safeEdges,
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding), Alignment.TopCenter) {
            NavHost(nav, Tab.MUSIC.route, Modifier.widthIn(max = 640.dp)) {
                composable(Tab.MUSIC.route) {
                    MusicScreen(
                        music, musicActions, { g, name -> nav.navigate("music/${g.name}/${Uri.encode(name)}") { launchSingleTop = true } },
                        { id -> nav.navigate("playlist/$id") { launchSingleTop = true } }, onSpotify = openSpotify,
                    )
                }
                composable(GROUP) { entry ->
                    val args = requireNotNull(entry.arguments)
                    GroupScreen(music, Group.valueOf(args.getString("group")!!), args.getString("name")!!, musicActions, { nav.popBackStack() })
                }
                composable(PLAYLIST) { entry ->
                    PlaylistScreen(music, entry.arguments?.getString("id")?.toLongOrNull() ?: -1, musicActions, { nav.popBackStack(Tab.MUSIC.route, false) })
                }
                composable(Tab.CONNECT.route) { ConnectScreen(connect, room, Modifier.imePadding(), { nav.openTab(Tab.MUSIC) }) }
                composable(Tab.SETTINGS.route) { SettingsScreen(settings, options, onStats = { nav.navigate(STATS) { launchSingleTop = true } }, onSpotify = openSpotify) }
                composable(STATS) { StatsScreen(stats, today, onClearStats, { nav.popBackStack(STATS, true) }) }
                composable(SPOTIFY) { SpotifyScreen(music.spotify, musicActions, { nav.popBackStack(SPOTIFY, true) }) }
                composable(Tab.TRAIN.route) { TrainScreen(train, training, remember { trainNav(nav, it) }) }
                composable(WORKOUT) { ActiveScreen(train, training, remember { trainNav(nav, it) }) }
                composable("train/plan/{id}") { PlanScreen(train, it.long("id"), training, remember { trainNav(nav, it) }, Modifier.imePadding()) }
                composable("train/pick/{id}") { PickScreen(train, it.long("id").takeIf { id -> id != 0L }, training, remember { trainNav(nav, it) }, Modifier.imePadding()) }
                composable("train/history") { HistoryScreen(train, remember { trainNav(nav, it) }) }
                composable("train/done/{id}") { WorkoutScreen(train, it.long("id"), training, remember { trainNav(nav, it) }) }
                composable("train/records") { RecordsScreen(train, remember { trainNav(nav, it) }) }
                composable("train/exercise/{id}") { ExerciseScreen(train, it.arguments?.getString("id").orEmpty(), remember { trainNav(nav, it) }) }
                composable("train/board") { BoardScreen(train, training, remember { trainNav(nav, it) }) }
                composable(PLAYER) {
                    PlayerScreen(music.player, musicActions, { nav.navigate(QUEUE) { launchSingleTop = true } }, { nav.popBackStack(PLAYER, true) })
                }
                composable(QUEUE) { QueueScreen(music.player, musicActions, { nav.popBackStack(QUEUE, true) }) }
            }
        }
    }
}

private fun NavBackStackEntry.long(name: String) = arguments?.getString(name)?.toLongOrNull() ?: 0L

/** Leaves the whole screen to the app. Swiping from the edge still shows Android's bars for a moment. */
@Composable
private fun HideBars() {
    val view = LocalView.current
    DisposableEffect(view) {
        val bars = (view.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view) }
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { bars?.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

/** Always ask: anyone can send a link, and joining lets the others hear you once you talk. */
@Composable
private fun LinkDialog(inRoom: Boolean, onAnswer: (Boolean) -> Unit) = AlertDialog(
    onDismissRequest = { onAnswer(false) },
    title = { Text("Join this room?") },
    text = {
        Text(
            if (inRoom) "Leave your current room first, then open the link again."
            else "Only join if you know who sent the link. You need to be near each other.",
        )
    },
    confirmButton = { TextButton({ onAnswer(!inRoom) }) { Text(if (inRoom) "OK" else "Join") } },
    dismissButton = { if (!inRoom) TextButton({ onAnswer(false) }) { Text("Cancel") } },
)
