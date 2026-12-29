package com.scalelauncher.app

import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.TextUnit
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** What the service feeds into the open panel. */
class PanelState {
    var history by mutableStateOf(listOf<Int>())
    var fps by mutableStateOf<Int?>(null)
    var cpu by mutableStateOf<Int?>(null)
    var clock by mutableStateOf("")
    var temp by mutableStateOf<Float?>(null)
    var ram by mutableStateOf(0L)
    var volume by mutableIntStateOf(0)
    var brightness by mutableIntStateOf(128)
    var canWrite by mutableStateOf(false)
    var autoBrightness by mutableStateOf(false)
    var armed by mutableStateOf(false)

    fun add(value: Int?) {
        fps = value
        history = (history + (value ?: 0)).takeLast(60)
    }
}

fun panelShape(index: Int) = when (index) {
    1 -> RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp)
    2 -> RoundedCornerShape(0.dp)
    3 -> RoundedCornerShape(topEnd = 32.dp, bottomEnd = 32.dp)
    else -> CutCornerShape(topEnd = 22.dp, bottomEnd = 22.dp)
}

@Composable
fun PanelFrame(shape: Int, content: @Composable () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    Surface(
        Modifier.fillMaxSize(), shape = panelShape(shape), color = Color(0xF70A0B12),
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.5.dp, Brush.verticalGradient(listOf(accent, accent.copy(alpha = 0.2f), accent)))
    ) {
        Column(
            Modifier.fillMaxHeight().verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) { content() }
    }
}

@Composable
fun Monitor(state: PanelState) {
    val accent = MaterialTheme.colorScheme.primary
    Row(
        Modifier.fillMaxWidth().height(76.dp).background(accent.copy(alpha = 0.12f), CutCornerShape(topStart = 14.dp, bottomEnd = 14.dp))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.padding(end = 12.dp)) {
            Text(state.fps?.toString() ?: "--", fontSize = 26.sp, fontWeight = FontWeight.Black)
            Text("LIVE FPS", fontSize = 10.sp, color = accent)
        }
        Canvas(Modifier.weight(1f).fillMaxHeight()) {
            val values = state.history
            if (values.isEmpty()) return@Canvas
            val ceiling = maxOf(60, values.max()).toFloat()
            val path = Path()
            values.forEachIndexed { i, v ->
                val x = size.width * i / 59f
                val y = size.height - size.height * v / ceiling
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, accent, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
        }
    }
    Row(Modifier.fillMaxWidth()) {
        Ring("CPU", state.cpu?.let { "$it%" }, (state.cpu ?: 0) / 100f, Modifier.weight(1f))
        Ring("BATTERY", state.temp?.let { "$it°" }, (state.temp ?: 0f) / 50f, Modifier.weight(1f))
        Ring("FREE MB", "${state.ram}", state.ram / 4096f, Modifier.weight(1f))
    }
    if ((state.temp ?: 0f) >= 43f) Text(
        "Phone is hot. Lower the resolution or take a break.", color = Color(0xFFFFD08A), fontSize = 12.sp
    )
}

@Composable
private fun Ring(title: String, value: String?, part: Float, modifier: Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize().padding(4.dp)) {
                val line = Stroke(4.dp.toPx(), cap = StrokeCap.Round)
                drawArc(accent.copy(alpha = 0.2f), 135f, 270f, false, style = line)
                drawArc(accent, 135f, 270f * part.coerceIn(0f, 1f), false, style = line)
            }
            Text(value ?: "n/a", fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Text(title, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
fun Tile(
    icon: Int, name: String, value: String, lit: Boolean, modifier: Modifier = Modifier,
    enabled: Boolean = true, onClick: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    Column(
        modifier.heightIn(min = 76.dp)
            .clip(TILE_SHAPE)
            .background(if (lit && enabled) accent.copy(alpha = 0.28f) else Color(0xFF151825))
            .border(1.dp, if (lit && enabled) accent else Color(0xFF2C3145), TILE_SHAPE)
            .clickable(onClick = onClick).padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        val fade = if (enabled) 1f else 0.38f
        Icon(painterResource(icon), null, Modifier.size(22.dp), tint = (if (lit) accent else Color.White).copy(alpha = fade))
        Spacer(Modifier.height(2.dp))
        FitText(name, 11.sp, Color.White.copy(alpha = fade))
        FitText(value, 10.sp, MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = fade))
    }
}

private val TILE_SHAPE = CutCornerShape(topStart = 12.dp, bottomEnd = 12.dp)

/** One line that shrinks until it fits, so a word is never broken onto a second line. */
@Composable
private fun FitText(text: String, size: TextUnit, color: Color) {
    var scale by remember(text) { mutableFloatStateOf(1f) }
    Text(
        text, Modifier.fillMaxWidth(), color = color, fontSize = size * scale, textAlign = TextAlign.Center,
        maxLines = 1, softWrap = false,
        onTextLayout = { if (it.hasVisualOverflow && scale > 0.6f) scale -= 0.08f }
    )
}

@Composable
fun PanelTitle(clock: String) {
    val accent = MaterialTheme.colorScheme.primary
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(5.dp, 22.dp).background(accent))
        Spacer(Modifier.width(8.dp))
        Text("GAME PANEL", Modifier.weight(1f), color = accent, fontWeight = FontWeight.Black,
            letterSpacing = 3.sp, fontSize = 15.sp)
        Text(clock, fontWeight = FontWeight.Bold, fontSize = 13.sp)
    }
}
