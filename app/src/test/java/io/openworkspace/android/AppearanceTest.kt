package io.openworkspace.android

import io.openworkspace.android.data.Area
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class AppearanceTest {
    @Test fun oldValuesMigrateWithoutLosingAccessibility() {
        val v3 = mapOf("theme" to "Night", "motion" to "Calm", "contrast" to true, "system" to true, "solid" to true)
        val look = Look.load(v3)
        assertEquals(Look(sky=Sky.Night, motion=Motion.Calm, contrast=true, system=true, solid=true),look)
        assertEquals(look,Look.load(look.values()))
    }

    @Test fun invalidValuesFallBack() {
        val corrupt = mapOf("theme" to "Sky", "motion" to 0, "season" to false, "follow" to "enabled", "blur" to "-2",
            "inset" to -1, "lens" to 25, "density" to Int.MAX_VALUE, "accent" to -1, "corners" to 0, "pins" to "Home,,Drive,Drive,Messages")
        assertEquals(Look(), Look.load(corrupt))
        assertEquals(listOf(Area.Home,Area.Apps), Look().destinations(emptySet()))
        assertEquals(Look(), Look().pin(4, Area.Drive).pin(1, Area.Settings))
    }

    @Test fun accentInputIsStrict() {
        assertEquals(0, parseAccent("#000000"))
        assertEquals(0xfafafb, parseAccent("faFaFB"))
        for (bad in listOf("-00001","##FFFFF"," aaaa1","#1234567","abcz01","0xFFFF","１２３４５６","abcdef ")) {
            assertNull(parseAccent(bad))
        }
    }

    @Test fun motionAndBatterySettingsDominateWithoutErasingPreference() {
        for (mask in 0..255) {
            fun on(bit:Int) = mask and (1 shl bit) != 0
            val raw = Look(solid=on(0), contrast=on(1), follow=on(2), lite=on(3), motion=if (on(4)) Motion.Calm else Motion.Jelly)
            val actual = raw.effective(on(5), on(6), on(7))
            val economy = on(3) || on(6)
            val solid = on(0) || on(1) || economy
            assertEquals(solid, actual.dock == Dock.Solid)
            assertEquals(solid, actual.lens == 0 && actual.blur == 0 && !actual.glow)
            assertEquals(economy || on(1), actual.season == Season.Off)
            assertEquals(economy || !on(7) || on(4), actual.motion == Motion.Calm)
            assertEquals(on(2) && on(5), actual.sky == Sky.Night)
            assertEquals(raw,Look.load(raw.values()))
        }
    }

    @Test fun allDragBoundaries() {
        for (count in 2..5) {
            val width = count * 89f
            for (x in -500..1000) {
                val index = x.coerceIn(0,width.toInt()-1) / 89
                assertEquals(index,tabAt(x.toFloat(),width,count,false))
                assertEquals(count-1-index,tabAt(x.toFloat(),width,count,true))
            }
        }
        assertNull(tabAt(2f,0f,3,true))
        assertNull(tabAt(Float.NaN,10f,5,false))
        assertNull(tabAt(0f,Float.POSITIVE_INFINITY,5,true))
    }

    @Test fun twentyThousandThemeChangesPinSwapsAndModuleRemovals() {
        val r = Random(42)
        var look = Look()
        repeat(20_000) {
            val slot = r.nextInt(3)
            val next = pinnable.random(r)
            look = look.pin(slot,next).copy(sky=Sky.entries.random(r), accent=r.nextInt(0x1000000),
                motion=Motion.entries.random(r), season=Season.entries.random(r), tempo=Tempo.entries.random(r),
                height=NavHeight.entries.random(r), dock=Dock.entries.random(r), finish=Finish.entries.random(r),
                corners=r.nextInt(8,33), density=r.nextInt(6,37), blur=r.nextInt(25), lens=r.nextInt(25),
                inset=r.nextInt(33), labels=r.nextBoolean(), haptic=r.nextBoolean(), drag=r.nextBoolean())
            val restored = Look.load(look.values())
            assertEquals(look,restored)
            assertEquals(next,restored.pins[slot])
            val allowed = pinnable.filter { r.nextBoolean() }
            val shown = restored.destinations(allowed)
            assertTrue(shown.size in 2..5)
            assertEquals(Area.Home,shown.first())
            assertEquals(Area.Apps,shown.last())
            assertEquals(shown.distinct(),shown)
            assertTrue(allowed.containsAll(shown.drop(1).dropLast(1)))
        }
    }
}
