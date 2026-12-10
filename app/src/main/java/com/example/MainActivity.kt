package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.recorder.RecorderController
import com.example.service.ScreenRecorderService
import com.example.ui.editor.EditorScreen
import com.example.ui.editor.EditorViewModel
import com.example.ui.library.LibraryScreen
import com.example.ui.library.LibraryViewModel
import com.example.ui.studio.StudioScreen
import com.example.ui.studio.StudioViewModel
import com.example.ui.theme.ElectricCrimson
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceElevated
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.TelaCastTheme
import kotlinx.serialization.Serializable

@Serializable
object StudioRoute

@Serializable
object LibraryRoute

@Serializable
data class EditorRoute(val recordingId: String)

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as TelaCastApplication).container

        setContent {
            TelaCastTheme {
                TelaCastRoot(
                    container = container,
                    initialEditorId = intent?.getStringExtra(ScreenRecorderService.EXTRA_OPEN_EDITOR_ID),
                    autoStartProjection = intent?.getBooleanExtra(
                        RecorderController.EXTRA_AUTO_REQUEST_PROJECTION,
                        false,
                    ) == true,
                    onConsumeIntentExtras = {
                        intent?.removeExtra(ScreenRecorderService.EXTRA_OPEN_EDITOR_ID)
                        intent?.removeExtra(RecorderController.EXTRA_AUTO_REQUEST_PROJECTION)
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val editorId = intent.getStringExtra(ScreenRecorderService.EXTRA_OPEN_EDITOR_ID)
        if (!editorId.isNullOrBlank()) {
            RecorderController.emitOpenEditor(editorId)
            intent.removeExtra(ScreenRecorderService.EXTRA_OPEN_EDITOR_ID)
        }
        if (intent.getBooleanExtra(RecorderController.EXTRA_AUTO_REQUEST_PROJECTION, false)) {
            intent.removeExtra(RecorderController.EXTRA_AUTO_REQUEST_PROJECTION)
            RecorderController.triggerProjectionPrompt()
        }
    }
}

@Composable
private fun TelaCastRoot(
    container: AppContainer,
    initialEditorId: String?,
    autoStartProjection: Boolean,
    onConsumeIntentExtras: () -> Unit,
) {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val isEditorScreen = currentDestination?.hasRoute<EditorRoute>() == true
    val isWideScreen = LocalConfiguration.current.screenWidthDp >= 600

    LaunchedEffect(initialEditorId, autoStartProjection) {
        if (!initialEditorId.isNullOrBlank()) {
            onConsumeIntentExtras()
            navController.navigate(EditorRoute(initialEditorId)) {
                launchSingleTop = true
            }
        } else if (autoStartProjection) {
            onConsumeIntentExtras()
            RecorderController.triggerProjectionPrompt()
        }
    }

    LaunchedEffect(Unit) {
        RecorderController.openEditorEvents.collect { recordingId ->
            navController.navigate(EditorRoute(recordingId)) {
                launchSingleTop = true
            }
        }
    }

    val navigateToTopTab: (Any) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = StudioObsidian,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (!isEditorScreen && !isWideScreen) {
                NavigationBar(
                    containerColor = StudioSurface,
                    tonalElevation = 0.dp,
                ) {
                    NavigationBarItem(
                        selected = currentDestination?.hierarchy?.any { it.hasRoute<StudioRoute>() } == true,
                        onClick = { navigateToTopTab(StudioRoute) },
                        icon = {
                            Icon(
                                imageVector = if (currentDestination?.hierarchy?.any { it.hasRoute<StudioRoute>() } == true) {
                                    Icons.Rounded.Videocam
                                } else {
                                    Icons.Outlined.Videocam
                                },
                                contentDescription = "Estúdio",
                            )
                        },
                        label = { Text("Estúdio") },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = ElectricCrimson,
                            selectedTextColor = ElectricCrimson,
                            indicatorColor = StudioSurfaceElevated,
                            unselectedIconColor = StudioTextSecondary,
                            unselectedTextColor = StudioTextSecondary,
                        ),
                    )
                    NavigationBarItem(
                        selected = currentDestination?.hierarchy?.any { it.hasRoute<LibraryRoute>() } == true,
                        onClick = { navigateToTopTab(LibraryRoute) },
                        icon = {
                            Icon(
                                imageVector = if (currentDestination?.hierarchy?.any { it.hasRoute<LibraryRoute>() } == true) {
                                    Icons.Rounded.VideoLibrary
                                } else {
                                    Icons.Outlined.VideoLibrary
                                },
                                contentDescription = "Gravações",
                            )
                        },
                        label = { Text("Gravações") },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = ElectricCrimson,
                            selectedTextColor = ElectricCrimson,
                            indicatorColor = StudioSurfaceElevated,
                            unselectedIconColor = StudioTextSecondary,
                            unselectedTextColor = StudioTextSecondary,
                        ),
                    )
                }
            }
        },
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (!isEditorScreen && isWideScreen) {
                NavigationRail(containerColor = StudioSurface) {
                    NavigationRailItem(
                        selected = currentDestination?.hierarchy?.any { it.hasRoute<StudioRoute>() } == true,
                        onClick = { navigateToTopTab(StudioRoute) },
                        icon = { Icon(Icons.Rounded.Videocam, contentDescription = "Estúdio") },
                        label = { Text("Estúdio") },
                        colors = NavigationRailItemDefaults.colors(
                            selectedIconColor = ElectricCrimson,
                            selectedTextColor = ElectricCrimson,
                            indicatorColor = StudioSurfaceElevated,
                        ),
                    )
                    NavigationRailItem(
                        selected = currentDestination?.hierarchy?.any { it.hasRoute<LibraryRoute>() } == true,
                        onClick = { navigateToTopTab(LibraryRoute) },
                        icon = { Icon(Icons.Rounded.VideoLibrary, contentDescription = "Gravações") },
                        label = { Text("Gravações") },
                        colors = NavigationRailItemDefaults.colors(
                            selectedIconColor = ElectricCrimson,
                            selectedTextColor = ElectricCrimson,
                            indicatorColor = StudioSurfaceElevated,
                        ),
                    )
                }
            }

            Box(modifier = Modifier.weight(1f)) {
                NavHost(
                    navController = navController,
                    startDestination = StudioRoute,
                ) {
                    composable<StudioRoute> {
                        val vm: StudioViewModel = viewModel(
                            factory = StudioViewModel.Factory(
                                appContext = container.let { navController.context.applicationContext },
                                settingsRepository = container.settingsRepository,
                                recordingsRepository = container.recordingsRepository,
                            ),
                        )
                        StudioScreen(
                            viewModel = vm,
                            onOpenEditor = { recId ->
                                navController.navigate(EditorRoute(recId)) { launchSingleTop = true }
                            },
                            onOpenLibrary = { navigateToTopTab(LibraryRoute) },
                        )
                    }

                    composable<LibraryRoute> {
                        val vm: LibraryViewModel = viewModel(
                            factory = LibraryViewModel.Factory(container.recordingsRepository),
                        )
                        LibraryScreen(
                            viewModel = vm,
                            onOpenEditor = { recId ->
                                navController.navigate(EditorRoute(recId)) { launchSingleTop = true }
                            },
                            onGoToStudio = { navigateToTopTab(StudioRoute) },
                        )
                    }

                    composable<EditorRoute> { backStackEntry ->
                        val route = backStackEntry.toRoute<EditorRoute>()
                        val vm: EditorViewModel = viewModel(
                            key = "editor_${route.recordingId}",
                            factory = EditorViewModel.Factory(
                                recordingId = route.recordingId,
                                recordingsRepository = container.recordingsRepository,
                                videoEditEngine = container.videoEditEngine,
                            ),
                        )
                        EditorScreen(
                            viewModel = vm,
                            onBack = { navController.popBackStack() },
                            onGoToLibrary = {
                                navController.popBackStack(StudioRoute, inclusive = false)
                                navigateToTopTab(LibraryRoute)
                            },
                        )
                    }
                }
            }
        }
    }
}
