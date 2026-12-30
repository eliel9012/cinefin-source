package meulab.cinelume.ui.shell

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.*
import androidx.navigation.toRoute
import meulab.cinelume.R
import meulab.cinelume.feature.detail.DetailScreen
import meulab.cinelume.feature.home.HomeScreen
import meulab.cinelume.feature.library.LibrariesScreen
import meulab.cinelume.feature.library.LibraryScreen
import meulab.cinelume.feature.music.*
import meulab.cinelume.feature.offline.OfflineScreen
import meulab.cinelume.feature.player.PlayerScreen
import meulab.cinelume.feature.search.SearchScreen
import meulab.cinelume.feature.settings.SettingsScreen
import meulab.cinelume.ui.theme.metrics

private class Tab(val route: Any, val label: Int, val icon: ImageVector)

private val tabs = listOf(
    Tab(HomeRoute, R.string.common_home, Icons.Rounded.Home),
    Tab(LibrariesRoute, R.string.common_libraries, Icons.Rounded.VideoLibrary),
    Tab(MusicRoute, R.string.common_music, Icons.Rounded.MusicNote),
    Tab(OfflineRoute, R.string.common_offline, Icons.Rounded.DownloadForOffline),
    Tab(SearchRoute, R.string.common_search, Icons.Rounded.Search),
)

/** Bottom bar on phones, side rail on tablets. The player and Now Playing take the whole window. */
@Composable
fun Shell(nav: NavHostController = rememberNavController()) {
    val entry by nav.currentBackStackEntryAsState()
    val destination = entry?.destination
    val fullScreen = destination?.hasRoute<PlayerRoute>() == true || destination?.hasRoute<NowPlayingRoute>() == true
    val compact = metrics().compact
    val selected = tabs.firstOrNull { t -> destination?.hierarchy?.any { it.hasRoute(t.route::class) } == true }
    // Keep the last tab highlighted while a detail screen is on top.
    var lastTab by remember { mutableStateOf<Any>(HomeRoute) }
    LaunchedEffect(selected) { selected?.let { lastTab = it.route } }
    val go: (Any) -> Unit = { route ->
        if (route == lastTab && selected == null) nav.popBackStack(route, false)
        else {
            // Set here too: a tab can come back with a detail screen on top.
            lastTab = route
            nav.navigate(route) {
                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            if (!fullScreen) Column {
                MiniPlayer(onOpen = { nav.navigate(NowPlayingRoute) { launchSingleTop = true } })
                if (compact) NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    tabs.forEach { t ->
                        NavigationBarItem(
                            selected = t.route == lastTab, onClick = { go(t.route) }, icon = { Icon(t.icon, null) },
                            // "Bibliothèques" and "Sin conexión" shrink to fit a narrow phone.
                            label = {
                                Text(
                                    stringResource(t.label), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    autoSize = TextAutoSize.StepBased(8.sp, 12.sp, 0.5.sp),
                                )
                            },
                        )
                    }
                }
            }
        },
    ) { padding ->
        Row(Modifier.padding(padding).consumeWindowInsets(padding)) {
            if (!compact && !fullScreen) SideRail(
                lastTab, go, settings = destination?.hasRoute<SettingsRoute>() == true,
                onSettings = { nav.navigate(SettingsRoute) { launchSingleTop = true } },
            )
            NavHost(nav, HomeRoute, Modifier.weight(1f).fillMaxHeight()) {
                composable<HomeRoute> { HomeScreen(nav) }
                composable<LibrariesRoute> { LibrariesScreen(nav) }
                composable<LibraryRoute> { LibraryScreen(nav, it.toRoute()) }
                composable<SearchRoute> { SearchScreen(nav) }
                composable<DetailRoute> { DetailScreen(nav, it.toRoute<DetailRoute>().id) }
                composable<SettingsRoute> { SettingsScreen(nav) }
                composable<OfflineRoute> { OfflineScreen(nav) }
                composable<MusicRoute> { MusicScreen(nav) }
                composable<AlbumRoute> { AlbumScreen(nav, it.toRoute<AlbumRoute>().id) }
                composable<ArtistRoute> { ArtistScreen(nav, it.toRoute<ArtistRoute>().id) }
                composable<PlaylistRoute> { PlaylistScreen(nav, it.toRoute<PlaylistRoute>().id) }
                composable<NowPlayingRoute> { NowPlayingScreen(nav) }
                composable<PlayerRoute> { PlayerScreen(nav, it.toRoute()) }
            }
        }
    }
}

/** Six items with labels need about 480 dp: a phone on its side drops the labels and can scroll. */
@Composable
private fun SideRail(lastTab: Any, go: (Any) -> Unit, settings: Boolean, onSettings: () -> Unit) {
    NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        BoxWithConstraints(Modifier.fillMaxHeight()) {
            val short = maxHeight < 520.dp
            @Composable
            fun item(selected: Boolean, icon: ImageVector, label: Int, onClick: () -> Unit) {
                val text = stringResource(label)
                NavigationRailItem(
                    selected, onClick, { Icon(icon, if (short) text else null) },
                    label = if (short) null else { { Text(text) } },
                )
            }
            Column(
                Modifier.verticalScroll(rememberScrollState()).heightIn(min = maxHeight),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                if (!short) Spacer(Modifier)
                Column { tabs.forEach { t -> item(!settings && t.route == lastTab, t.icon, t.label) { go(t.route) } } }
                item(settings, Icons.Rounded.Settings, R.string.common_settings, onSettings)
            }
        }
    }
}
