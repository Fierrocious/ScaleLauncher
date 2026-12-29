@file:OptIn(ExperimentalMaterial3Api::class)

package com.scalelauncher.app

import androidx.compose.material3.Surface
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.requiredSize
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import kotlin.math.absoluteValue
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun LauncherUi(app: MainActivity) {
    val prefs = app.prefs
    val motion = prefs.revision.let { Motion.level(prefs.raw) }
    BackHandler(app.tab == 2 && app.settingsPage.isNotEmpty()) { app.settingsPage = "" }
    // Surface sets a light default text color; without it, plain text is drawn black.
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground) {
      Box(Modifier.fillMaxSize()) {
        Scaffold(
            // Status bar, cutout, navigation bar and gesture area on every screen shape.
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground,
            bottomBar = { BottomBar(app) },
            floatingActionButton = {
                if (app.tab == 0) ExtendedFloatingActionButton(
                    onClick = { app.popup = Popup.PickApp },
                    icon = { Icon(Icons.Filled.Add, null) },
                    text = { Text("Add app") },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            }
        ) { inner ->
            Box(
                Modifier.fillMaxSize()
                    .background(Brush.verticalGradient(listOf(Brand.copy(alpha = 0.12f), Color.Transparent), endY = 900f))
                    .padding(inner),
                contentAlignment = Alignment.TopCenter
            ) {
                // Keeps the layout comfortable on tablets and in landscape.
                Box(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
                    Crossfade(app.tab, animationSpec = if (motion == 2) snap() else tween(220), label = "tab") { tab ->
                        when (tab) {
                            0 -> Dashboard(app)
                            1 -> Library(app)
                            else -> SettingsScreen(app)
                        }
                    }
                }
            }
        }
        Popups(app)
        app.launching?.let { LaunchScreen(app, it) }
      }
    }
}

@Composable
private fun BottomBar(app: MainActivity) {
    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        fun open(i: Int) {
            app.tab = i
            app.settingsPage = ""
        }
        NavigationBarItem(app.tab == 0, { open(0) }, { Icon(Icons.Filled.Home, null) }, label = { Text("Menu") })
        NavigationBarItem(app.tab == 1, { open(1) },
            { Icon(painterResource(R.drawable.icon_fg), null, Modifier.size(36.dp)) },
            label = { Text("Library") })
        NavigationBarItem(app.tab == 2, { open(2) }, { Icon(Icons.Filled.Settings, null) }, label = { Text("Settings") })
    }
}

@Composable
fun Header(title: String, subtitle: String = "") {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(56.dp).clip(CutCornerShape(14.dp)), contentAlignment = Alignment.Center) {
            Image(painterResource(R.drawable.icon_bg), null, Modifier.fillMaxSize())
            Image(painterResource(R.drawable.icon_art), null, Modifier.requiredSize(78.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.headlineSmall, letterSpacing = 2.sp,
                color = MaterialTheme.colorScheme.onBackground)
            Box(Modifier.padding(vertical = 3.dp).size(48.dp, 3.dp).background(Brand))
            Note(if (subtitle.isEmpty()) BuildConfig.VERSION_NAME else "$subtitle  ·  ${BuildConfig.VERSION_NAME}")
        }
    }
}

/** A card that dips while pressed, unless animations are off. */
@Composable
fun PressCard(motion: Int, modifier: Modifier = Modifier, onClick: () -> Unit, content: @Composable () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed && motion < 2) 0.96f else 1f, if (motion == 2) snap() else spring(), label = "press"
    )
    Card(
        onClick = onClick,
        interactionSource = source,
        modifier = modifier.graphicsLayer { scaleX = scale; scaleY = scale },
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) { content() }
}

@Composable
private fun Dashboard(app: MainActivity) {
    val prefs = app.prefs
    val motion = Motion.level(prefs.raw)
    val connected = prefs.revision.let { Shell.service != null }
    val running = prefs.revision.let { Shizuku.pingBinder() }
    val ready = running && Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED
    val hidden = prefs.set("hiddenGames")
    val apps = app.apps
    val sort = prefs.int("sort", 0)
    val added = app.added()
    val games = added.mapNotNull { apps[it] }.sortedWith(
        compareByDescending<App> { prefs.bool("fav:${it.pkg}") }
            .thenByDescending {
                when (sort) {
                    1 -> prefs.long("last:${it.pkg}")
                    2 -> prefs.int("plays:${it.pkg}", 0).toLong()
                    else -> 0L
                }
            }
            .thenBy { it.name.lowercase() }
    )
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Header("SCALE LAUNCHER", "GAMING PERFORMANCE SUITE")
                PressCard(motion, Modifier.fillMaxWidth(), { app.connectShizuku() }) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).background(
                            if (connected) Color(0xFF39E58C) else Brand, RoundedCornerShape(5.dp)))
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(if (connected) "ONLINE" else "OFFLINE", fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                            Note(if (connected) "Shizuku connected" else "Tap to connect Shizuku")
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Stat("Library", apps.values.count { it.isGame && it.pkg !in hidden }.toString(), Modifier.weight(1f))
                    Stat("Added", added.size.toString(), Modifier.weight(1f))
                    Stat("Shizuku", if (ready) "READY" else "SETUP", Modifier.weight(1f))
                }
                if (prefs.bool("everConnected") && !running) Panel {
                    Text("Shizuku stopped", style = MaterialTheme.typography.titleMedium)
                    Note("This normally happens after a reboot. With a PC, run the Shizuku command again in PowerShell. Without one, open Shizuku and tap Start (Wi-Fi needed).")
                    ActionButton("Open Shizuku") { app.openShizuku() }
                }
                SectionTitle("Your games")
                if (games.isNotEmpty()) Choices(listOf("A-Z", "Recent", "Most played"), sort) {
                    prefs.edit { putInt("sort", it) }
                } else Note(if (apps.isEmpty()) "Loading apps..." else "No apps yet. Tap Add app.")
            }
        }
        items(games, key = { it.pkg }) { game ->
            PressCard(motion, Modifier.fillMaxWidth(), { app.popup = Popup.Game(game, app.tab) }) {
                Box(Modifier.fillMaxWidth().height(184.dp)) {
                    Backdrop(game.art, prefs.int("blur", 0))
                    Column(
                        Modifier.fillMaxSize().padding(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        AppIconImage(game.art, 76.dp)
                        Spacer(Modifier.height(10.dp))
                        Text(game.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium)
                        val preset = PRESETS[prefs.int("preset:${game.pkg}", 0).coerceIn(0, 3)]
                        Text(
                            if (app.tunable(game)) "${prefs.int(game.pkg, 100)}% · $preset" else preset,
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (prefs.bool("fav:${game.pkg}")) Icon(
                        Icons.Filled.Star, "Favorite", Modifier.align(Alignment.TopStart).padding(10.dp).size(18.dp),
                        tint = Color(0xFFFFC247)
                    )
                    FilledIconButton({ app.play(game) }, Modifier.align(Alignment.TopEnd).padding(4.dp).size(36.dp)) {
                        Icon(Icons.Filled.PlayArrow, "Play ${game.name}")
                    }
                }
            }
        }
    }
}

@Composable
private fun Stat(title: String, value: String, modifier: Modifier) {
    Panel(modifier) {
        Note(title.uppercase())
        Text(value, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary, maxLines = 1)
    }
}

@Composable
private fun Library(app: MainActivity) {
    val prefs = app.prefs
    val motion = Motion.level(prefs.raw)
    val hidden = prefs.set("hiddenGames")
    val games = app.apps.values.filter { it.isGame && it.pkg !in hidden }.sortedBy { it.name.lowercase() }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(Modifier.padding(horizontal = 16.dp)) { Header("GAME LIBRARY", "YOUR GAMES") }
        if (games.isEmpty()) {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                InfoCard("No games detected", "Installed games with Android game classification will appear here automatically.")
                ActionButton("Open menu") { app.tab = 0 }
            }
        } else LibraryGames(app, games, motion)
    }
}

@Composable
private fun LibraryGames(app: MainActivity, games: List<App>, motion: Int) {
    val prefs = app.prefs
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val start = games.indexOfFirst { it.pkg == app.librarySelectedPkg }.coerceAtLeast(0)
        val pager = rememberPagerState(initialPage = start) { games.size }
        val page = pager.currentPage.coerceIn(0, games.lastIndex)
        val selected = games[page]
        LaunchedEffect(selected.pkg) { app.librarySelectedPkg = selected.pkg }

        val cut = CutCornerShape(topStart = 36.dp, bottomEnd = 36.dp)
        val iconCut = CutCornerShape(topStart = 22.dp, bottomEnd = 22.dp)
        HorizontalPager(pager, contentPadding = PaddingValues(horizontal = 48.dp), pageSpacing = 12.dp) { i ->
            val game = games[i]
            val front = i == page
            Card(
                shape = cut,
                border = if (front) BorderStroke(2.dp, Brush.linearGradient(listOf(Brand, Brand.copy(alpha = 0.15f), Brand)))
                else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth().height(330.dp).graphicsLayer {
                    if (motion < 2) {
                        val away = ((pager.currentPage - i) + pager.currentPageOffsetFraction).absoluteValue.coerceIn(0f, 1f)
                        scaleX = lerp(1f, 0.86f, away)
                        scaleY = lerp(1f, 0.86f, away)
                        alpha = lerp(1f, 0.5f, away)
                    }
                }
            ) {
                Box(Modifier.fillMaxSize()) {
                    Backdrop(game.art, prefs.int("blur", 0))
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                        listOf(Brand.copy(alpha = 0.18f), Color.Transparent, Color.Black.copy(alpha = 0.85f)))))
                    AppIconImage(
                        game.art, 136.dp,
                        Modifier.align(Alignment.Center).padding(bottom = 36.dp).border(2.dp, Brand, iconCut),
                        iconCut
                    )
                    Column(
                        Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 18.dp, end = 40.dp, bottom = 16.dp)
                    ) {
                        Box(Modifier.size(40.dp, 3.dp).background(Brand))
                        Spacer(Modifier.height(8.dp))
                        Text(
                            game.name, style = MaterialTheme.typography.titleLarge, color = Color.White,
                            maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                        val preset = PRESETS[prefs.int("preset:${game.pkg}", 0).coerceIn(0, 3)]
                        Text(preset.uppercase(), style = MaterialTheme.typography.labelMedium,
                            letterSpacing = 2.sp, color = Color(0xFFC9CDDB))
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically) {
            if (games.size <= 10) repeat(games.size) { i ->
                Box(Modifier.padding(horizontal = 3.dp).size(if (i == page) 26.dp else 10.dp, 5.dp)
                    .background(if (i == page) Brand else MaterialTheme.colorScheme.outline, CutCornerShape(3.dp)))
            } else Text("${page + 1} / ${games.size}", style = MaterialTheme.typography.labelLarge, color = Brand)
        }

        val access = prefs.revision.let { app.hasUsageAccess() }
        val usage by produceState("…" to "…", selected.pkg, prefs.revision) {
            value = withContext(Dispatchers.IO) {
                app.gameUsageTime(selected.pkg) to app.gameStorageSize(selected.pkg)
            }
        }
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionButton("▶  PLAY NOW", primary = true) { app.play(selected) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton("Game settings", Modifier.weight(1f)) { app.popup = Popup.Game(selected, app.tab) }
                ActionButton("Speed test", Modifier.weight(1f)) { app.popup = Popup.SpeedTest }
            }
            SectionTitle("Game data")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Panel(Modifier.weight(1f)) { Detail("Played · 30 days", usage.first) }
                Panel(Modifier.weight(1f)) { Detail("Storage", usage.second) }
            }
            Panel {
                Detail("Version", app.versionName(selected.pkg))
                Detail("Package", selected.pkg)
            }
            if (!access) {
                Note("Playtime and storage details require Android Usage Access. Android may report app storage differently from downloaded game data or OBB files.")
                TextButton({ app.openUsageAccess() }) { Text("Grant Usage Access") }
            }
        }
    }
}

@Composable
private fun Detail(name: String, value: String) {
    Column {
        Note(name.uppercase())
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

/** Covers the screen while the settings are applied, with the chosen launch effect. */
@Composable
private fun LaunchScreen(app: MainActivity, game: App) {
    val prefs = app.prefs
    val motion = Motion.level(prefs.raw)
    val effect = prefs.int("launchFx", 0)
    val t = remember(game.pkg) { Animatable(if (motion == 2) 1f else 0f) }
    LaunchedEffect(game.pkg) { if (motion < 2) t.animateTo(1f, tween(850, easing = LinearEasing)) }
    BackHandler {}
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .clickable(remember { MutableInteractionSource() }, null) {},
        contentAlignment = Alignment.Center
    ) {
        if (motion < 2 && effect <= 1) Canvas(Modifier.fillMaxSize()) {
            val p = t.value
            if (p >= 1f) return@Canvas
            val reach = maxOf(size.width, size.height) / 2f
            if (effect == 0) for (i in 0 until 5) {
                val r = reach * p * (1f - i * 0.1f)
                drawArc(
                    Brand.copy(alpha = 1f - p), startAngle = p * 720f + i * 72f, sweepAngle = 235f, useCenter = false,
                    topLeft = center - androidx.compose.ui.geometry.Offset(r, r),
                    size = androidx.compose.ui.geometry.Size(r * 2, r * 2),
                    style = Stroke((2 + i).dp.toPx())
                )
            } else for (i in 0 until 36) {
                val angle = Math.toRadians(i * 10.0 + (i % 3) * 3)
                val from = reach * ((p * 1.6f + (i % 5) * 0.12f) % 1f)
                val to = from + reach * 0.18f
                val dx = cos(angle).toFloat()
                val dy = sin(angle).toFloat()
                drawLine(
                    Brand.copy(alpha = 0.85f),
                    center + androidx.compose.ui.geometry.Offset(dx * from, dy * from),
                    center + androidx.compose.ui.geometry.Offset(dx * to, dy * to),
                    3.dp.toPx()
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            AppIconImage(game.art, 112.dp, Modifier.graphicsLayer {
                if (motion < 2 && effect != 3) {
                    val s = 0.4f + 0.6f * t.value
                    scaleX = s
                    scaleY = s
                    if (effect == 2) rotationZ = 360f * t.value
                }
            })
            Spacer(Modifier.height(24.dp))
            Text("APPLYING SETTINGS", style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary, letterSpacing = 2.sp)
            Note("${game.name} · via Scale Launcher")
        }
    }
}
