package com.scalelauncher.app

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlin.math.roundToInt

/** A card with the chosen shape. When it can be tapped it shrinks slightly while pressed. */
@Composable
fun ScaleCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    lit: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = LocalTileShape.current
    val motion = LocalMotion.current
    val colors = MaterialTheme.colorScheme
    val color = if (lit) colors.primaryContainer else colors.surfaceContainer
    val border = BorderStroke(1.dp, if (lit) colors.primary else colors.outlineVariant)
    if (onClick == null) {
        Surface(modifier = modifier, shape = shape, color = color, border = border) {
            Column(Modifier.padding(14.dp), content = content)
        }
    } else {
        val source = remember { MutableInteractionSource() }
        val pressed by source.collectIsPressedAsState()
        val scale by animateFloatAsState(
            targetValue = if (pressed && motion != 2) 0.95f else 1f,
            animationSpec = if (motion == 0) spring(dampingRatio = 0.5f, stiffness = 600f) else tween(90),
            label = "press"
        )
        Surface(
            onClick = onClick,
            modifier = modifier.graphicsLayer { scaleX = scale; scaleY = scale },
            shape = shape, color = color, border = border, interactionSource = source
        ) {
            Column(Modifier.padding(14.dp), content = content)
        }
    }
}

@Composable
fun ScaleButton(
    text: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val shape = LocalTileShape.current
    val inner: @Composable RowScope.() -> Unit = { Text(text, fontWeight = FontWeight.Bold) }
    val sized = modifier.fillMaxWidth().heightIn(min = 50.dp)
    if (primary) Button(onClick = onClick, modifier = sized, enabled = enabled, shape = shape, content = inner)
    else OutlinedButton(onClick = onClick, modifier = sized, enabled = enabled, shape = shape, content = inner)
}

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) {
    Text(
        text, modifier = modifier.padding(top = 6.dp),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold
    )
}

@Composable
fun Note(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun SectionCard(title: String, text: String) {
    ScaleCard(Modifier.fillMaxWidth()) {
        Heading(title)
        Spacer(Modifier.height(6.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun ChoiceChips(names: List<String>, selected: Int, enabled: Boolean = true, onPick: (Int) -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        names.forEachIndexed { index, name ->
            FilterChip(
                selected = index == selected,
                onClick = { onPick(index) },
                enabled = enabled,
                label = { Text(name) }
            )
        }
    }
}

@Composable
fun ToggleRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).padding(end = 12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** A whole-number slider with its value in the title. */
@Composable
fun SettingSlider(title: String, value: Int, min: Int, max: Int, color: Color? = null, onChange: (Int) -> Unit) {
    val tint = color ?: MaterialTheme.colorScheme.primary
    Column(Modifier.fillMaxWidth()) {
        Note("$title: $value")
        Slider(
            value = value.coerceIn(min, max).toFloat(),
            onValueChange = { onChange(it.roundToInt()) },
            valueRange = min.toFloat()..max.toFloat(),
            colors = SliderDefaults.colors(thumbColor = tint, activeTrackColor = tint)
        )
    }
}

/** The shared dialog: scrollable, kept inside the safe screen area, optionally blurred behind. */
@Composable
fun Sheet(onDismiss: () -> Unit, scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val blur = LocalBlur.current
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { applyWindowBlur(it, blur) }
        }
        Surface(
            modifier = Modifier.safeDrawingPadding().widthIn(max = 560.dp).fillMaxWidth(0.94f).padding(vertical = 12.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.background,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            val base = if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier
            Column(base.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
        }
    }
}
