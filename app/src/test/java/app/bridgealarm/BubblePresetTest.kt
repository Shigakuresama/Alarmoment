package app.bridgealarm

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BubblePresetTest {
    private val saved =
        BubbleRule(
            text = "Bring the water",
            from = 8 * 60,
            until = 20 * 60,
            frequency = BubbleFrequency.FIXED,
            every = 45,
            minimum = 12,
            maximum = 34,
            enabled = true,
            persistent = true,
            dock = BubbleDock.TOP_LEFT,
            color = BubbleColor.FOREST,
            size = BubbleSize.XL,
            effect = BubbleEffect.SHIMMER,
            opacity = 40,
            textOpacity = 80,
            speedPercent = 150,
            direction = BubbleDirection.LEFT,
        )

    private data class Look(
        val color: BubbleColor,
        val size: BubbleSize,
        val font: BubbleFont,
        val effect: BubbleEffect,
        val opacity: Int,
        val textOpacity: Int,
        val direction: BubbleDirection,
        val speed: Int,
    )

    private fun BubbleRule.look() =
        Look(color, size, font, effect, opacity, textOpacity, direction, speedPercent)

    @Test
    fun eachPresetHasItsDesignedLook() {
        val expected =
            mapOf(
                BubblePreset.HIGH_CONTRAST to
                    Look(
                        BubbleColor.NIGHT,
                        BubbleSize.LARGE,
                        BubbleFont.SYSTEM,
                        BubbleEffect.PLAIN,
                        100,
                        100,
                        BubbleDirection.STILL,
                        100,
                    ),
                BubblePreset.SOFT_PILL to
                    Look(
                        BubbleColor.OCEAN,
                        BubbleSize.MEDIUM,
                        BubbleFont.SYSTEM,
                        BubbleEffect.PLAIN,
                        75,
                        95,
                        BubbleDirection.UP,
                        75,
                    ),
                BubblePreset.MINIMAL_CORNER to
                    Look(
                        BubbleColor.SUNSET,
                        BubbleSize.SMALL,
                        BubbleFont.MONO,
                        BubbleEffect.PLAIN,
                        70,
                        90,
                        BubbleDirection.STILL,
                        75,
                    ),
                BubblePreset.PLAYFUL to
                    Look(
                        BubbleColor.BERRY,
                        BubbleSize.MEDIUM,
                        BubbleFont.BOOK,
                        BubbleEffect.PULSE,
                        80,
                        100,
                        BubbleDirection.MIX,
                        100,
                    ),
            )
        assertEquals(BubblePreset.entries.toSet(), expected.keys)
        for ((preset, look) in expected) {
            val applied = preset.applyTo(saved)
            assertEquals(preset.name, look, applied.look())
            assertTrue(preset.name, applied.valid)
            assertTrue(preset.name, preset.textOpacity >= BubbleRule.TEXT_OPACITY_FLOOR)
            assertTrue(preset.name, preset.speedPercent in BubbleRule.speedRange)
            assertEquals(0, (preset.speedPercent - BubbleRule.speedRange.first) % 25)
        }
        // Four distinct looks, so at most one card is ever selected.
        assertEquals(4, BubblePreset.entries.map { it.applyTo(saved).look() }.toSet().size)
    }

    @Test
    fun applyingAPresetKeepsTextScheduleSwitchAndPosition() {
        for (preset in BubblePreset.entries) {
            val applied = preset.applyTo(saved)
            assertEquals(saved.text, applied.text)
            assertEquals(saved.from, applied.from)
            assertEquals(saved.until, applied.until)
            assertEquals(saved.frequency, applied.frequency)
            assertEquals(saved.every, applied.every)
            assertEquals(saved.minimum, applied.minimum)
            assertEquals(saved.maximum, applied.maximum)
            assertEquals(saved.enabled, applied.enabled)
            assertEquals(saved.persistent, applied.persistent)
            assertEquals(saved.dock, applied.dock)
            // Nothing else changes besides the eight look fields.
            assertEquals(
                saved,
                applied.copy(
                    color = saved.color,
                    size = saved.size,
                    font = saved.font,
                    effect = saved.effect,
                    opacity = saved.opacity,
                    textOpacity = saved.textOpacity,
                    direction = saved.direction,
                    speedPercent = saved.speedPercent,
                ),
            )
        }
    }

    @Test
    fun customIsDerivedFromTheFieldsAndClearsWhenAPresetIsRestored() {
        assertNull(BubblePreset.of(saved))
        for (preset in BubblePreset.entries) {
            val applied = preset.applyTo(saved)
            assertEquals(preset, BubblePreset.of(applied))
            // Any single detail change turns the look into Custom.
            val changed =
                listOf(
                    applied.copy(color = BubbleColor.AURORA),
                    applied.copy(size = BubbleSize.XL),
                    applied.copy(font = if (preset.font == BubbleFont.MONO) BubbleFont.SYSTEM else BubbleFont.MONO),
                    applied.copy(effect = BubbleEffect.SHIMMER),
                    applied.copy(opacity = applied.opacity - 5),
                    applied.copy(textOpacity = applied.textOpacity - 5),
                    applied.copy(direction = BubbleDirection.LEFT),
                    applied.copy(speedPercent = 200),
                )
            for (rule in changed) assertNull("$preset $rule", BubblePreset.of(rule))
            // Text, schedule and position are not part of the look.
            assertEquals(
                preset,
                BubblePreset.of(
                    applied.copy(
                        text = "Stretch",
                        every = 5,
                        persistent = !applied.persistent,
                        dock = BubbleDock.CENTER,
                    ),
                ),
            )
            // Reverting the detail selects the preset again.
            assertEquals(preset, BubblePreset.of(applied.copy(size = BubbleSize.XL).copy(size = applied.size)))
        }
    }

    @Test
    fun textIsNeverDrawnBelowTheFloorButOldValuesAreKept() {
        assertEquals(70, BubbleRule.TEXT_OPACITY_FLOOR)
        assertEquals(70..100, BubbleRule.editableTextOpacity)
        for (stored in listOf(20, 35, 50, 65, 69)) {
            val old = saved.copy(textOpacity = stored)
            assertTrue("A saved $stored % reminder must still load", old.valid)
            assertEquals(70, old.shownTextOpacity)
            assertEquals(.7f, old.textAlpha, .001f)
            val back = BubbleCodec.read(BubbleCodec.write(listOf(BubbleEntry("old", old))))
            // Loading and saving again never rewrites the stored value.
            assertEquals(stored, back.single().rule.textOpacity)
        }
        assertEquals(.85f, saved.copy(textOpacity = 85).textAlpha, .001f)
        assertEquals(1f, saved.copy(textOpacity = 100).textAlpha, .001f)
    }

    @Test
    fun remindersSavedBeforePresetsLoadExactlyAsTheyWere() {
        // The JSON a 0.5.8 phone wrote, including one reminder from before textOpacity, speed,
        // persistent and dock existed.
        val archive =
            JSONArray()
                .put(
                    JSONObject(
                        """{"id":"a","text":"Bring the water","from":540,"until":1080,"font":"SYSTEM",
                        "opacity":85,"direction":"MIX","frequency":"RANDOM","every":30,"minimum":30,
                        "maximum":60,"color":"NIGHT","size":"MEDIUM","effect":"PLAIN","enabled":true,
                        "next":0,"shown":0}""",
                    ),
                )
                .put(
                    JSONObject(BubbleCodec.encode(saved).toString())
                        .put("id", "b")
                        .put("enabled", false)
                        .put("next", 0)
                        .put("shown", 0)
                        .put("textOpacity", 45),
                )
                .toString()
        val (old, styled) = BubbleCodec.read(archive)
        assertEquals(
            BubbleRule(
                text = "Bring the water",
                from = 540,
                until = 1080,
                font = BubbleFont.SYSTEM,
                opacity = 85,
                direction = BubbleDirection.MIX,
                frequency = BubbleFrequency.RANDOM,
                every = 30,
                minimum = 30,
                maximum = 60,
                color = BubbleColor.NIGHT,
                size = BubbleSize.MEDIUM,
                effect = BubbleEffect.PLAIN,
                textOpacity = 100,
                speedPercent = 100,
                persistent = false,
                dock = BubbleDock.BOTTOM_RIGHT,
                enabled = true,
            ),
            old.rule,
        )
        assertEquals(saved.copy(enabled = false, textOpacity = 45), styled.rule)
        // Neither matches a preset, so the editor shows Custom rather than changing them.
        assertNull(BubblePreset.of(old.rule))
        assertNull(BubblePreset.of(styled.rule))
        // The model's own defaults, which older saved data and the legacy migration rely on,
        // are unchanged by presets.
        val defaults = BubbleRule()
        assertEquals(BubbleColor.NIGHT, defaults.color)
        assertEquals(BubbleSize.MEDIUM, defaults.size)
        assertEquals(BubbleFont.SYSTEM, defaults.font)
        assertEquals(BubbleEffect.PLAIN, defaults.effect)
        assertEquals(85, defaults.opacity)
        assertEquals(100, defaults.textOpacity)
        assertEquals(BubbleDirection.MIX, defaults.direction)
        assertEquals(100, defaults.speedPercent)
    }

    @Test
    fun aBrandNewReminderStartsAsSoftPill() {
        val fresh = newBubbleRule()
        assertEquals(BubblePreset.SOFT_PILL, BubblePreset.DEFAULT)
        assertEquals(BubblePreset.SOFT_PILL, BubblePreset.of(fresh))
        // Only the look differs from an empty rule; schedule and placement keep their defaults.
        assertEquals(BubblePreset.SOFT_PILL.applyTo(BubbleRule()), fresh)
        assertEquals(BubbleRule().from, fresh.from)
        assertEquals(BubbleRule().frequency, fresh.frequency)
        assertEquals(BubbleRule().persistent, fresh.persistent)
        assertEquals(BubbleRule().dock, fresh.dock)
        assertFalse(fresh.enabled)
    }
}
