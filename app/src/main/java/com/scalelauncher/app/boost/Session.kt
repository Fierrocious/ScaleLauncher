package com.scalelauncher.app.boost

/** Decides when a game session ends. Pure, so it can be tested. */
class Session(val pkg: String, private val startedAt: Long) {
    enum class Step { KEEP, REAPPLY, END }

    private var seen = false
    private var awaySince = 0L
    private var ticks = 0

    /**
     * [front] is the package on screen, null if unknown. [closed] is asked only while the game
     * is away, and is true once its process ended or it was swiped from recents.
     */
    fun tick(front: String?, now: Long, closed: () -> Boolean): Step {
        ticks++
        if (front == null) return Step.KEEP
        if (front == pkg) {
            seen = true
            awaySince = 0
            // Makers often override settings during the first seconds of a launch.
            return if (now - startedAt < 30_000 || ticks % 10 == 0) Step.REAPPLY else Step.KEEP
        }
        if (!seen) return if (now - startedAt > 60_000) Step.END else Step.KEEP
        if (awaySince == 0L) {
            awaySince = now
            return Step.KEEP
        }
        return if (now - awaySince >= AWAY_LIMIT || closed()) Step.END else Step.KEEP
    }

    companion object { const val AWAY_LIMIT = 15_000L }
}
