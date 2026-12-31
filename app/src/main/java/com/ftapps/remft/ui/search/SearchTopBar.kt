package com.ftapps.remft.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.ftapps.remft.R
import com.ftapps.remft.ui.components.PreviewSurface
import com.ftapps.remft.ui.components.RemftIconButton
import com.ftapps.remft.ui.theme.MarkedShapes
import com.ftapps.remft.ui.theme.RemftTheme
import com.ftapps.remft.ui.theme.Sizes
import com.ftapps.remft.ui.theme.Space

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchTopBar(
    query: String,
    onQueryChange: (String) -> Unit,
    hint: String,
    tag: String,
    closeLabel: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TopAppBar(
        title = { BarSearchField(query, onQueryChange, hint, Modifier.testTag(tag)) },
        navigationIcon = {
            RemftIconButton(icon = Icons.AutoMirrored.Filled.ArrowBack, label = closeLabel, onClick = onClose, modifier = Modifier.testTag("$tag-close"))
        },
        actions = {
            if (query.isNotEmpty()) {
                RemftIconButton(icon = Icons.Outlined.Close, label = stringResource(R.string.common_clear), onClick = { onQueryChange("") }, modifier = Modifier.testTag("$tag-clear"))
            }
        },
        expandedHeight = Sizes.topBar,
        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent),
        modifier = modifier,
    )
}

@Composable
private fun BarSearchField(query: String, onQueryChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.bodyLarge
    val focus = remember { FocusRequester() }
    var focusAsked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!focusAsked) {
            focusAsked = true
            runCatching { focus.requestFocus() }
        }
    }
    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        textStyle = style.copy(color = scheme.onSurface),
        cursorBrush = SolidColor(scheme.primary),
        modifier = modifier.fillMaxWidth().padding(end = Space.x2).focusRequester(focus),
        decorationBox = { field ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 40.dp)
                    .background(RemftTheme.tonal.level2, MarkedShapes.pill)
                    .padding(horizontal = Space.x3),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Search, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(Sizes.iconNav))
                Spacer(Modifier.width(Space.x2))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text(hint, style = style, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    field()
                }
            }
        },
    )
}

@Composable
private fun SearchTopBarPreviewContent() {
    PreviewSurface {
        SearchTopBar(query = "rent", onQueryChange = {}, hint = "Search by name…", tag = "preview-bar-search", closeLabel = "Close search", onClose = {})
    }
}

@Preview(name = "Search top bar light", widthDp = 360)
@Composable
private fun SearchTopBarLightPreview() {
    RemftTheme(darkTheme = false) { SearchTopBarPreviewContent() }
}

@Preview(name = "Search top bar dark", widthDp = 360)
@Composable
private fun SearchTopBarDarkPreview() {
    RemftTheme(darkTheme = true) { SearchTopBarPreviewContent() }
}
