package com.spacesniffer.app.ui.navigation

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.spacesniffer.app.ui.screen.HomeScreen

@Composable
fun NavGraph() {
    val nav = rememberNavController()

    val springSpec = spring<androidx.compose.ui.unit.IntOffset>(
        dampingRatio = Spring.DampingRatioLowBouncy,
        stiffness = Spring.StiffnessLow
    )
    val fadeSpec = spring<Float>(stiffness = Spring.StiffnessLow)

    NavHost(
        navController = nav,
        startDestination = "home",
        enterTransition = {
            slideInHorizontally(animationSpec = springSpec) { it } + fadeIn(animationSpec = fadeSpec)
        },
        exitTransition = {
            scaleOut(targetScale = 0.95f, animationSpec = fadeSpec) + fadeOut(animationSpec = fadeSpec)
        },
        popEnterTransition = {
            slideInHorizontally(animationSpec = springSpec) { -it } + fadeIn(animationSpec = fadeSpec)
        },
        popExitTransition = {
            slideOutHorizontally(animationSpec = springSpec) { it } + fadeOut(animationSpec = fadeSpec)
        }
    ) {
        composable("home") {
            HomeScreen()
        }
    }
}
