package com.scarlett.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.scarlett.app.navigation.AppDestinations
import com.scarlett.app.ui.screens.*
import com.scarlett.app.ui.theme.ScarlettTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FirebaseApp.initializeApp(this)

        setContent {
            ScarlettTheme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    AppNavigation()
                }
            }
        }
    }
}

@Composable
fun AppNavigation() {
    val navController = rememberNavController()
    val startDestination = if (FirebaseAuth.getInstance().currentUser != null) {
        AppDestinations.HOME
    } else {
        AppDestinations.LOGIN
    }

    NavHost(
        navController = navController,
        startDestination = startDestination
    ) {
        composable(AppDestinations.SPLASH) { SplashScreen(navController) }
        composable(AppDestinations.LOGIN) { LoginScreen(navController) }
        composable(AppDestinations.PROFILE_SETUP) { ProfileSetupScreen(navController) }
        composable(AppDestinations.HOME) { HomeScreen(navController) }
        composable(AppDestinations.ADD_CONTACT) { AddContactScreen(navController) }

        composable(AppDestinations.CHAT_THREAD) { backStackEntry ->
            val chatId = backStackEntry.arguments?.getString("chatId") ?: ""
            ChatThreadScreen(navController, chatId)
        }

        // Contact profile (for other users)
        composable(
            route = "contactProfile/{uid}/{name}/{email}/{photo}",
            arguments = listOf(
                navArgument("uid") { type = NavType.StringType },
                navArgument("name") { type = NavType.StringType },
                navArgument("email") { type = NavType.StringType },
                navArgument("photo") { type = NavType.StringType }
            )
        ) { backStackEntry ->
            val uid = backStackEntry.arguments?.getString("uid") ?: ""
            val name = backStackEntry.arguments?.getString("name") ?: ""
            val email = backStackEntry.arguments?.getString("email") ?: ""
            val photo = backStackEntry.arguments?.getString("photo") ?: ""
            ContactProfileScreen(
                navController = navController,
                contactUid = uid,
                contactName = name,
                contactEmail = email,
                contactPhoto = photo
            )
        }

        // 🔥 NEW: User profile route (for viewing your own profile)
        composable("userProfile") {
            UserProfileScreen(onBack = { navController.popBackStack() })
        }
    }
}
