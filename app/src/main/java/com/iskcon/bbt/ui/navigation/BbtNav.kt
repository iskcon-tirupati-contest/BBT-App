package com.iskcon.bbt.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.iskcon.bbt.data.BbtRepository
import com.iskcon.bbt.domain.UserRole
import com.iskcon.bbt.ui.screens.admin.AdminShell
import com.iskcon.bbt.ui.screens.role.RoleSelectScreen
import com.iskcon.bbt.ui.screens.seller.SellerShell
import com.iskcon.bbt.ui.screens.splash.SplashScreen

object Routes {
    const val Splash = "splash"
    const val Role = "role"
    const val Admin = "admin"
    const val Seller = "seller"
}

@Composable
fun BbtNav(
    repo: BbtRepository = remember { BbtRepository.get() },
    navController: NavHostController = rememberNavController()
) {
    NavHost(
        navController = navController,
        startDestination = Routes.Splash,
        enterTransition = {
            fadeIn(tween(420)) + slideIntoContainer(
                AnimatedContentTransitionScope.SlideDirection.Start,
                tween(420)
            )
        },
        exitTransition = {
            fadeOut(tween(280))
        },
        popEnterTransition = {
            fadeIn(tween(320))
        },
        popExitTransition = {
            fadeOut(tween(280)) + slideOutOfContainer(
                AnimatedContentTransitionScope.SlideDirection.End,
                tween(320)
            )
        }
    ) {
        composable(Routes.Splash) {
            SplashScreen {
                navController.navigate(Routes.Role) {
                    popUpTo(Routes.Splash) { inclusive = true }
                }
            }
        }
        composable(Routes.Role) {
            RoleSelectScreen(repo) { role ->
                val dest = if (role == UserRole.ADMIN) Routes.Admin else Routes.Seller
                navController.navigate(dest) {
                    popUpTo(Routes.Role) { inclusive = true }
                }
            }
        }
        composable(Routes.Admin) {
            AdminShell(repo) {
                navController.navigate(Routes.Role) {
                    popUpTo(0) { inclusive = true }
                }
            }
        }
        composable(Routes.Seller) {
            SellerShell(repo) {
                navController.navigate(Routes.Role) {
                    popUpTo(0) { inclusive = true }
                }
            }
        }
    }
}
