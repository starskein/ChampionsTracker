package com.pokechampions.tracker.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.graphics.vector.ImageVector

enum class AppDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
) {
    TRACKER("tracker", "트래커", Icons.Filled.PlayCircle),
    TEAM("team", "파티", Icons.Filled.Groups),
    HISTORY("history", "전적", Icons.Filled.History),
    STATS("stats", "통계", Icons.Filled.BarChart),
    SETTINGS("settings", "설정", Icons.Filled.Settings),
}
