package com.scalelauncher.app

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.absoluteValue
import kotlin.math.cos
import kotlin.math.sin

/** Status bar, cutout, navigation bar and keyboard space, kept even while the bars are hidden. */
private val safeInsets: WindowInsets
    @Composable get() = WindowInsets.systemBarsIgnoringVisibility
        .union(WindowInsets.displayCutout)
        .union(WindowInsets.ime)

@Composable
fun MainScreen(act: MainActivity) {
    BackHandler(enabled = act.tab == 2 && act.settingsPage.isNotEmpty()) { act.settingsPage = "" }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(safeInsets)) {
            // A side rail suits landscape and tablets; a bottom bar suits portrait phones.
            if (maxWidth > maxHeight) {
                Row(Modifier.fillMaxSize()) {
                    Rail(act)
                    Pages(act, Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    Pages(act, Modifier.weight(1f).fillMaxWidth())
                    BottomBar(act)
                }
            }
        }
        BurstOverlay(act.burstTick)
        act.launching?.let { LaunchOverlay(act, it) }
    }
    AppDialogs(act)
}

private fun openTab(act: MainActivity, index: Int) {
    act.tab = index
    act.settingsPage = ""
}

@Composable
private fun BottomBar(act: MainActivity) {
    NavigationBar(windowInsets = WindowInsets(0, 0, 0, 0)) {
        NavigationBarItem(selected = act.tab == 0, onClick = { openTab(act, 0) },
            icon = { Icon(Icons.Filled.Home, null) }, label = { Text("Menu") })
        NavigationBarItem(selected = act.tab == 1, onClick = { openTab(act, 1) },
            icon = { CoreIcon(act) }, label = { Text("Library") })
        NavigationBarItem(selected = act.tab == 2, onClick = { openTab(act, 2) },
            icon = { Icon(Icons.Filled.Settings, null) }, label = { Text("Settings") })
    }
}

@Composable
private fun Rail(act: MainActivity) {
    NavigationRail(windowInsets = WindowInsets(0, 0, 0, 0)) {
        NavigationRailItem(selected = act.tab == 0, onClick = { openTab(act, 0) },
            icon = { Icon(Icons.Filled.Home, null) }, label = { Text("Menu") })
        NavigationRailItem(selected = act.tab == 1, onClick = { openTab(act, 1) },
            icon = { CoreIcon(act) }, label = { Text("Library") })
        NavigationRailItem(selected = act.tab == 2, onClick = { openTab(act, 2) },
            icon = { Icon(Icons.Filled.Settings, null) }, label = { Text("Settings") })
    }
}

/** The lightning logo. With full animation and glow on, a light circles it. */
@Composable
private fun CoreIcon(act: MainActivity) {
    val glow = LocalMotion.current == 0 && act.store.bool("glowUi", true)
    val accent = MaterialTheme.colorScheme.primary
    Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
        if (glow) {
            val spin = rememberInfiniteTransition(label = "core")
            val angle = spin.animateFloat(0f, 360f, infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "angle")
            Canvas(Modifier.fillMaxSize()) {
                // Read inside draw, so each frame redraws only this ring.
                rotate(angle.value) {
                    drawArc(Brush.sweepGradient(listOf(accent.copy(alpha = 0f), accent)), 0f, 300f, false,
                        style = Stroke(2.dp.toPx()))
                }
            }
        }
        Icon(painterResource(R.drawable.icon_fg), "Game Library", Modifier.size(32.dp), tint = accent)
    }
}

@Composable
private fun Pages(act: MainActivity, modifier: Modifier) {
    val motion = LocalMotion.current
    AnimatedContent(
        targetState = act.tab to act.settingsPage,
        modifier = modifier,
        transitionSpec = {
            when (motion) {
                0 -> (fadeIn(tween(220)) + slideInVertically(tween(260)) { it / 14 }) togetherWith fadeOut(tween(120))
                1 -> fadeIn(tween(120)) togetherWith fadeOut(tween(90))
                else -> EnterTransition.None togetherWith ExitTransition.None
            }
        },
        label = "page"
    ) { (tab, settings) ->
        when (tab) {
            0 -> Dashboard(act)
            1 -> Library(act)
            else -> SettingsScreen(act, settings)
        }
    }
}

@Composable
fun Hero(title: String, subtitle: String) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(LocalTileShape.current)
            .background(Brush.horizontalGradient(listOf(colors.primaryContainer, colors.surfaceContainer)))
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(painterResource(R.drawable.icon_fg), null, Modifier.size(48.dp), tint = colors.primary)
        Column(Modifier.padding(start = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = colors.primary, fontWeight = FontWeight.Bold)
            Note("$subtitle  ·  ${BuildConfig.VERSION_NAME}")
        }
    }
}

@Composable
private fun Stat(title: String, value: String, detail: String, modifier: Modifier) {
    ScaleCard(modifier) {
        Note(title.uppercase())
        Text(value, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold, maxLines = 1)
        Note(detail)
    }
}

@Composable
private fun Dashboard(act: MainActivity) {
    val store = act.store
    act.resumeTick // Re-check Shizuku after returning to the app.
    val connected = act.connected
    val apps = act.apps
    val hidden = store.set("hiddenGames")
    val sort = store.int("sort", 0).coerceIn(0, 2)
    val order = compareByDescending<GameApp> { store.bool("fav:${it.pkg}") }
        .thenByDescending {
            when (sort) {
                1 -> store.long("last:${it.pkg}", 0L)
                2 -> store.int("plays:${it.pkg}", 0).toLong()
                else -> 0L
            }
        }
        .thenBy { it.name.lowercase() }
    val games = store.set("added").mapNotNull { apps[it] }.sortedWith(order)

    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) { Hero("SCALE LAUNCHER", "GAMING PERFORMANCE SUITE") }
        item(span = { GridItemSpan(maxLineSpan) }) {
            ScaleCard(Modifier.fillMaxWidth(), onClick = { act.connectShizuku() }, lit = connected) {
                Text(if (connected) "● ONLINE  Shizuku connected" else "○ OFFLINE  Tap to connect")
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val detected = apps.values.count { it.isGame }
                Stat("Library", apps.values.count { it.isGame && it.pkg !in hidden }.toString(), "Games", Modifier.weight(1f))
                Stat("Detected", detected.toString(), "Game apps", Modifier.weight(1f))
                Stat("Access", if (act.shizukuReady()) "READY" else "SETUP", "Shizuku", Modifier.weight(1f))
            }
        }
        if (store.bool("everConnected") && !rikka.shizuku.Shizuku.pingBinder()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionCard("SHIZUKU STOPPED", "This normally happens after a reboot. With a PC, run the Shizuku command again in PowerShell. Without one, open Shizuku and tap Start (Wi-Fi needed).")
                    ScaleButton("Open Shizuku") { act.openShizuku() }
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            ScaleButton("＋ ADD APP", primary = true) { act.dialog = AppDialog.AddApp }
        }
        if (games.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Note(if (apps.isEmpty()) "Loading apps..." else "No apps yet. Tap ADD APP.")
            }
        } else {
            item(span = { GridItemSpan(maxLineSpan) }) {
                ChoiceChips(listOf("A-Z", "Recent", "Most played"), sort) { picked -> store.edit { it.putInt("sort", picked) } }
            }
            items(games, key = { it.pkg }) { app -> GameCard(act, app) }
        }
    }
}

@Composable
private fun GameCard(act: MainActivity, app: GameApp) {
    val store = act.store
    val percent = store.int(app.pkg, 100)
    val preset = PRESETS[store.int("preset:${app.pkg}", 0).coerceIn(0, PRESETS.lastIndex)]
    val favorite = store.bool("fav:${app.pkg}")
    ScaleCard(Modifier.fillMaxWidth(), onClick = { act.dialog = AppDialog.Game(app) }, lit = favorite) {
        AppImage(app.pkg, Modifier.size(76.dp).align(Alignment.CenterHorizontally).clip(MaterialTheme.shapes.large))
        Spacer(Modifier.height(8.dp))
        Text((if (favorite) "★ " else "") + app.name, Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
            minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(if (act.tunable(app)) "$percent% · $preset" else preset, Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary, maxLines = 1)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            IconButton(onClick = { store.edit { it.putBoolean("fav:${app.pkg}", !favorite) } }) {
                Icon(Icons.Filled.Star, "Favorite",
                    tint = if (favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FilledIconButton(onClick = { act.play(app) }) { Icon(Icons.Filled.PlayArrow, "Play") }
        }
    }
}

@Composable
private fun Library(act: MainActivity) {
    val hidden = act.store.set("hiddenGames")
    val games = act.apps.values.filter { it.isGame && it.pkg !in hidden }.sortedBy { it.name.lowercase() }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Hero("GAME LIBRARY", "YOUR GAMES")
        if (games.isEmpty()) {
            SectionCard("NO GAMES DETECTED", "Installed games with Android game classification will appear here automatically.")
            ScaleButton("OPEN MENU") { openTab(act, 0) }
        } else Carousel(act, games)
    }
}

@Composable
private fun Carousel(act: MainActivity, games: List<GameApp>) {
    val start = games.indexOfFirst { it.pkg == act.librarySelected }.coerceAtLeast(0)
    val pager = rememberPagerState(initialPage = start) { games.size }
    val index = pager.currentPage.coerceIn(0, games.lastIndex)
    val selected = games[index]
    val motion = LocalMotion.current
    val blur = LocalBlur.current
    LaunchedEffect(selected.pkg) { act.librarySelected = selected.pkg }

    Box(Modifier.fillMaxWidth().height(230.dp).clip(LocalTileShape.current)) {
        // Soft backdrop made from the selected game's artwork.
        var backdrop = Modifier.matchParentSize().alpha(0.16f)
        if (blur > 0 && Build.VERSION.SDK_INT >= 31) backdrop = backdrop.blur(if (blur == 2) 32.dp else 12.dp)
        AppImage(selected.pkg, backdrop, ContentScale.Crop)
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 80.dp)) { page ->
            val game = games.getOrNull(page) ?: return@HorizontalPager
            Column(
                Modifier.fillMaxSize().graphicsLayer {
                    if (motion != 2) {
                        val away = ((pager.currentPage - page) + pager.currentPageOffsetFraction).absoluteValue.coerceIn(0f, 1f)
                        scaleX = 1f - 0.28f * away
                        scaleY = 1f - 0.28f * away
                        alpha = 1f - 0.6f * away
                    }
                },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                AppImage(game.pkg, Modifier.size(128.dp).clip(MaterialTheme.shapes.extraLarge)
                    .clickable { act.dialog = AppDialog.Game(game) })
                Spacer(Modifier.height(10.dp))
                Text(game.name, textAlign = TextAlign.Center, fontWeight = FontWeight.Bold, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
            }
        }
    }
    Note("${index + 1} / ${games.size} GAMES  ·  Swipe to browse", Modifier.fillMaxWidth())
    ScaleButton("▶ PLAY NOW", primary = true) { act.play(selected) }
    ScaleButton("OPEN GAME SETTINGS") { act.dialog = AppDialog.Game(selected) }
    ScaleButton("INTERNET SPEED TEST") { act.dialog = AppDialog.SpeedTest }
    GameDetails(act, selected)
}

@Composable
private fun GameDetails(act: MainActivity, app: GameApp) {
    val refresh = act.resumeTick
    // Reading usage data can be slow, so it runs off the main thread.
    val details by produceState(initialValue = Triple("…", "…", "…"), app.pkg, refresh) {
        value = Triple("…", "…", "…")
        value = withContext(Dispatchers.IO) {
            val version = runCatching { act.packageManager.getPackageInfo(app.pkg, 0).versionName }.getOrNull()
            Triple(version ?: "Unavailable", act.gameUsageTime(app.pkg), act.gameStorageSize(app.pkg))
        }
    }
    @Composable
    fun line(name: String, value: String) {
        ScaleCard(Modifier.fillMaxWidth()) {
            Text(name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            Text(value)
        }
    }
    line("PACKAGE", app.pkg)
    line("VERSION", details.first)
    line("PLAYTIME · LAST 30 DAYS", details.second)
    line("APP STORAGE", details.third)
    if (!act.hasUsageAccess()) {
        Note("Playtime and storage details require Android Usage Access. Android may report app storage differently from downloaded game data or OBB files.")
        ScaleButton("GRANT USAGE ACCESS") { act.openUsageAccess() }
    } else Note("Usage Access is enabled. Playtime and app storage details are available.")
}

/** A short ring burst shown when a setting is switched on. */
@Composable
private fun BurstOverlay(tick: Int) {
    val progress = remember { Animatable(1f) }
    // Remember where we started so returning to the screen does not replay it.
    val first = remember { tick }
    LaunchedEffect(tick) {
        if (tick != first) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(450))
        }
    }
    val accent = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxSize()) {
        val t = progress.value
        if (t < 1f) for (i in 0..2) {
            val part = (t * 1.5f - i * 0.22f).coerceIn(0f, 1f)
            if (part > 0f) drawCircle(accent.copy(alpha = (1f - part) * 0.9f), maxOf(size.width, size.height) / 2f * part,
                style = Stroke(3.dp.toPx()))
        }
    }
}

/** Covers the screen while settings are applied before a game opens. */
@Composable
private fun LaunchOverlay(act: MainActivity, app: GameApp) {
    val motion = LocalMotion.current
    val effect = act.store.int("launchFx", 0)
    val progress = remember { Animatable(if (motion == 2) 1f else 0f) }
    LaunchedEffect(Unit) { if (motion != 2) progress.animateTo(1f, tween(850)) }
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.fillMaxSize().background(colors.background)
            // Swallows taps while the game is starting.
            .clickable(remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center
    ) {
        if (motion == 0 && effect <= 2) Canvas(Modifier.fillMaxSize()) {
            val t = progress.value
            val reach = maxOf(size.width, size.height) / 2f
            if (t >= 1f) return@Canvas
            when (effect) {
                0 -> for (i in 0 until 5) rotate(t * 720f + i * 72f) {
                    val r = reach * t
                    drawArc(colors.primary.copy(alpha = 1f - t), 20f, 235f, false,
                        topLeft = Offset(center.x - r, center.y - r), size = androidx.compose.ui.geometry.Size(r * 2, r * 2),
                        style = Stroke((2f + i * 0.5f).dp.toPx()))
                }
                1 -> for (i in 0 until 36) {
                    val angle = Math.toRadians(i * 10.0 + (i % 3) * 3).toFloat()
                    val from = reach * ((t * 1.6f + (i % 5) * 0.12f) % 1f)
                    val to = from + reach * 0.18f
                    drawLine(colors.primary, Offset(center.x + from * cos(angle), center.y + from * sin(angle)),
                        Offset(center.x + to * cos(angle), center.y + to * sin(angle)), 3.dp.toPx())
                }
                else -> for (i in 0..2) {
                    val part = (t * 1.5f - i * 0.22f).coerceIn(0f, 1f)
                    if (part > 0f) drawCircle(colors.primary.copy(alpha = 1f - part), reach * part, style = Stroke(3.dp.toPx()))
                }
            }
        }
        Column(
            Modifier.graphicsLayer { alpha = if (motion == 2) 1f else (progress.value * 4f).coerceAtMost(1f) },
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AppImage(app.pkg, Modifier.size(112.dp).clip(CircleShape).graphicsLayer {
                if (motion == 0 && effect != 3) {
                    val s = 0.4f + 0.6f * progress.value
                    scaleX = s
                    scaleY = s
                    if (effect == 2) rotationZ = 360f * progress.value
                }
            })
            Spacer(Modifier.height(24.dp))
            Text("APPLYING SETTINGS", style = MaterialTheme.typography.headlineSmall, color = colors.primary)
            Text(app.name + "\nvia Scale Launcher", textAlign = TextAlign.Center, color = colors.secondary)
        }
    }
}
