package com.scalelauncher.app

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.key.Keyer
import coil.request.Options

/** The artwork Android has for an installed app. */
data class AppArt(val pkg: String)

private class AppIconFetcher(private val data: AppArt, private val options: Options) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val icon = options.context.packageManager.getApplicationIcon(data.pkg)
        return DrawableResult(drawable = icon, isSampled = false, dataSource = DataSource.DISK)
    }

    class Factory : Fetcher.Factory<AppArt> {
        override fun create(data: AppArt, options: Options, imageLoader: ImageLoader): Fetcher =
            AppIconFetcher(data, options)
    }
}

private class AppArtKeyer : Keyer<AppArt> {
    override fun key(data: AppArt, options: Options): String = "appicon:${data.pkg}"
}

private object Art {
    private var cached: ImageLoader? = null

    fun loader(context: Context): ImageLoader = cached ?: ImageLoader.Builder(context.applicationContext)
        .components {
            add(AppArtKeyer())
            add(AppIconFetcher.Factory())
        }
        .build().also { cached = it }
}

/** Loads an app icon off the main thread and keeps it cached. */
@Composable
fun AppImage(pkg: String, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Fit) {
    val context = LocalContext.current
    AsyncImage(
        model = AppArt(pkg),
        contentDescription = null,
        imageLoader = Art.loader(context),
        modifier = modifier,
        contentScale = scale
    )
}
