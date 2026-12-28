package com.scalelauncher.app

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/**
 * A service window has no activity behind it, so Compose needs to be given a lifecycle
 * and saved-state owner. Without them it crashes as soon as the view is attached.
 */
class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

    init {
        saved.performAttach()
        saved.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun view(context: Context, content: @Composable () -> Unit) = ComposeView(context).also {
        it.setViewTreeLifecycleOwner(this)
        it.setViewTreeSavedStateRegistryOwner(this)
        it.setContent(content)
    }

    fun destroy() { registry.currentState = Lifecycle.State.DESTROYED }
}
