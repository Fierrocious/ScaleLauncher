package com.scalelauncher.app

import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** Live values the service pushes into the panel. */
class PanelState {
    var open by mutableStateOf(true)
    var fps by mutableStateOf<Int?>(null)
    var history by mutableStateOf(emptyList<Int>())
    var cpu by mutableStateOf<Int?>(null)
    var gpu by mutableStateOf<Int?>(null)
    var temp by mutableStateOf<Float?>(null)
    var ram by mutableLongStateOf(0L)
    var connected by mutableStateOf(false)
    var armed by mutableStateOf(false)
    var refresh by mutableIntStateOf(0)

    fun add(value: Int?) {
        fps = value
        history = (history + (value ?: 0)).takeLast(60)
    }
}

/** What the panel can ask the service to do. */
interface PanelActions {
    fun toggleMeter()
    fun toggleDetails()
    fun toggleAutoBrightness()
    fun toggleCrosshair()
    fun toggleFilter()
    fun moveFilter(step: Int)
    fun setDimmer(value: Int)
    fun setTint(value: Int)
    fun changeResolution(change: Int)
    fun applyResolution()
    fun screenshot()
    fun forceStop()
    fun turnOff()
    fun openWriteSettings()
    fun close()
}

private val FILTERS = listOf("Warm", "Cool", "Sepia", "Green", "Violet")

private fun panelShape(choice: Int) = when (choice) {
    1 -> RoundedCornerShape(topEnd = 12.dp, bottomEnd = 12.dp)
    2 -> RoundedCornerShape(0.dp)
    3 -> RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp)
    else -> CutCornerShape(topEnd = 18.dp, bottomEnd = 18.dp)
}

@Composable
fun GamePanel(store: PrefStore, state: PanelState, pkg: String, showResolution: Boolean, actions: PanelActions) {
    val motion = LocalMotion.current
    val colors = MaterialTheme.colorScheme
    val progress = remember { Animatable(if (motion == 2) 1f else 0f) }
    LaunchedEffect(state.open) {
        val target = if (state.open) 1f else 0f
        when (motion) {
            0 -> progress.animateTo(target, spring(dampingRatio = 0.85f, stiffness = 500f))
            1 -> progress.animateTo(target, tween(140))
            else -> progress.snapTo(target)
        }
    }
    val shape = panelShape(store.int("panelShape", 0))
    val glow = store.bool("glowUi", true)
    // Slightly see-through only when something behind it is blurred.
    val solid = if (LocalBlur.current == 0) 1f else 0.86f
    val border = if (glow && motion == 0) {
        val sweep = rememberInfiniteTransition(label = "frame")
        val phase by sweep.animateFloat(-600f, 2400f, infiniteRepeatable(tween(3200, easing = LinearEasing)), label = "phase")
        BorderStroke(2.dp, Brush.linearGradient(listOf(colors.primary, Color.White, colors.primary),
            start = Offset(0f, phase), end = Offset(0f, phase + 500f)))
    } else BorderStroke(if (glow) 2.dp else 1.dp, colors.primary)

    Surface(
        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).graphicsLayer {
            // Light fades only; Full also slides in from the edge.
            alpha = progress.value.coerceIn(0f, 1f)
            if (motion == 0) translationX = (progress.value - 1f) * size.width
        },
        shape = shape, color = colors.background.copy(alpha = solid), contentColor = colors.onBackground,
        border = border
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.icon_fg), null, Modifier.size(28.dp), tint = colors.primary)
                Text("FLOATING ASSISTANT", Modifier.weight(1f).padding(start = 8.dp), color = colors.primary,
                    fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                IconButton(onClick = { actions.close() }) { Icon(Icons.Filled.Close, "Close panel") }
            }
            FpsGraph(state)
            Row {
                Ring("CPU", state.cpu?.let { "$it%" }, (state.cpu ?: 0) / 100f, Modifier.weight(1f))
                Ring("GPU", state.gpu?.let { "$it%" }, (state.gpu ?: 0) / 100f, Modifier.weight(1f))
                Ring("BATTERY", state.temp?.let { "$it°" }, (state.temp ?: 0f) / 50f, Modifier.weight(1f))
                Ring("FREE RAM", "${state.ram}MB", state.ram / 4096f, Modifier.weight(1f))
            }
            if ((state.temp ?: 0f) >= 43f) Text("Phone is hot. Lower the resolution or take a break.",
                color = Color(0xFFFFD08A), style = MaterialTheme.typography.bodySmall)
            if (showResolution) Resolution(store, state, pkg, actions)
            Tiles(store, state, pkg, actions)
            Sliders(store, state, actions)
        }
    }
}

@Composable
private fun FpsGraph(state: PanelState) {
    val accent = MaterialTheme.colorScheme.primary
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.fillMaxWidth().height(68.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(72.dp)) {
                Text(state.fps?.toString() ?: "--", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text("LIVE FPS", style = MaterialTheme.typography.labelSmall, color = accent)
            }
            Canvas(Modifier.weight(1f).fillMaxHeight().padding(vertical = 10.dp)) {
                val values = state.history
                val ceiling = maxOf(60, values.maxOrNull() ?: 0).toFloat()
                val path = Path()
                values.forEachIndexed { i, value ->
                    val x = size.width * i / 59f
                    val y = size.height - size.height * value / ceiling
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, accent, style = Stroke(2.dp.toPx()))
            }
        }
    }
}

@Composable
private fun Ring(title: String, value: String?, part: Float, modifier: Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize().padding(3.dp)) {
                val line = Stroke(4.dp.toPx(), cap = StrokeCap.Round)
                val area = Size(size.width, size.height)
                drawArc(accent.copy(alpha = 0.22f), 135f, 270f, false, size = area, style = line)
                drawArc(accent, 135f, 270f * part.coerceIn(0f, 1f), false, size = area, style = line)
            }
            Text(value ?: "n/a", style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
        Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun Resolution(store: PrefStore, state: PanelState, pkg: String, actions: PanelActions) {
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilledTonalIconButton(onClick = { actions.changeResolution(-5) }, enabled = state.connected) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Lower resolution")
                }
                Text("Resolution ${store.int(pkg, 100)}%", Modifier.weight(1f), textAlign = TextAlign.Center)
                FilledTonalIconButton(onClick = { actions.changeResolution(5) }, enabled = state.connected) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Raise resolution")
                }
            }
            Button(onClick = { actions.applyResolution() }, enabled = state.connected, modifier = Modifier.fillMaxWidth()) {
                Text(if (state.connected) "Apply (restarts the game)" else "Shizuku needed")
            }
        }
    }
}

@Composable
private fun Tile(
    icon: Int, name: String, value: String, lit: Boolean, modifier: Modifier,
    enabled: Boolean = true, onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        // Disabled Shizuku tiles stay tappable so they can explain why.
        modifier = modifier.heightIn(min = 78.dp).alpha(if (enabled) 1f else 0.38f),
        shape = RoundedCornerShape(14.dp),
        color = if (lit) colors.primaryContainer else colors.surfaceContainer,
        border = BorderStroke(1.dp, if (lit) colors.primary else colors.outlineVariant)
    ) {
        Column(Modifier.padding(5.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(painterResource(icon), null, Modifier.size(22.dp), tint = colors.primary)
            Text(name, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            Text(value, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center, maxLines = 1)
        }
    }
}

@Composable
private fun Tiles(store: PrefStore, state: PanelState, pkg: String, actions: PanelActions) {
    val context = LocalContext.current
    val meter = store.bool("meter:$pkg")
    val cross = store.bool("cross:$pkg")
    store.version
    val detailed = Floating.detailed(store.prefs)
    state.refresh
    val automatic = runCatching {
        Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
    }.getOrDefault(false)
    val filterOn = store.bool("eyeTint:$pkg")
    val filter = store.int("filterPreset", 1).coerceIn(1, 5)
    val shizuku = state.connected
    fun onOff(on: Boolean) = if (on) "On" else "Off"
    fun needs(text: String) = if (shizuku) text else "Shizuku needed"

    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Tile(R.drawable.tile_meter, "FPS meter", onOff(meter), meter, Modifier.weight(1f)) { actions.toggleMeter() }
        Tile(R.drawable.tile_gauge, "Meter info", if (detailed) "Detailed" else "FPS only", detailed, Modifier.weight(1f)) { actions.toggleDetails() }
        Tile(R.drawable.tile_gauge, "Auto-bright", if (automatic) "Auto" else "Locked", !automatic, Modifier.weight(1f)) { actions.toggleAutoBrightness() }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { actions.moveFilter(-1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous filter") }
        Tile(R.drawable.tile_theme, "Color filter", if (filterOn) FILTERS[filter - 1] else "Off", filterOn, Modifier.weight(1f)) { actions.toggleFilter() }
        IconButton(onClick = { actions.moveFilter(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next filter") }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Tile(R.drawable.tile_cross, "Crosshair", onOff(cross), cross, Modifier.weight(1f)) { actions.toggleCrosshair() }
        Tile(R.drawable.tile_screenshot, "Screenshot", needs("Capture"), false, Modifier.weight(1f), shizuku) { actions.screenshot() }
        Tile(R.drawable.tile_stop, "Force stop", needs(if (state.armed) "Tap again" else "Close game"), state.armed,
            Modifier.weight(1f), shizuku) { actions.forceStop() }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Tile(R.drawable.tile_off, "Turn off", "Assistant", false, Modifier.weight(1f)) { actions.turnOff() }
        Tile(R.drawable.tile_bolt, "Close", "Panel", false, Modifier.weight(1f)) { actions.close() }
    }
}

@Composable
private fun PanelSlider(
    title: String, label: String, value: Float, max: Float, enabled: Boolean = true,
    onDrag: (Boolean) -> Unit = {}, onTap: (() -> Unit)? = null, onChange: (Int) -> Unit
) {
    var modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(14.dp))
    if (onTap != null) modifier = modifier.clickable(onClick = onTap)
    Column(modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = value.coerceIn(0f, max),
            onValueChange = { onDrag(true); onChange(it.roundToInt()) },
            onValueChangeFinished = { onDrag(false) },
            valueRange = 0f..max,
            enabled = enabled
        )
    }
}

@Composable
private fun Sliders(store: PrefStore, state: PanelState, actions: PanelActions) {
    val context = LocalContext.current
    val audio = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVolume = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    fun readBrightness() = runCatching {
        Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
    }.getOrDefault(128).coerceIn(1, 255)

    var volume by remember { mutableIntStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC)) }
    var brightness by remember { mutableIntStateOf(readBrightness()) }
    var canWrite by remember { mutableStateOf(Settings.System.canWrite(context)) }
    var draggingVolume by remember { mutableStateOf(false) }
    var draggingBrightness by remember { mutableStateOf(false) }
    // Follow the hardware keys and system brightness while the panel is open.
    LaunchedEffect(Unit) {
        while (true) {
            delay(500)
            canWrite = Settings.System.canWrite(context)
            if (!draggingVolume) volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            if (!draggingBrightness) brightness = readBrightness()
        }
    }

    Text("QUICK DISPLAY & AUDIO", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
    val dimmer = store.int("screenDimmer", 0).coerceIn(0, 60)
    PanelSlider("Extra dim", "$dimmer%", dimmer.toFloat(), 60f) { actions.setDimmer(it) }
    val tint = store.int("tintOpacity", 14).coerceIn(0, 40)
    PanelSlider("Filter intensity", "$tint%", tint.toFloat(), 40f) { actions.setTint(it) }
    PanelSlider("Media volume", "${volume * 100 / maxVolume}%", volume.toFloat(), maxVolume.toFloat(),
        onDrag = { draggingVolume = it }) {
        volume = it
        runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, it, 0) }
    }
    PanelSlider(
        if (canWrite) "Brightness" else "Brightness · tap to allow", "${brightness * 100 / 255}%",
        brightness.toFloat(), 255f, enabled = canWrite, onDrag = { draggingBrightness = it },
        onTap = if (canWrite) null else ({ actions.openWriteSettings() })
    ) { value ->
        brightness = value.coerceAtLeast(1)
        runCatching {
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, brightness)
        }
    }
}
