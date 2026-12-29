package com.scalelauncher.app.boost

/** Facts about this phone and the current choices. */
class Device(
    val sdk: Int,
    val manufacturer: String,
    val maxRefresh: Int,
    val brightness: Int = 204,
    val timeoutMillis: Int = 600000,
    val viaShizuku: Boolean = false
)

enum class Access { SYSTEM_SETTING, SECURE_SETTING, SHELL, SHIZUKU }

enum class Section(val title: String) {
    PERFORMANCE("Performance"), DISPLAY("Display"), POWER("Power and battery"),
    NETWORK("Network"), NOTIFICATIONS("Notifications"), TOOLS("Developer and game tools")
}

class Tweak(
    val id: String,
    val section: Section,
    val title: String,
    val note: String,
    val access: Access,
    val minSdk: Int = 29,
    val maxSdk: Int = 99,
    val experimental: Boolean = false,
    /** Needs the game to be chosen. */
    val perGame: Boolean = false,
    /** Kept until turned off by hand, not restored when a game closes. */
    val manual: Boolean = false,
    private val extra: (Device) -> String? = { null },
    /** The changes still needed, an empty list if already in effect, or null if the current value cannot be read. */
    val plan: (Sys, Device, String) -> List<Change>?
) {
    /** Why this phone cannot use it, or null when it can. */
    fun unsupported(device: Device): String? = when {
        device.sdk < minSdk -> "Needs Android API $minSdk or newer"
        device.sdk > maxSdk -> "Removed by newer Android versions"
        else -> extra(device)
    }
}

object Tweaks {
    private fun setting(sys: Sys, ns: String, key: String, target: String): List<Change> {
        val now = sys.get(ns, key)
        return if (now == target) emptyList() else listOf(Change("$ns:$key", ns, key, now, target))
    }

    private fun command(id: String, apply: List<String>, undo: List<String>) =
        listOf(Change(id, apply = apply, undo = undo))

    private fun sh(sys: Sys, vararg command: String): String? =
        sys.shell(command.toList())?.takeIf { it.first }?.second?.trim()

    private fun words(line: String) = line.split(" ")

    private fun radio(sys: Sys, id: String, key: String, service: String, other: String): List<Change>? {
        val now = sys.get("global", key) ?: return null
        if (now == "0") return emptyList()
        // Never cut both connections.
        if (sys.get("global", other) == "0") return null
        return command(id, listOf("svc", service, "disable"), listOf("svc", service, "enable"))
    }

    /** The fifth word of SurfaceFlinger's debug reply says whether overlays are disabled. */
    fun overlaysDisabled(reply: String): Boolean? {
        val words = Regex("(?<![0-9a-fx])[0-9a-f]{8}(?![0-9a-f:])").findAll(reply.substringAfter("Parcel(", "")).map { it.value }.toList()
        return words.getOrNull(4)?.let { it.toLong(16) != 0L }
    }

    val all: List<Tweak> = listOf(
        Tweak("animations", Section.PERFORMANCE, "Disable animations", "Sets the three Android animation scales to zero.", Access.SECURE_SETTING) { sys, _, _ ->
            listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale")
                .flatMap { setting(sys, "global", it, "0") }
        },
        Tweak("saver_off", Section.PERFORMANCE, "Turn Battery Saver off", "Only acts if Battery Saver is on.", Access.SHELL) { sys, _, _ ->
            if (sys.get("global", "low_power") != "1") emptyList()
            else command("saver", words("cmd power set-mode 0"), words("cmd power set-mode 1"))
        },
        Tweak("samsung_cpu", Section.PERFORMANCE, "Samsung CPU responsiveness", "Samsung's own setting. One UI may ignore it.", Access.SECURE_SETTING,
            experimental = true, extra = { if (it.manufacturer.equals("samsung", true)) null else "Samsung phones only" }) { sys, _, _ ->
            setting(sys, "global", "sem_enhanced_cpu_responsiveness", "1")
        },
        Tweak("thermal", Section.PERFORMANCE, "Ignore thermal throttling status", "Risk of heat. Tells Android the phone is cool; hardware limits still apply.", Access.SHELL,
            experimental = true) { _, _, _ ->
            command("thermal", words("cmd thermalservice override-status 0"), words("cmd thermalservice reset"))
        },
        Tweak("fixed_perf", Section.PERFORMANCE, "Fixed performance mode", "Holds clocks steady. Can lower peak speed on some phones.", Access.SHELL,
            minSdk = 30, experimental = true) { _, _, _ ->
            command("fixed_perf", words("cmd power set-fixed-performance-mode-enabled true"), words("cmd power set-fixed-performance-mode-enabled false"))
        },

        Tweak("brightness", Section.DISPLAY, "Manual brightness", "Locks brightness at your chosen level.", Access.SYSTEM_SETTING) { sys, device, _ ->
            setting(sys, "system", "screen_brightness_mode", "0") + setting(sys, "system", "screen_brightness", device.brightness.toString())
        },
        Tweak("refresh", Section.DISPLAY, "Maximum refresh rate", "Asks for the screen's highest rate. Some makers override it.", Access.SHELL,
            experimental = true, extra = { if (it.maxRefresh > 60) null else "This screen is 60 Hz" }) { sys, device, _ ->
            setting(sys, "system", "peak_refresh_rate", "${device.maxRefresh}.0") + setting(sys, "system", "min_refresh_rate", "${device.maxRefresh}.0")
        },
        Tweak("landscape", Section.DISPLAY, "Lock landscape", "Turns auto-rotate off and holds landscape.", Access.SYSTEM_SETTING) { sys, _, _ ->
            setting(sys, "system", "accelerometer_rotation", "0") + setting(sys, "system", "user_rotation", "1")
        },
        Tweak("blur", Section.DISPLAY, "Disable window blur", "Turns system blur effects off.", Access.SECURE_SETTING, minSdk = 31) { sys, _, _ ->
            setting(sys, "global", "disable_window_blurs", "1")
        },
        Tweak("immersive", Section.DISPLAY, "Hide navigation bar", "System-wide immersive navigation (Android 10 only).", Access.SECURE_SETTING, maxSdk = 29) { sys, _, _ ->
            setting(sys, "global", "policy_control", "immersive.navigation=*")
        },
        Tweak("timeout", Section.DISPLAY, "Longer screen timeout", "Uses your chosen timeout while playing.", Access.SYSTEM_SETTING) { sys, device, _ ->
            setting(sys, "system", "screen_off_timeout", device.timeoutMillis.toString())
        },
        Tweak("stay_awake", Section.DISPLAY, "Stay awake while charging", "Screen stays on while plugged in.", Access.SECURE_SETTING) { sys, _, _ ->
            setting(sys, "global", "stay_on_while_plugged_in", "7")
        },

        Tweak("adaptive_battery", Section.POWER, "Adaptive Battery off", "Stops Android learning-based app limits while playing.", Access.SECURE_SETTING) { sys, _, _ ->
            setting(sys, "global", "adaptive_battery_management_enabled", "0")
        },
        Tweak("freezer", Section.POWER, "Disable cached-app freezer", "Needs a phone restart to take effect. Stays until you turn it off.", Access.SECURE_SETTING,
            minSdk = 30, experimental = true, manual = true) { sys, _, _ ->
            setting(sys, "global", "cached_apps_freezer", "disabled")
        },
        Tweak("data_saver", Section.POWER, "Data Saver", "Blocks background mobile data.", Access.SHELL) { sys, _, _ ->
            val now = sh(sys, "cmd", "netpolicy", "get", "restrict-background") ?: return@Tweak null
            when {
                now.endsWith("enabled") -> emptyList()
                now.endsWith("disabled") -> command("data_saver", words("cmd netpolicy set restrict-background true"), words("cmd netpolicy set restrict-background false"))
                else -> null
            }
        },

        Tweak("wifi_off", Section.NETWORK, "Wi-Fi off", "Play on mobile data. Shizuku only: it would cut the app's own ADB link.", Access.SHIZUKU) { sys, _, _ ->
            radio(sys, "wifi", "wifi_on", "wifi", "mobile_data")
        },
        Tweak("data_off", Section.NETWORK, "Mobile data off", "Play on Wi-Fi only. Dual-SIM phones may differ.", Access.SHELL, experimental = true) { sys, _, _ ->
            radio(sys, "mobile_data", "mobile_data", "data", "wifi_on")
        },

        Tweak("dnd", Section.NOTIFICATIONS, "Do Not Disturb", "Priority only. Left alone if already on.", Access.SHELL) { sys, _, _ ->
            val now = sys.get("global", "zen_mode") ?: return@Tweak null
            if (now != "0") emptyList()
            else command("dnd", words("cmd notification set_dnd priority"), words("cmd notification set_dnd off"))
        },
        Tweak("heads_up", Section.NOTIFICATIONS, "No heads-up pop-ups", "Some makers ignore this.", Access.SECURE_SETTING) { sys, _, _ ->
            setting(sys, "global", "heads_up_notifications_enabled", "0")
        },

        Tweak("game_mode", Section.TOOLS, "Android Game Mode: Performance", "Only games that support Game Mode react. Skipped when resolution scaling is set.", Access.SHELL,
            minSdk = 31, perGame = true) { sys, _, pkg ->
            val now = sh(sys, "cmd", "game", "list-modes", pkg).orEmpty()
            val mode = Regex("current mode: *(\\w+)").find(now)?.groupValues?.get(1)
            val old = when (mode) { "performance", "2" -> return@Tweak emptyList(); "battery", "3" -> "battery"; "custom", "4" -> "custom"; else -> "standard" }
            command("game_mode:$pkg", listOf("cmd", "game", "mode", "performance", pkg), listOf("cmd", "game", "mode", old, pkg))
        },
        Tweak("unrestricted", Section.TOOLS, "Unrestricted battery for the game", "Exempts the game from Doze while playing.", Access.SHELL, perGame = true) { sys, _, pkg ->
            val list = sh(sys, "dumpsys", "deviceidle", "whitelist") ?: return@Tweak null
            if (list.lines().any { it.split(",").getOrNull(1) == pkg }) emptyList()
            else command("unrestricted:$pkg", listOf("dumpsys", "deviceidle", "whitelist", "+$pkg"), listOf("dumpsys", "deviceidle", "whitelist", "-$pkg"))
        },
        Tweak("angle", Section.TOOLS, "Use ANGLE graphics driver", "Restart the game. Works only if this phone ships ANGLE; can break graphics.", Access.SECURE_SETTING,
            experimental = true, perGame = true) { sys, _, pkg ->
            val names = sys.get("global", "angle_gl_driver_selection_pkgs").orEmpty().split(",").filter { it.isNotBlank() }
            val values = sys.get("global", "angle_gl_driver_selection_values").orEmpty().split(",").filter { it.isNotBlank() }
            val map = LinkedHashMap<String, String>()
            names.forEachIndexed { i, name -> map[name] = values.getOrElse(i) { "default" } }
            map[pkg] = "angle"
            setting(sys, "global", "angle_gl_driver_selection_pkgs", map.keys.joinToString(",")) +
                setting(sys, "global", "angle_gl_driver_selection_values", map.values.joinToString(","))
        },
        Tweak("msaa", Section.TOOLS, "Force 4x MSAA", "OpenGL games only, after a game restart. Uses more power.", Access.SHELL, experimental = true) { sys, _, _ ->
            val now = sh(sys, "getprop", "debug.egl.force_msaa") ?: return@Tweak null
            if (now == "true") emptyList()
            else command("msaa", words("setprop debug.egl.force_msaa true"), words("setprop debug.egl.force_msaa false"))
        },
        Tweak("hw_overlays", Section.TOOLS, "Disable hardware overlays", "Forces GPU composition. Uses more power.", Access.SHELL, experimental = true) { sys, _, _ ->
            when (overlaysDisabled(sh(sys, "service", "call", "SurfaceFlinger", "1010").orEmpty())) {
                true -> emptyList()
                false -> command("hw_overlays", words("service call SurfaceFlinger 1008 i32 1"), words("service call SurfaceFlinger 1008 i32 0"))
                null -> null
            }
        }
    )

    fun find(id: String) = all.firstOrNull { it.id == id }

    val presets: List<Pair<String, Set<String>>> = listOf(
        "Off" to emptySet(),
        "Focus" to setOf("dnd", "heads_up", "timeout", "landscape"),
        "Performance" to setOf("animations", "saver_off", "refresh", "game_mode", "dnd", "heads_up", "timeout"),
        "Competitive" to setOf("animations", "saver_off", "refresh", "game_mode", "dnd", "heads_up", "timeout", "blur", "data_saver", "unrestricted", "adaptive_battery")
    )
}
