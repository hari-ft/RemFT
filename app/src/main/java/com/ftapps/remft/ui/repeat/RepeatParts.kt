package com.ftapps.remft.ui.repeat

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonColors
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ftapps.remft.ui.tasks.cappedSize
import com.ftapps.remft.ui.theme.MarkedShapes
import com.ftapps.remft.ui.theme.RemftTheme
import com.ftapps.remft.ui.theme.Sizes
import com.ftapps.remft.ui.theme.Space

internal class NumberFieldErrors {
    private val bad = mutableStateMapOf<String, Boolean>()

    val any: Boolean get() = bad.values.any { it }

    fun report(tag: String, invalid: Boolean) {
        if (bad[tag] != invalid) bad[tag] = invalid
    }
}

internal val LocalNumberFieldErrors = staticCompositionLocalOf<NumberFieldErrors?> { null }

internal class Segment<T>(val value: T, @param:StringRes val label: Int, val tag: String)

@OptIn(ExperimentalMaterial3Api::class)
private const val SEGMENT_MAX_FONT_SCALE = 1.6f

@Composable
internal fun <T> Segments(options: List<Segment<T>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val label = MaterialTheme.typography.labelMedium
    val labelStyle = label.copy(
        fontSize = cappedSize(label.fontSize, SEGMENT_MAX_FONT_SCALE),
        lineHeight = cappedSize(label.lineHeight, SEGMENT_MAX_FONT_SCALE),
        textAlign = TextAlign.Center,
    )
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        options.forEachIndexed { index, option ->
            SegmentedButton(
                selected = selected == option.value,
                onClick = { onSelect(option.value) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
                icon = {},
                colors = repeatSegmentColors(),
                contentPadding = PaddingValues(horizontal = Space.x1, vertical = Space.x2),
                modifier = Modifier.fillMaxHeight().heightIn(min = Sizes.touchTarget).testTag(option.tag),
            ) {
                Text(stringResource(option.label), style = labelStyle)
            }
        }
    }
}

@Composable
internal fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(top = Space.x2),
    )
}

@Composable
internal fun Chip(text: String, selected: Boolean, onClick: () -> Unit, tag: String) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(text, style = MaterialTheme.typography.labelLarge) },
        shape = MarkedShapes.pill,
        colors = repeatChipColors(),
        border = repeatChipBorder(selected),
        modifier = Modifier.heightIn(min = Sizes.touchTarget).testTag(tag),
    )
}

@Composable
internal fun PickButton(text: String, icon: ImageVector, description: String, tag: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        shape = MarkedShapes.pill,
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = RemftTheme.tonal.level2,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        border = null,
        contentPadding = PaddingValues(horizontal = Space.x4),
        modifier = Modifier.heightIn(min = Sizes.button + 4.dp).semantics { contentDescription = "$description, $text" }.testTag(tag),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(Sizes.iconSmall))
        Spacer(Modifier.width(Space.x2))
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
internal fun NumberRow(
    before: String,
    value: Int,
    after: String,
    label: String,
    tag: String,
    range: IntRange = 1..366,
    onValue: (Int) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(before, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.width(Space.x3))
        NumberField(value, label, tag, range, onValue)
        Spacer(Modifier.width(Space.x3))
        Text(after, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun NumberField(value: Int, label: String, tag: String, range: IntRange, onValue: (Int) -> Unit) {
    var text by rememberSaveable(tag) { mutableStateOf(value.toString()) }
    var seen by rememberSaveable(tag) { mutableIntStateOf(value) }
    if (seen != value) {
        seen = value
        if (text.toIntOrNull() != value) text = value.toString()
    }
    val errors = LocalNumberFieldErrors.current
    val bad = text.toIntOrNull()?.let { it !in range } ?: true
    SideEffect { errors?.report(tag, bad) }
    DisposableEffect(errors, tag) { onDispose { errors?.report(tag, false) } }
    OutlinedTextField(
        value = text,
        onValueChange = { next ->
            val digits = next.filter(Char::isDigit).take(4)
            text = digits
            digits.toIntOrNull()?.takeIf { it in range }?.let(onValue)
        },
        isError = bad,
        singleLine = true,
        textStyle = MaterialTheme.typography.titleMedium.copy(textAlign = TextAlign.Center),
        shape = MarkedShapes.small,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.width(84.dp).semantics { contentDescription = label }.testTag(tag),
    )
}

@Composable
private fun repeatChipColors(): SelectableChipColors {
    val repeat = RemftTheme.colors.repeat
    val scheme = MaterialTheme.colorScheme
    return FilterChipDefaults.filterChipColors(
        containerColor = Color.Transparent,
        labelColor = scheme.onSurfaceVariant,
        selectedContainerColor = repeat.container,
        selectedLabelColor = repeat.onContainer,
        selectedLeadingIconColor = repeat.onContainer,
    )
}

@Composable
private fun repeatChipBorder(selected: Boolean): BorderStroke =
    FilterChipDefaults.filterChipBorder(
        enabled = true,
        selected = selected,
        borderColor = MaterialTheme.colorScheme.outlineVariant,
        selectedBorderColor = Color.Transparent,
    )

@Composable
private fun repeatSegmentColors(): SegmentedButtonColors {
    val repeat = RemftTheme.colors.repeat
    val scheme = MaterialTheme.colorScheme
    return SegmentedButtonDefaults.colors(
        activeContainerColor = repeat.container,
        activeContentColor = repeat.onContainer,
        activeBorderColor = scheme.outline,
        inactiveContainerColor = Color.Transparent,
        inactiveContentColor = scheme.onSurfaceVariant,
        inactiveBorderColor = scheme.outline,
    )
}
