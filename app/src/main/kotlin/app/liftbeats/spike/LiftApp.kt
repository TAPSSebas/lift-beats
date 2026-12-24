package app.liftbeats.spike

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.liftbeats.connect.ConnectActions
import app.liftbeats.connect.ConnectScreen
import app.liftbeats.connect.ConnectState
import app.liftbeats.connect.RoomStrip
import app.liftbeats.design.LiftIcons
import app.liftbeats.design.Space
import app.liftbeats.design.VoiceWave
import app.liftbeats.music.*
import app.liftbeats.settings.SettingsActions
import app.liftbeats.settings.SettingsScreen
import app.liftbeats.settings.SettingsState

private enum class Tab(val route: String, val label: String, val icon: ImageVector) {
    MUSIC("music", "Music", LiftIcons.Music),
    CONNECT("connect", "Connect", LiftIcons.Connect),
    SETTINGS("settings", "Settings", LiftIcons.Settings),
}

private const val GROUP = "music/{group}/{name}"
private const val PLAYER = "player"

private fun NavHostController.openTab(tab: Tab) = navigate(tab.route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
fun LiftApp(
    library: Library, now: NowPlaying?, connect: ConnectState, settings: SettingsState,
    friendLevel: () -> Float, music: MusicActions, room: ConnectActions, options: SettingsActions,
    notice: String?, onNoticeSeen: () -> Unit, linkOpened: Boolean, onLinkAnswer: (Boolean) -> Unit,
) {
    val nav = rememberNavController()
    val route = nav.currentBackStackEntryAsState().value?.destination?.route
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(notice) {
        if (notice != null) {
            snackbar.showSnackbar(notice, withDismissAction = true, duration = SnackbarDuration.Long)
            onNoticeSeen()
        }
    }
    if (linkOpened) LinkDialog(connect.active) { yes ->
        onLinkAnswer(yes)
        if (yes) nav.openTab(Tab.CONNECT)
    }
    Scaffold(
        topBar = {
            // Stays for the whole session, so the page does not jump with every sentence.
            if (connect.active) VoiceWave(connect.friendTalking, friendLevel, Modifier.statusBarsPadding().padding(horizontal = Space.screen))
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (route != PLAYER) Column {
                Column(Modifier.padding(horizontal = Space.m, vertical = Space.xs), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    if (connect.active && route != Tab.CONNECT.route) RoomStrip(connect, { nav.openTab(Tab.CONNECT) })
                    if (now != null) MiniPlayer(now, music, { nav.navigate(PLAYER) { launchSingleTop = true } })
                }
                NavigationBar(containerColor = MaterialTheme.colorScheme.background) {
                    Tab.entries.forEach { tab ->
                        val selected = route == tab.route || (tab == Tab.MUSIC && route == GROUP)
                        NavigationBarItem(
                            // Tapping Music inside an album goes back to the list.
                            selected, { if (selected) nav.popBackStack(tab.route, false) else nav.openTab(tab) },
                            { Icon(tab.icon, null) }, label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding), Alignment.TopCenter) {
            NavHost(nav, Tab.MUSIC.route, Modifier.widthIn(max = 640.dp)) {
                composable(Tab.MUSIC.route) {
                    MusicScreen(library, music, { g, name -> nav.navigate("music/${g.name}/${Uri.encode(name)}") { launchSingleTop = true } })
                }
                composable(GROUP) { entry ->
                    val args = requireNotNull(entry.arguments)
                    GroupScreen(library, Group.valueOf(args.getString("group")!!), args.getString("name")!!, music, { nav.popBackStack() })
                }
                composable(Tab.CONNECT.route) { ConnectScreen(connect, room, Modifier.imePadding()) }
                composable(Tab.SETTINGS.route) { SettingsScreen(settings, options) }
                composable(PLAYER) {
                    if (now != null) PlayerScreen(now, music, { nav.popBackStack() })
                    // After Android restarts the app there may be no song to show.
                    else LaunchedEffect(Unit) { nav.popBackStack() }
                }
            }
        }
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
