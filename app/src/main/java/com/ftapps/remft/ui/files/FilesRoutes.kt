package com.ftapps.remft.ui.files

import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import com.ftapps.remft.ui.bin.RecycleBinScreen
import com.ftapps.remft.ui.completed.CompletedScreen
import com.ftapps.remft.ui.shell.goBack
import kotlinx.serialization.Serializable

@Serializable data object SettingsBinRoute

@Serializable data object SettingsCompletedRoute

object FileLinks {
    private val pattern = Regex("^remft://file/([0-9ABCDEFGHJKMNPQRSTVWXYZ]{26})/?$", RegexOption.IGNORE_CASE)

    fun idOf(link: String?): String? = link?.trim()?.let { pattern.matchEntire(it)?.groupValues?.get(1)?.uppercase() }

    fun uri(fileId: String): String = "remft://file/$fileId"

    fun markdown(fileId: String, name: String, mime: String): String {
        val safe = name.replace("[", "(").replace("]", ")")
        return if (mime.startsWith("image/")) "![$safe](${uri(fileId)})" else "[$safe](${uri(fileId)})"
    }
}

fun NavGraphBuilder.filesDestinations(navController: NavHostController, onOpenTask: (String) -> Unit) {
    composable<SettingsBinRoute> { entry -> RecycleBinScreen(onBack = { navController.goBack(entry) }) }
    composable<SettingsCompletedRoute> { entry -> CompletedScreen(onBack = { navController.goBack(entry) }, onOpenTask = onOpenTask) }
}
