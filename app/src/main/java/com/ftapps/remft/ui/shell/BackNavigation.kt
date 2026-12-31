package com.ftapps.remft.ui.shell

import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import kotlin.reflect.KClass

fun NavController.goBack(from: NavBackStackEntry): Boolean {
    if (previousBackStackEntry == null || currentBackStackEntry?.id != from.id) return false
    return popBackStack()
}

fun <T : Any> NavController.goBack(from: KClass<T>): Boolean {
    val open = currentBackStackEntry ?: return false
    return open.destination.hasRoute(from) && goBack(open)
}
