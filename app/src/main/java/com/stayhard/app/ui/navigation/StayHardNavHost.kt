package com.stayhard.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.stayhard.app.data.settings.ThemeMode
import com.stayhard.app.ui.screens.MoreScreen
import com.stayhard.app.ui.screens.OverviewScreen
import com.stayhard.app.ui.screens.StagePlaceholder

@Composable
fun StayHardNavHost(
    navController: NavHostController,
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    NavHost(navController, startDestination = Destination.OVERVIEW.route, modifier = modifier) {
        composable(Destination.OVERVIEW.route) { OverviewScreen() }
        composable(Destination.HABITS.route) {
            StagePlaceholder("Habits", 6, "Привычки: создание, ежедневные отметки, числовые показатели, streaks, календарь.")
        }
        composable(Destination.TRAINING.route) {
            StagePlaceholder("Training", 6, "Бег и калистеника: план и факт, подходы, RPE, история.")
        }
        composable(Destination.ANALYTICS.route) {
            StagePlaceholder("Analytics", 8, "Графики по реальным данным с выбором периода.")
        }
        composable(Destination.MORE.route) { MoreScreen(themeMode, onThemeModeChange) }
    }
}
