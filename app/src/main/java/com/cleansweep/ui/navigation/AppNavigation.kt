/*
 * CleanSweep
 * Copyright (c) 2025 LoopOtto
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package com.cleansweep.ui.navigation

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.cleansweep.ui.screens.history.MoveHistoryScreen
import com.cleansweep.ui.screens.onboarding.OnboardingScreen
import com.cleansweep.ui.screens.osslicenses.OpenSourceLicensesScreen
import com.cleansweep.ui.screens.session.SessionSetupScreen
import com.cleansweep.ui.screens.session.SessionSetupViewModel
import com.cleansweep.ui.screens.settings.SettingsScreen
import com.cleansweep.ui.screens.swiper.SwiperScreen
import com.cleansweep.ui.screens.task.TaskListScreen
import com.cleansweep.ui.screens.trash.TrashScreen

const val RESET_SEARCH_RESULT_KEY = "reset_search_result"

sealed class Screen(val route: String) {
    object Onboarding : Screen("onboarding")
    object SessionSetup : Screen("session_setup?forceRefresh={forceRefresh}") {
        fun createRoute(forceRefresh: Boolean = false): String {
            return "session_setup?forceRefresh=$forceRefresh"
        }
    }
    object TaskList : Screen("tasks")
    object Swiper : Screen("swiper/{taskId}") {
        fun createRoute(taskId: Long): String = "swiper/$taskId"
    }
    object Settings : Screen("settings")
    object Trash : Screen("trash")
    object MoveHistory : Screen("move_history")
    object Libraries: Screen("libraries") // New screen for licenses
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppNavigation(
    navController: NavHostController = rememberNavController(),
    windowSizeClass: WindowSizeClass,
    startDestination: String = Screen.Onboarding.route
) {
    NavHost(
        navController = navController,
        startDestination = startDestination
    ) {
        // Returning from a task always lands on the main to-do list, never on the creation flow
        // that happened to precede it. The creation route is also popped when a task is entered
        // (see `onCreateTask` below), so this is the safety net for every back path.
        val returnToTaskList: () -> Unit = {
            if (!navController.popBackStack(Screen.TaskList.route, inclusive = false)) {
                navController.navigate(Screen.TaskList.route) {
                    popUpTo(navController.graph.id) { inclusive = true }
                    launchSingleTop = true
                }
            }
        }

        composable(Screen.Onboarding.route) {
            OnboardingScreen(
                onComplete = {
                    navController.navigate(Screen.TaskList.route) {
                        popUpTo(Screen.Onboarding.route) { inclusive = true }
                    }
                }
            )
        }

        composable(
            route = Screen.SessionSetup.route,
            arguments = listOf(navArgument("forceRefresh") {
                type = NavType.BoolType
                defaultValue = false
            })
        ) { backStackEntry ->
            val viewModel = hiltViewModel<SessionSetupViewModel>()

            val result by backStackEntry
                .savedStateHandle
                .getStateFlow(RESET_SEARCH_RESULT_KEY, false)
                .collectAsStateWithLifecycle()

            LaunchedEffect(result) {
                if (result) {
                    viewModel.handleResetResult()
                }
            }

            SessionSetupScreen(
                windowSizeClass = windowSizeClass,
                onStartSession = { bucketIds ->
                    // Only reached when the create-task hook is unavailable; the task list owns
                    // navigation now, so fall back to it instead of the legacy bucket swiper route.
                    viewModel.saveSelectedBucketsPreference()
                    if (bucketIds.isNotEmpty()) {
                        navController.navigate(Screen.TaskList.route)
                    }
                },
                onNavigateToSettings = { navController.navigate(Screen.Settings.route) },
                onCreateTask = { title, sortOrder ->
                    viewModel.createTaskAndStart(title, sortOrder) { taskId ->
                        navController.navigate(Screen.Swiper.createRoute(taskId)) {
                            // The folder picker / creation dialog must not remain below the newly
                            // created task: back from the task has to go straight to the main list.
                            popUpTo(Screen.TaskList.route) { inclusive = false }
                            launchSingleTop = true
                        }
                    }
                },
                viewModel = viewModel
            )
        }

        composable(Screen.TaskList.route) {
            TaskListScreen(
                onOpenTask = { taskId -> navController.navigate(Screen.Swiper.createRoute(taskId)) },
                onCreateTask = { navController.navigate(Screen.SessionSetup.createRoute(forceRefresh = false)) },
                onNavigateToSettings = { navController.navigate(Screen.Settings.route) },
                onNavigateToTrash = { navController.navigate(Screen.Trash.route) },
                onNavigateToMoveHistory = { navController.navigate(Screen.MoveHistory.route) }
            )
        }

        composable(
            route = Screen.Swiper.route,
            arguments = listOf(navArgument("taskId") { type = NavType.LongType })
        ) { backStackEntry ->
            val taskId = backStackEntry.arguments?.getLong("taskId") ?: 0L

            SwiperScreen(
                windowSizeClass = windowSizeClass,
                taskId = taskId,
                onNavigateUp = returnToTaskList,
                onNavigateUpAndReset = returnToTaskList,
                onNavigateToSettings = { navController.navigate(Screen.Settings.route) },
                onNavigateToMoveHistory = { navController.navigate(Screen.MoveHistory.route) }
            )
        }

        composable(Screen.Settings.route) {
            SettingsScreen(
                onNavigateUp = { navController.navigateUp() },
                onNavigateToLibraries = { navController.navigate(Screen.Libraries.route) },
                onNavigateToTrash = { navController.navigate(Screen.Trash.route) },
                onNavigateToMoveHistory = { navController.navigate(Screen.MoveHistory.route) }
            )
        }

        composable(Screen.Trash.route) {
            TrashScreen(
                onNavigateUp = { navController.navigateUp() }
            )
        }

        composable(Screen.MoveHistory.route) {
            MoveHistoryScreen(
                onNavigateUp = { navController.navigateUp() }
            )
        }

        composable(Screen.Libraries.route) {
            OpenSourceLicensesScreen(
                onNavigateUp = { navController.navigateUp() }
            )
        }
    }
}
