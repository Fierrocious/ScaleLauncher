package com.scalelauncher.app

import android.graphics.Color

/** The fixed brand color, and color mixing for the classic overlay views. */
object Look {
    const val ACCENT: Int = 0xFFFF3D5A.toInt()

    fun mix(a: Int, b: Int, amount: Float) = Color.rgb(
        (Color.red(a) * (1 - amount) + Color.red(b) * amount).toInt(),
        (Color.green(a) * (1 - amount) + Color.green(b) * amount).toInt(),
        (Color.blue(a) * (1 - amount) + Color.blue(b) * amount).toInt()
    )
}
