package com.scalelauncher.app

import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/** Material 3 shell; legacy feature pages remain hosted while feature migration is staged. */
@Composable
fun ScaleLauncherComposeShell(
    content: View, selectedTab: Int, dark: Boolean,
    accent: Int, surface: Int, background: Int, foreground: Int, muted: Int,
    onTabSelected: (Int) -> Unit
) {
    val accentColor = Color(accent)
    val surfaceColor = Color(surface)
    val backgroundColor = Color(background)
    val foregroundColor = Color(foreground)
    val scheme = if (dark) darkColorScheme(
        primary = accentColor, onPrimary = backgroundColor, background = backgroundColor,
        surface = surfaceColor, onSurface = foregroundColor, secondary = accentColor.copy(alpha = .8f)
    ) else lightColorScheme(
        primary = accentColor, onPrimary = Color.White, background = backgroundColor,
        surface = surfaceColor, onSurface = foregroundColor, secondary = accentColor.copy(alpha = .8f)
    )
    MaterialTheme(colorScheme = scheme) {
        Scaffold(
            containerColor = backgroundColor,
            bottomBar = {
                NavigationBar(containerColor = surfaceColor, tonalElevation = 8.dp) {
                    NavigationBarItem(selected = selectedTab == 0, onClick = { onTabSelected(0) },
                        icon = { Icon(Icons.Rounded.GridView, "Menu") }, label = { Text("Menu") })
                    NavigationBarItem(selected = selectedTab == 1, onClick = { onTabSelected(1) },
                        icon = { Icon(Icons.Rounded.Bolt, "Game library") }, label = { Text("Library") })
                    NavigationBarItem(selected = selectedTab == 2, onClick = { onTabSelected(2) },
                        icon = { Icon(Icons.Rounded.Settings, "Settings") }, label = { Text("Settings") })
                }
            }
        ) { padding ->
            Column(Modifier.fillMaxSize().background(backgroundColor).padding(bottom = padding.calculateBottomPadding())) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    color = surfaceColor, shape = RoundedCornerShape(22.dp), tonalElevation = 3.dp
                ) {
                    Row(Modifier.padding(horizontal = 18.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Surface(color = accentColor.copy(alpha = .14f), shape = RoundedCornerShape(16.dp)) {
                            Icon(Icons.Rounded.Bolt, null, tint = accentColor, modifier = Modifier.padding(12.dp).size(28.dp))
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text("SCALE LAUNCHER", style = MaterialTheme.typography.titleMedium, color = foregroundColor)
                            Text("GAMING PERFORMANCE SUITE  ·  2.4.0",
                                style = MaterialTheme.typography.labelSmall, color = Color(muted))
                        }
                        Surface(color = accentColor.copy(alpha = .13f), shape = RoundedCornerShape(50)) {
                            Text("READY", Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                color = accentColor, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                AndroidView(factory = { content }, modifier = Modifier.fillMaxSize())
            }
        }
    }
}
