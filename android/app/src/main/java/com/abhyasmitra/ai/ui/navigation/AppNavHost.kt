package com.abhyasmitra.ai.ui.navigation

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Description as RoundedDescription
import androidx.compose.material.icons.rounded.History as RoundedHistory
import androidx.compose.material.icons.rounded.Home as RoundedHome
import androidx.compose.material.icons.rounded.Settings as RoundedSettings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.abhyasmitra.ai.AppContainer
import com.abhyasmitra.ai.domain.model.AppSettings
import com.abhyasmitra.ai.ui.screens.documents.DocumentsScreen
import com.abhyasmitra.ai.ui.screens.documents.DocumentsViewModel
import com.abhyasmitra.ai.ui.screens.history.HistoryScreen
import com.abhyasmitra.ai.ui.screens.history.HistoryViewModel
import com.abhyasmitra.ai.ui.screens.home.HomeScreen
import com.abhyasmitra.ai.ui.screens.home.HomeViewModel
import com.abhyasmitra.ai.ui.screens.processing.ProcessingScreen
import com.abhyasmitra.ai.ui.screens.processing.ProcessingViewModel
import com.abhyasmitra.ai.ui.screens.result.ResultScreen
import com.abhyasmitra.ai.ui.screens.result.ResultViewModel
import com.abhyasmitra.ai.ui.screens.settings.SettingsScreen
import com.abhyasmitra.ai.ui.screens.settings.SettingsViewModel
import com.abhyasmitra.ai.ui.screens.splash.SplashScreen
import com.abhyasmitra.ai.ui.screens.upload.UploadScreen
import com.abhyasmitra.ai.ui.screens.upload.UploadViewModel

private data class BottomDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val icon: ImageVector,
)

private val bottomDestinations = listOf(
    BottomDestination(Routes.HOME, "Home", Icons.Rounded.RoundedHome, Icons.Outlined.Home),
    BottomDestination(Routes.DOCUMENTS, "Documents", Icons.Rounded.RoundedDescription, Icons.Outlined.Description),
    BottomDestination(Routes.HISTORY, "History", Icons.Rounded.RoundedHistory, Icons.Outlined.History),
    BottomDestination(Routes.SETTINGS, "Settings", Icons.Rounded.RoundedSettings, Icons.Outlined.Settings),
)

@Composable
fun AppNavHost(container: AppContainer, settings: AppSettings) {
    var splashDone by rememberSaveable { mutableStateOf(false) }
    if (!splashDone) {
        SplashScreen(onFinished = { splashDone = true })
        return
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = currentRoute in Routes.topLevel

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                AppBottomBar(navController = navController, currentRoute = currentRoute)
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            composable(Routes.HOME) {
                val viewModel: HomeViewModel = viewModel {
                    HomeViewModel(container.repository, container.settings)
                }
                HomeScreen(
                    viewModel = viewModel,
                    settings = settings,
                    onUploadClick = { mode -> navController.navigate(Routes.upload(mode)) },
                    onOpenDocument = { jobId -> navController.navigate(Routes.result(jobId)) },
                    onViewAllDocuments = { navController.navigateTopLevel(Routes.DOCUMENTS) },
                    onSetLanguage = {},
                )
            }

            composable(Routes.DOCUMENTS) {
                val viewModel: DocumentsViewModel = viewModel { DocumentsViewModel(container.repository) }
                DocumentsScreen(
                    viewModel = viewModel,
                    onOpenDocument = { jobId -> navController.navigate(Routes.result(jobId)) },
                    onUpload = { navController.navigate(Routes.upload("any")) },
                )
            }

            composable(Routes.HISTORY) {
                val viewModel: HistoryViewModel = viewModel { HistoryViewModel(container.repository) }
                HistoryScreen(
                    viewModel = viewModel,
                    onOpenResult = { jobId -> navController.navigate(Routes.result(jobId)) },
                )
            }

            composable(Routes.SETTINGS) {
                val viewModel: SettingsViewModel = viewModel {
                    SettingsViewModel(
                        repository = container.repository,
                        settings = container.settings,
                        modelManager = container.modelManager,
                        capabilityChecker = container.capabilityChecker,
                    )
                }
                SettingsScreen(viewModel = viewModel)
            }

            composable(
                route = Routes.UPLOAD,
                arguments = listOf(navArgument("mode") {
                    type = NavType.StringType
                    defaultValue = "any"
                }),
            ) { entry ->
                val mode = entry.arguments?.getString("mode") ?: "any"
                val viewModel: UploadViewModel = viewModel(key = "upload-$mode") {
                    UploadViewModel(
                        repository = container.repository,
                        settings = container.settings,
                        fileImporter = container.fileImporter,
                        modelManager = container.modelManager,
                        capabilityChecker = container.capabilityChecker,
                    )
                }
                UploadScreen(
                    viewModel = viewModel,
                    initialMode = mode,
                    onBack = { navController.popBackStack() },
                    onOpenSettings = { navController.navigateTopLevel(Routes.SETTINGS) },
                    onProcessingStarted = { jobId ->
                        navController.navigate(Routes.processing(jobId))
                    },
                )
            }

            composable(
                route = Routes.PROCESSING,
                arguments = listOf(navArgument("jobId") { type = NavType.StringType }),
            ) { entry ->
                val jobId = entry.arguments?.getString("jobId").orEmpty()
                val viewModel: ProcessingViewModel = viewModel(key = "processing-$jobId") {
                    ProcessingViewModel(jobId, container.repository, container.settings)
                }
                ProcessingScreen(
                    viewModel = viewModel,
                    onOpenResult = {
                        navController.navigate(Routes.result(jobId)) {
                            popUpTo(Routes.HOME) { inclusive = false }
                            launchSingleTop = true
                        }
                    },
                    onBackToUpload = { navController.popBackStack() },
                    onExitToHome = { navController.navigateTopLevel(Routes.HOME) },
                )
            }

            composable(
                route = Routes.RESULT,
                arguments = listOf(navArgument("jobId") { type = NavType.StringType }),
            ) { entry ->
                val jobId = entry.arguments?.getString("jobId").orEmpty()
                val viewModel: ResultViewModel = viewModel(key = "result-$jobId") {
                    ResultViewModel(jobId, container.repository)
                }
                ResultScreen(
                    viewModel = viewModel,
                    onBack = {
                        if (!navController.popBackStack()) {
                            navController.navigateTopLevel(Routes.HOME)
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun AppBottomBar(navController: NavHostController, currentRoute: String?) {
    androidx.compose.foundation.layout.Column {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        NavigationBar(
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
        ) {
            bottomDestinations.forEach { destination ->
                val selected = currentRoute == destination.route
                NavigationBarItem(
                    selected = selected,
                    onClick = { navController.navigateTopLevel(destination.route) },
                    icon = {
                        Icon(
                            if (selected) destination.selectedIcon else destination.icon,
                            contentDescription = destination.label,
                        )
                    },
                    label = {
                        Text(
                            destination.label,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                )
            }
        }
    }
}

private fun NavHostController.navigateTopLevel(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

