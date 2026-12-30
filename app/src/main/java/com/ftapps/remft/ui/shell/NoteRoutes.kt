package com.ftapps.remft.ui.shell

import androidx.compose.ui.unit.Dp
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import com.ftapps.remft.ui.notes.MarkdownImportHost
import com.ftapps.remft.ui.notes.NoteEditorHost
import com.ftapps.remft.ui.notes.NotesHost
import kotlinx.serialization.Serializable

@Serializable data class NoteRoute(val id: String? = null, val external: Boolean = false)

@Serializable data object MarkdownImportRoute

fun NavGraphBuilder.notesSection(navController: NavHostController, bottomPadding: Dp, onOpenSettings: () -> Unit) {
    composable<NotesRoute> {
        NotesHost(
            bottomPadding = bottomPadding,
            onOpenSettings = onOpenSettings,
            onOpenNote = { id -> navController.navigate(NoteRoute(id)) { launchSingleTop = true } },
            onOpenExternal = { navController.navigate(NoteRoute(external = true)) { launchSingleTop = true } },
            onOpenImport = { navController.navigate(MarkdownImportRoute) { launchSingleTop = true } },
        )
    }
    composable<NoteRoute> { entry ->
        NoteEditorHost(onBack = { navController.goBack(entry) })
    }
    composable<MarkdownImportRoute> { entry ->
        MarkdownImportHost(
            onBack = { navController.goBack(entry) },
            onSaved = { id ->
                if (navController.goBack(entry)) navController.navigate(NoteRoute(id)) { launchSingleTop = true }
            },
        )
    }
}
