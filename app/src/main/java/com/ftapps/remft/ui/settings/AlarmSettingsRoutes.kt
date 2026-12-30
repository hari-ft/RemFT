package com.ftapps.remft.ui.settings

import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import com.ftapps.remft.ui.shell.goBack
import kotlinx.serialization.Serializable

@Serializable data object NotificationsSettingsRoute
@Serializable data object ReminderSystemRoute
@Serializable data object PermissionsRoute
@Serializable data object AlarmLogRoute
@Serializable data object AppLogRoute

fun NavHostController.openAlarmSettings(route: Any) {
    navigate(route) { launchSingleTop = true }
}

fun NavGraphBuilder.alarmSettingsDestinations(navController: NavHostController) {
    composable<NotificationsSettingsRoute> { entry ->
        NotificationsSettingsScreen(
            onBack = { navController.goBack(entry) },
            onOpenReminderSystem = { navController.openAlarmSettings(ReminderSystemRoute) },
            onOpenAlarmLog = { navController.openAlarmSettings(AlarmLogRoute) },
        )
    }
    composable<ReminderSystemRoute> { entry -> ReminderSystemScreen(onBack = { navController.goBack(entry) }) }
    composable<PermissionsRoute> { entry -> PermissionsScreen(onBack = { navController.goBack(entry) }) }
    composable<AlarmLogRoute> { entry -> AlarmLogScreen(onBack = { navController.goBack(entry) }) }
    composable<AppLogRoute> { entry ->
        AppLogScreen(onBack = { navController.goBack(entry) }, onOpenAlarmLog = { navController.openAlarmSettings(AlarmLogRoute) })
    }
}
