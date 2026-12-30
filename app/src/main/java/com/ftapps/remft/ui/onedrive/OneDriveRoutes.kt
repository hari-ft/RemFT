package com.ftapps.remft.ui.onedrive

import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import com.ftapps.remft.ui.shell.goBack
import kotlinx.serialization.Serializable

@Serializable data object SettingsAutoBackupRoute

fun NavHostController.openAutoBackup() {
    navigate(SettingsAutoBackupRoute) { launchSingleTop = true }
}

fun NavGraphBuilder.oneDriveDestinations(navController: NavHostController) {
    composable<SettingsAutoBackupRoute> { entry -> AutoBackupScreen(onBack = { navController.goBack(entry) }) }
}
