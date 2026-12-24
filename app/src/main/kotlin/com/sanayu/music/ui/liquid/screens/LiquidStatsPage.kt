package com.sanayu.music.ui.liquid.screens

import androidx.compose.runtime.Composable
import androidx.navigation.NavController
import com.sanayu.music.LocalDatabase
import com.sanayu.music.ui.liquid.rememberLiquidActions
import com.sanayu.music.ui.liquid.stats.StatsPage

@Composable
fun LiquidStatsScreen(navController: NavController) {
    val actions = rememberLiquidActions(navController) ?: return
    StatsPage(
        database = LocalDatabase.current,
        onBack = { navController.navigateUp() },
        onPlay = { songs, index, title -> actions.playSongs(title, songs, index) },
        onMenu = { song -> actions.menu(song) },
    )
}
