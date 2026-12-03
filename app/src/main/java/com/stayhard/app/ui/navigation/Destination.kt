package com.stayhard.app.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.ui.graphics.vector.ImageVector

/** Bottom bar destinations. Everything else lives under MORE. */
enum class Destination(val route: String, val label: String, val icon: ImageVector) {
    OVERVIEW("overview", "Overview", Icons.Outlined.Dashboard),
    HABITS("habits", "Habits", Icons.Outlined.TaskAlt),
    TRAINING("training", "Training", Icons.Outlined.FitnessCenter),
    ANALYTICS("analytics", "Analytics", Icons.Outlined.BarChart),
    MORE("more", "More", Icons.Outlined.MoreHoriz),
}
