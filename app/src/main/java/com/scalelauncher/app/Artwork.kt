package com.scalelauncher.app

import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.key.Keyer
import coil.request.Options

/** An installed app's icon. [updated] makes Coil reload it after the app is updated. */
data class AppArt(val pkg: String, val updated: Long)

private class AppArtFetcher(private val art: AppArt, private val options: Options) : Fetcher {
    override suspend fun fetch(): FetchResult = DrawableResult(
        drawable = options.context.packageManager.getApplicationIcon(art.pkg),
        isSampled = false,
        dataSource = DataSource.DISK
    )

    class Factory : Fetcher.Factory<AppArt> {
        override fun create(data: AppArt, options: Options, imageLoader: ImageLoader): Fetcher =
            AppArtFetcher(data, options)
    }
}

private class AppArtKeyer : Keyer<AppArt> {
    override fun key(data: AppArt, options: Options) = "app:${data.pkg}:${data.updated}"
}

object Art {
    private var shared: ImageLoader? = null

    fun loader(context: Context): ImageLoader = shared ?: ImageLoader.Builder(context.applicationContext)
        .components {
            add(AppArtKeyer())
            add(AppArtFetcher.Factory())
        }
        .build().also { shared = it }
}

@Composable
fun AppIconImage(art: AppArt, size: Dp, modifier: Modifier = Modifier, shape: Shape = CutCornerShape(size / 5)) {
    AsyncImage(
        model = art,
        contentDescription = null,
        imageLoader = Art.loader(LocalContext.current),
        modifier = modifier.then(Modifier.size(size)).clip(shape)
    )
}

/** A soft, enlarged copy of the icon behind a card. Without blur it is only a faint tint. */
@Composable
fun Backdrop(art: AppArt, level: Int, modifier: Modifier = Modifier) {
    val canBlur = Build.VERSION.SDK_INT >= 31 && level < 2
    AsyncImage(
        model = art,
        contentDescription = null,
        imageLoader = Art.loader(LocalContext.current),
        contentScale = ContentScale.Crop,
        alpha = if (canBlur) 0.32f else 0.08f,
        modifier = modifier.fillMaxSize()
            .then(if (canBlur) Modifier.blur(if (level == 0) 36.dp else 14.dp) else Modifier)
    )
}
