package com.ftapps.remft.ui.shell

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ftapps.remft.ui.theme.Sizes
import com.ftapps.remft.ui.theme.Space

fun coveredBottom(hasBottomBar: Boolean, navigationInset: Dp, keyboardInset: Dp): Dp {
    val bars = if (hasBottomBar) Sizes.navBarHeight + navigationInset else navigationInset
    return maxOf(bars, keyboardInset)
}

fun bottomPaddingUnderFab(bottomPadding: Dp, navigationInset: Dp, keyboardInset: Dp): Dp {
    val fabTop = navigationInset + bottomPadding + Space.x4 + Sizes.fab
    return maxOf(fabTop + Space.x2, keyboardInset + Space.x4)
}

@Composable
fun sectionBottomInset(bottomPadding: Dp): Dp = coveredBottom(bottomPadding > 0.dp, navigationInset(), keyboardInset())

@Composable
fun fabListBottomPadding(bottomPadding: Dp): Dp = bottomPaddingUnderFab(bottomPadding, navigationInset(), keyboardInset())

@Composable
private fun navigationInset(): Dp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

@Composable
private fun keyboardInset(): Dp = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
