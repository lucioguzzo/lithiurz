package com.lucio.guzzobot.ui

import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.lucio.guzzobot.ui.chat.ChatViewModel
import com.lucio.guzzobot.ui.settings.GuideScreen
import com.lucio.guzzobot.ui.settings.ProviderScreen

/** L'app NEXUS a sé: la scheda di NEXUS e, da lì, la pagina di un provider. */
@Composable
fun NexusNavHost(viewModel: ChatViewModel, incomingInvite: String? = null) {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = Routes.GUIDE) {
        composable(Routes.GUIDE) {
            GuideScreen(
                viewModel = viewModel,
                onBack = {},
                standalone = true,
                onOpenProvider = { id -> navController.navigate("${Routes.PROVIDER}/$id") },
                incomingInvite = incomingInvite,
            )
        }
        composable(
            route = "${Routes.PROVIDER}/{id}",
            arguments = listOf(navArgument("id") { type = NavType.StringType }),
        ) { entry ->
            ProviderScreen(
                viewModel = viewModel,
                providerId = entry.arguments?.getString("id").orEmpty(),
                onBack = { navController.popBackStack() },
            )
        }
    }
}
