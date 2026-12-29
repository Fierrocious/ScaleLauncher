package com.scalelauncher.app

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.scalelauncher.app.boost.Boost
import com.scalelauncher.app.boost.BoostService
import com.scalelauncher.app.boost.Outcome
import com.scalelauncher.app.boost.Section
import com.scalelauncher.app.boost.Tweak
import com.scalelauncher.app.boost.Tweaks

/** The expandable live toggles inside the in-game panel. */
class DockSections(
    private val context: Context,
    private val pkg: String,
    private val accent: Int,
    private val say: (String) -> Unit
) {
    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    private fun text(value: String, size: Float, color: Int = Color.WHITE) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(color)
        setPadding(dp(8), dp(9), dp(8), dp(9))
    }

    fun addTo(column: LinearLayout) {
        for (section in Section.values()) {
            val body = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
            }
            val header = text("▸ " + section.title.uppercase(), 12f, accent).apply { typeface = Typeface.DEFAULT_BOLD }
            header.setOnClickListener {
                val show = body.visibility != View.VISIBLE
                body.visibility = if (show) View.VISIBLE else View.GONE
                header.text = (if (show) "▾ " else "▸ ") + section.title.uppercase()
                if (show && body.childCount == 0) fill(body, section)
            }
            column.addView(header)
            column.addView(body)
        }
        column.addView(text("RESTORE ALL SYSTEM SETTINGS", 12f).apply {
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setOnClickListener {
                BoostService.restoreAll(context)
                say("Restoring…")
            }
        })
    }

    private fun fill(body: LinearLayout, section: Section) {
        val device = Boost.device(context)
        Tweaks.all.filter { it.section == section && !it.manual }.forEach { tweak ->
            val why = Boost.blocked(context, tweak, device)
            val row = text(tweak.title + if (tweak.experimental) " (experimental)" else "", 13f)
            val state = text(why ?: "…", 11f, Color.parseColor("#B8B8C0"))
            state.setPadding(dp(8), 0, dp(8), dp(4))
            body.addView(row)
            body.addView(state)
            if (why != null) {
                row.alpha = 0.38f
                return@forEach
            }
            refresh(tweak, row, state)
            row.setOnClickListener { toggle(tweak, row, state) }
        }
        if (section == Section.TOOLS || section == Section.PERFORMANCE) {
            val ram = text("Free RAM now", 13f)
            ram.setOnClickListener {
                Boost.worker.execute {
                    val freed = Boost.freeRam(context)
                    ram.post { say(freed?.let { "Free RAM: ${it.first} → ${it.second} MB" } ?: "Needs ADB or Shizuku") }
                }
            }
            if (section == Section.PERFORMANCE) body.addView(ram)
        }
    }

    private fun refresh(tweak: Tweak, row: TextView, state: TextView) {
        Boost.worker.execute {
            val ours = Boost.active(context, tweak.id)
            row.post {
                state.text = if (ours) "ON · restored after the game" else "Off"
                row.setTextColor(if (ours) accent else Color.WHITE)
            }
        }
    }

    private fun toggle(tweak: Tweak, row: TextView, state: TextView) {
        state.text = "Working…"
        Boost.worker.execute {
            val message = if (Boost.active(context, tweak.id)) {
                if (Boost.revert(context, tweak.id)) null else "Could not restore yet"
            } else when (Boost.apply(context, tweak.id, pkg)) {
                Outcome.APPLIED -> {
                    BoostService.watch(context, pkg)
                    null
                }
                Outcome.ALREADY -> "Already set on this phone, left as it is"
                Outcome.SKIPPED -> "Not used: it conflicts with this game's settings"
                Outcome.FAILED -> "This phone did not accept it"
            }
            row.post { if (message != null) say(message) }
            refresh(tweak, row, state)
        }
    }
}
