package com.scalelauncher.app

import com.scalelauncher.app.adb.AdbConnection
import com.scalelauncher.app.boost.Change
import com.scalelauncher.app.boost.Device
import com.scalelauncher.app.boost.Engine
import com.scalelauncher.app.boost.JournalStore
import com.scalelauncher.app.boost.Session
import com.scalelauncher.app.boost.Sys
import com.scalelauncher.app.boost.Tweaks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class Phone : Sys {
    val settings = mutableMapOf<String, String>()
    val ran = mutableListOf<String>()
    val rejected = mutableSetOf<String>()
    var shellUp = true
    var writable = true
    override val hasShell get() = shellUp
    override fun shell(command: List<String>): Pair<Boolean, String>? {
        if (!shellUp) return null
        val line = command.joinToString(" ")
        ran += line
        val out = when (line) {
            "cmd netpolicy get restrict-background" -> "Restrict background status: disabled"
            "dumpsys deviceidle whitelist" -> "system,com.android.shell,2000"
            "getprop debug.egl.force_msaa" -> ""
            else -> ""
        }
        return (line !in rejected) to out
    }
    override fun get(namespace: String, key: String) = settings["$namespace:$key"]
    override fun put(namespace: String, key: String, value: String?): Boolean {
        if (!writable || key in rejected) return false
        if (value == null) settings.remove("$namespace:$key") else settings["$namespace:$key"] = value
        return true
    }
}

private class Memory : JournalStore {
    var text = ""
    override fun read() = text
    override fun write(text: String) { this.text = text }
}

class BoostTest {
    private val device = Device(34, "samsung", 120)
    private fun applyAll(engine: Engine, phone: Phone, ids: List<String>) = ids.forEach { id ->
        Tweaks.find(id)!!.plan(phone, device, "com.game")!!.forEach { engine.apply(it.copy(owner = "com.game", tweak = id)) }
    }

    @Test fun everyTweakRestoresTheExactOriginalSettings() {
        val phone = Phone()
        phone.settings.putAll(mapOf("global:window_animation_scale" to "0.5", "system:screen_brightness" to "33",
            "system:screen_brightness_mode" to "1", "global:wifi_on" to "1", "global:mobile_data" to "1",
            "global:zen_mode" to "0", "global:angle_gl_driver_selection_pkgs" to "a.b",
            "global:angle_gl_driver_selection_values" to "native"))
        val before = phone.settings.toMap()
        val engine = Engine(phone, Memory())
        applyAll(engine, phone, Tweaks.all.map { it.id }.filter { it != "hw_overlays" && it != "data_off" })
        assertTrue(phone.settings != before)
        assertTrue(engine.restore().isEmpty())
        assertEquals(before, phone.settings)
        assertTrue(engine.pending().isEmpty())
    }

    @Test fun secondApplyKeepsTheFirstSnapshot() {
        val phone = Phone().apply { settings["system:screen_off_timeout"] = "30000" }
        val engine = Engine(phone, Memory())
        applyAll(engine, phone, listOf("timeout"))
        engine.apply(Change("system:screen_off_timeout", "system", "screen_off_timeout", "600000", "120000"))
        engine.restore()
        assertEquals("30000", phone.settings["system:screen_off_timeout"])
    }

    @Test fun journalIsWrittenBeforeThePhoneIsTouched() {
        val store = Memory()
        val phone = object : Sys {
            override val hasShell = true
            override fun shell(command: List<String>): Pair<Boolean, String> {
                assertTrue(store.text.isNotEmpty())
                return true to ""
            }
            override fun get(namespace: String, key: String): String? = null
            override fun put(namespace: String, key: String, value: String?) = false
        }
        assertTrue(Engine(phone, store).apply(Change("x", apply = listOf("a"), undo = listOf("b"))))
    }

    @Test fun rejectedChangeIsReportedAndLeavesNothingBehind() {
        val phone = Phone().apply { rejected += "cmd netpolicy set restrict-background true" }
        val engine = Engine(phone, Memory())
        val change = Tweaks.find("data_saver")!!.plan(phone, device, "")!!.single()
        assertTrue(!engine.apply(change))
        assertTrue(engine.pending().isEmpty())
    }

    @Test fun unrestorableEntriesSurviveUntilTheShellReturns() {
        val phone = Phone()
        val store = Memory()
        applyAll(Engine(phone, store), phone, listOf("data_saver"))
        phone.shellUp = false
        assertEquals(1, Engine(phone, store).restore().size)
        phone.shellUp = true
        assertTrue(Engine(phone, store).restore().isEmpty())
        assertEquals("cmd netpolicy set restrict-background false", phone.ran.last())
    }

    @Test fun overriddenSettingIsReappliedUnlessReleased() {
        val phone = Phone()
        val engine = Engine(phone, Memory())
        applyAll(engine, phone, listOf("stay_awake"))
        phone.settings["global:stay_on_while_plugged_in"] = "0"
        assertEquals(1, engine.reapply())
        engine.release("global:stay_on_while_plugged_in")
        phone.settings["global:stay_on_while_plugged_in"] = "0"
        assertEquals(0, engine.reapply())
    }

    @Test fun neverCutsBothRadios() {
        val phone = Phone().apply { settings["global:wifi_on"] = "1"; settings["global:mobile_data"] = "0" }
        assertEquals(null, Tweaks.find("wifi_off")!!.plan(phone, device, ""))
    }

    @Test fun unsupportedPhonesAreDetected() {
        val pixel = Device(33, "Google", 60)
        assertTrue(listOf("samsung_cpu", "refresh", "immersive").all { Tweaks.find(it)!!.unsupported(pixel) != null })
    }

    @Test fun sessionEndsAfterAwayGraceOrClose() {
        val s = Session("g", 0)
        assertEquals(Session.Step.KEEP, s.tick("launcher", 5_000) { true })
        s.tick("g", 6_000) { false }
        assertEquals(Session.Step.KEEP, s.tick("home", 40_000) { false })
        assertEquals(Session.Step.KEEP, s.tick("home", 50_000) { false })
        assertEquals(Session.Step.END, s.tick("home", 55_000) { false })
        val closed = Session("g", 0).apply { tick("g", 1) { false }; tick("home", 2) { false } }
        assertEquals(Session.Step.END, closed.tick("home", 3) { true })
    }

    @Test fun shellQuotingAndJournalRoundTrip() {
        assertEquals("sh -c 'a '\\''b'\\'' | c'", AdbConnection.quote(arrayOf("sh", "-c", "a 'b' | c")))
        val c = Change("i", "global", "k", null, "a\tb\n", listOf("x", "y z"), emptyList(), "o", "t")
        assertEquals(c, Change.decode(c.encode()))
        assertEquals(true to false, (Tweaks.overlaysDisabled("Result: Parcel(00000000 00000000 00000000 00000000 00000001 '....')") == true) to
            (Tweaks.overlaysDisabled("Result: Parcel(NULL)") != null))
    }
}
