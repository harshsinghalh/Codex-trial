package io.openworkspace.android

import io.openworkspace.android.data.Area

enum class Sky(val title: String) { Light("Light Sky"), Night("Midnight Aurora"), Black("Pitch Black") }
enum class Motion { Calm, Normal, Bouncy, Jelly }
enum class Finish { Frosted, Outlined, Solid }
enum class Dock { Liquid, Frosted, Solid }
enum class Season { Off, Sakura, Snow, Stars }
enum class Tempo(val factor: Float) { Slow(.6f), Gentle(1f), Breezy(1.65f) }
enum class NavHeight(val heightDp: Int) { Compact(60), Regular(68), Tall(78) }
enum class Accent(val rgb: Int) {
    Citron(0xeff47e), Sakura(0xffa9c8), Ocean(0x72caff), Jade(0x65e0bb),
    Iris(0xc0acff), Honey(0xffcb65), Ember(0xff906e), Pearl(0xe2e6fb)
}

val pinnable = listOf(Area.Drive, Area.Tasks, Area.Chat, Area.Inbox, Area.Search, Area.Calendar,
    Area.People, Area.Projects, Area.Mail, Area.Meetings, Area.Approvals, Area.Forms, Area.Sites, Area.Flows)
val defaults = pinnable.take(3)

fun tabAt(x: Float, width: Float, count: Int, rtl: Boolean): Int? {
    if (!x.isFinite() || !width.isFinite() || width <= 0 || count !in 1..5) return null
    val index = (x.coerceIn(0f, width) * count / width).toInt().coerceIn(0, count - 1)
    return if (rtl) count - index - 1 else index
}

fun parseAccent(s: String) = s.removePrefix("#").takeIf { it.matches(Regex("[a-fA-F0-9]{6}")) }?.toIntOrNull(16)

private inline fun <reified T: Enum<T>> Map<String,*>.choice(k: String, fallback: T) =
    enumValues<T>().firstOrNull { it.name == this[k] } ?: fallback

data class Look(
    val sky: Sky = Sky.Light, val solid: Boolean = false, val contrast: Boolean = false,
    val system: Boolean = false, val motion: Motion = Motion.Normal, val follow: Boolean = false,
    val accent: Int = Accent.Citron.rgb, val finish: Finish = Finish.Frosted, val corners: Int = 24,
    val dock: Dock = Dock.Liquid, val height: NavHeight = NavHeight.Regular, val inset: Int = 14,
    val labels: Boolean = true, val drag: Boolean = true, val haptic: Boolean = true,
    val blur: Int = 16, val lens: Int = 12, val glow: Boolean = true,
    val season: Season = Season.Sakura, val density: Int = 16, val tempo: Tempo = Tempo.Gentle,
    val homeOnly: Boolean = true, val lite: Boolean = false, val pins: List<Area> = defaults
) {
    fun effective(night: Boolean, saver: Boolean, animations: Boolean): Look {
        val economy = saver || lite
        val opaque = solid || contrast
        val plain = economy || opaque || dock == Dock.Solid
        return copy(
            sky = if (!follow) sky else if (night) Sky.Night else Sky.Light,
            motion = if (!animations || economy) Motion.Calm else motion,
            solid = opaque, finish = if (opaque) Finish.Solid else finish,
            season = if (economy || contrast) Season.Off else season,
            dock = if (plain) Dock.Solid else dock, blur = if (plain) 0 else blur,
            glow = glow && !plain, lens = if (plain || dock != Dock.Liquid) 0 else lens
        )
    }

    fun destinations(available: Collection<Area>) = listOf(Area.Home) +
        (pins + defaults).distinct().filter { it in pinnable && it in available }.take(3) + Area.Apps

    fun pin(index: Int, area: Area): Look {
        if (index !in pins.indices || area !in pinnable) return this
        val result = pins.toMutableList()
        val old = result.indexOf(area)
        if (old >= 0) result[old] = result[index]
        result[index] = area
        return copy(pins = result)
    }

    fun values() = mapOf<String, Any>(
        "theme" to sky.name, "solid" to solid, "contrast" to contrast, "system" to system,
        "motion" to motion.name, "follow" to follow, "accent" to accent, "finish" to finish.name,
        "corners" to corners, "dock" to dock.name, "height" to height.name, "inset" to inset,
        "labels" to labels, "drag" to drag, "haptic" to haptic, "blur" to blur, "lens" to lens,
        "glow" to glow, "season" to season.name, "density" to density, "tempo" to tempo.name,
        "homeOnly" to homeOnly, "lite" to lite, "pins" to pins.joinToString(",") { it.name }
    )

    companion object {
        fun load(p: Map<String,*>) : Look {
            fun flag(k: String, fallback: Boolean = false) = p[k] as? Boolean ?: fallback
            fun num(k: String, fallback: Int, valid: IntRange) = (p[k] as? Int)?.takeIf { it in valid } ?: fallback
            val saved = (p["pins"] as? String).orEmpty().take(96).split(",")
            val pins = (saved.mapNotNull { token -> pinnable.find { it.name == token } } + defaults).distinct().take(3)
            return Look(p.choice("theme", Sky.Light),flag("solid"),flag("contrast"),flag("system"),
                p.choice("motion",Motion.Normal),flag("follow"),num("accent",Accent.Citron.rgb,0..0xffffff),
                p.choice("finish",Finish.Frosted),num("corners",24,8..32),p.choice("dock",Dock.Liquid),
                p.choice("height",NavHeight.Regular),num("inset",14,0..32),flag("labels",true),
                flag("drag",true),flag("haptic",true),num("blur",16,0..24),num("lens",12,0..24),
                flag("glow",true),p.choice("season",Season.Sakura),num("density",16,6..36),
                p.choice("tempo",Tempo.Gentle),flag("homeOnly",true),flag("lite"),pins)
        }
    }
}
