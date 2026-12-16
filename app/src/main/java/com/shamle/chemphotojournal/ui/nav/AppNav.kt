package com.shamle.chemphotojournal.ui.nav

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.shamle.chemphotojournal.data.db.TargetType
import com.shamle.chemphotojournal.data.repo.ProjectRepository
import com.shamle.chemphotojournal.ui.capture.ActiveSessionScreen
import com.shamle.chemphotojournal.ui.capture.CaptureSetupScreen
import com.shamle.chemphotojournal.ui.compounds.CompoundsScreen
import com.shamle.chemphotojournal.ui.history.HistoryScreen
import com.shamle.chemphotojournal.ui.home.HomeScreen
import com.shamle.chemphotojournal.ui.journal.JournalScreen
import com.shamle.chemphotojournal.ui.onboarding.OnboardingScreen
import com.shamle.chemphotojournal.ui.photo.PhotoDetailScreen
import com.shamle.chemphotojournal.ui.recycle.RecycleScreen
import com.shamle.chemphotojournal.ui.search.SearchScreen
import com.shamle.chemphotojournal.ui.settings.FieldEditScreen
import com.shamle.chemphotojournal.ui.settings.ParametersScreen
import com.shamle.chemphotojournal.ui.settings.SettingsScreen
import com.shamle.chemphotojournal.ui.settings.TemplateScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

object Routes {
    const val ONBOARDING = "onboarding"
    const val HOME = "home"
    const val COMPOUNDS = "compounds"
    const val SEARCH = "search"
    const val SETTINGS = "settings"
    const val PARAMETERS = "settings/parameters"
    const val TEMPLATE = "settings/template"
    const val FIELD = "settings/field/{fieldId}"
    const val SETUP = "setup?compoundId={compoundId}&fromSession={fromSession}"
    const val SESSION = "session/{sessionId}"
    const val PHOTO = "photo/{photoId}"
    const val JOURNAL = "journal"
    const val HISTORY = "history/{entityType}/{entityId}"
    const val RECYCLE = "recycle"

    fun setup(compoundId: Long? = null, fromSession: Long? = null) =
        "setup?compoundId=${compoundId ?: -1}&fromSession=${fromSession ?: -1}"
    fun session(id: Long) = "session/$id"
    fun photo(id: Long) = "photo/$id"
    fun field(id: Long) = "settings/field/$id"
    /** entityType is one of PROJECT, COMPOUND, SESSION, PHOTO, JOURNAL. */
    fun history(entityType: String, entityId: Long) = "history/$entityType/$entityId"
}

sealed interface StartState {
    data object Loading : StartState
    data object NeedsProject : StartState
    data object Ready : StartState
}

@HiltViewModel
class RootViewModel @Inject constructor(projects: ProjectRepository) : ViewModel() {
    val start = projects.currentProjectId
        .map { if (it == null) StartState.NeedsProject else StartState.Ready }
        .stateIn(viewModelScope, SharingStarted.Eagerly, StartState.Loading)
}

private data class TopLevel(val route: String, val label: String, val selected: ImageVector, val unselected: ImageVector)

private val topLevel = listOf(
    TopLevel(Routes.HOME, "Home", Icons.Filled.Home, Icons.Outlined.Home),
    TopLevel(Routes.COMPOUNDS, "Compounds", Icons.Filled.Science, Icons.Outlined.Science),
    TopLevel(Routes.SEARCH, "Search", Icons.Filled.Search, Icons.Outlined.Search),
    TopLevel(Routes.SETTINGS, "Settings", Icons.Filled.Settings, Icons.Outlined.Settings),
)

@Composable
fun AppRoot(vm: RootViewModel = hiltViewModel()) {
    val start by vm.start.collectAsStateWithLifecycle()
    when (start) {
        StartState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        StartState.NeedsProject -> AppNavHost(Routes.ONBOARDING)
        StartState.Ready -> AppNavHost(Routes.HOME)
    }
}

@Composable
private fun AppNavHost(startRoute: String) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val showBar = topLevel.any { it.route == currentRoute }

    Scaffold(
        bottomBar = {
            if (showBar) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                    for (item in topLevel) {
                        val selected = backStack?.destination?.hierarchy?.any { it.route == item.route } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = { nav.navigateTopLevel(item.route) },
                            icon = { Icon(if (selected) item.selected else item.unselected, null) },
                            label = { Text(item.label) },
                        )
                    }
                }
            }
        },
    ) { scaffoldPadding ->
        // Top-level screens draw their own top bars; they only need room for the bottom bar.
        val padding = PaddingValues(bottom = scaffoldPadding.calculateBottomPadding())
        NavHost(nav, startDestination = startRoute, modifier = Modifier.fillMaxSize()) {
            composable(Routes.ONBOARDING) {
                OnboardingScreen(onDone = {
                    nav.navigate(Routes.HOME) { popUpTo(Routes.ONBOARDING) { inclusive = true } }
                })
            }
            composable(Routes.HOME) {
                HomeScreen(
                    contentPadding = padding,
                    onStartCapture = { nav.navigate(Routes.setup()) },
                    onOpenSession = { nav.navigate(Routes.session(it)) },
                    onOpenCompounds = { nav.navigateTopLevel(Routes.COMPOUNDS) },
                    onCaptureCompound = { nav.navigate(Routes.setup(compoundId = it)) },
                    onSearch = { nav.navigateTopLevel(Routes.SEARCH) },
                    onOpenJournal = { nav.navigate(Routes.JOURNAL) },
                )
            }
            composable(Routes.COMPOUNDS) {
                CompoundsScreen(
                    contentPadding = padding,
                    onCapture = { nav.navigate(Routes.setup(compoundId = it)) },
                    onHistory = { nav.navigate(Routes.history(TargetType.COMPOUND, it)) },
                )
            }
            composable(Routes.SEARCH) {
                SearchScreen(contentPadding = padding, onOpenPhoto = { nav.navigate(Routes.photo(it)) })
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    contentPadding = padding,
                    onParameters = { nav.navigate(Routes.PARAMETERS) },
                    onTemplate = { nav.navigate(Routes.TEMPLATE) },
                    onRecycleBin = { nav.navigate(Routes.RECYCLE) },
                    onDailyLog = { nav.navigate(Routes.JOURNAL) },
                )
            }
            composable(Routes.PARAMETERS) {
                ParametersScreen(onBack = { nav.popBackStack() }, onOpenField = { nav.navigate(Routes.field(it)) })
            }
            composable(Routes.TEMPLATE) { TemplateScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.FIELD, arguments = listOf(navArgument("fieldId") { type = NavType.LongType })) {
                FieldEditScreen(onBack = { nav.popBackStack() })
            }
            composable(
                Routes.SETUP,
                arguments = listOf(
                    navArgument("compoundId") { type = NavType.LongType; defaultValue = -1L },
                    navArgument("fromSession") { type = NavType.LongType; defaultValue = -1L },
                ),
            ) {
                CaptureSetupScreen(
                    onBack = { nav.popBackStack() },
                    onStarted = { id ->
                        nav.navigate(Routes.session(id)) { popUpTo(Routes.SETUP) { inclusive = true } }
                    },
                )
            }
            composable(Routes.SESSION, arguments = listOf(navArgument("sessionId") { type = NavType.LongType })) {
                ActiveSessionScreen(
                    onBack = { nav.popBackStack() },
                    onFinished = { if (!nav.popBackStack(Routes.HOME, inclusive = false)) nav.navigate(Routes.HOME) },
                    onNextCompound = { fromId ->
                        nav.navigate(Routes.setup(fromSession = fromId)) { popUpTo(Routes.SESSION) { inclusive = true } }
                    },
                    onOpenPhoto = { nav.navigate(Routes.photo(it)) },
                )
            }
            composable(Routes.PHOTO, arguments = listOf(navArgument("photoId") { type = NavType.LongType })) {
                PhotoDetailScreen(
                    onBack = { nav.popBackStack() },
                    onHistory = { nav.navigate(Routes.history(TargetType.PHOTO, it)) },
                )
            }
            composable(Routes.JOURNAL) {
                JournalScreen(
                    onBack = { nav.popBackStack() },
                    onOpenHistory = { type, id -> nav.navigate(Routes.history(type, id)) },
                )
            }
            composable(
                Routes.HISTORY,
                arguments = listOf(
                    navArgument("entityType") { type = NavType.StringType },
                    navArgument("entityId") { type = NavType.LongType },
                ),
            ) { HistoryScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.RECYCLE) { RecycleScreen(onBack = { nav.popBackStack() }) }
        }
    }
}

private fun NavHostController.navigateTopLevel(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}
