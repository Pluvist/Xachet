package com.pluvist.sachet.next

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleGrayscaleProcessorTest {

    @Test
    fun allAdjustmentsDefaultToZeroAndProduceBalancedThreeTones() {
        val defaultConfig = ScheduleBgConfig()
        assertEquals(0f, defaultConfig.brightness, 0.0001f)
        assertEquals(0f, defaultConfig.contrast, 0.0001f)
        assertEquals(0f, defaultConfig.sharpen, 0.0001f)
        assertEquals(0f, defaultConfig.outline, 0.0001f)
        assertFalse(defaultConfig.outlineEnabled)
        assertFalse(defaultConfig.invert)
        assertEquals(0f, defaultConfig.tolerance, 0.0001f)
        assertEquals(0f, defaultConfig.thresholdLow, 0.0001f)
        assertEquals(0f, defaultConfig.thresholdHigh, 0.0001f)
        assertEquals(0f, defaultConfig.simplification, 0.0001f)

        val parsed = ScheduleBgConfig.fromSettingsJson(JSONObject())
        assertEquals(0f, parsed.brightness, 0.0001f)
        assertEquals(0f, parsed.contrast, 0.0001f)
        assertEquals(0f, parsed.sharpen, 0.0001f)
        assertEquals(0f, parsed.outline, 0.0001f)
        assertFalse(parsed.outlineEnabled)
        assertFalse(parsed.invert)
        assertEquals(0f, parsed.tolerance, 0.0001f)
        assertEquals(0f, parsed.thresholdLow, 0.0001f)
        assertEquals(0f, parsed.thresholdHigh, 0.0001f)
        assertEquals(0f, parsed.simplification, 0.0001f)

        val width = 36
        val height = 4
        val gradient = IntArray(width * height) { i ->
            val x = i % width
            ((x * 255) / (width - 1)).coerceIn(0, 255)
        }
        val mask = ScheduleGrayscaleProcessor.processLuminanceMask(
            luminance = gradient,
            width = width,
            height = height,
        )

        assertTrue(mask.any { it == 0 })
        assertTrue(mask.any { it == 128 })
        assertTrue(mask.any { it == 255 })
    }

    @Test
    fun increasingToleranceMonotonicallyIncreasesBrightnessLevels() {
        val width = 32
        val height = 8
        val gradient = IntArray(width * height) { i ->
            val x = i % width
            ((x * 255) / (width - 1)).coerceIn(0, 255)
        }

        val lowTol = ScheduleGrayscaleProcessor.processLuminanceMask(
            luminance = gradient,
            width = width,
            height = height,
            tolerance = -0.60f,
        )
        val midTol = ScheduleGrayscaleProcessor.processLuminanceMask(
            luminance = gradient,
            width = width,
            height = height,
            tolerance = 0f,
        )
        val highTol = ScheduleGrayscaleProcessor.processLuminanceMask(
            luminance = gradient,
            width = width,
            height = height,
            tolerance = 0.60f,
        )

        assertTrue(lowTol.sum() < midTol.sum())
        assertTrue(midTol.sum() < highTol.sum())
    }

    @Test
    fun contrastExpandsOrCompressesMidtonesAroundCenter() {
        val width = 8
        val height = 8
        val midtones = IntArray(width * height) { i ->
            if (i % width < 4) 105 else 150
        }

        val neutral = ScheduleGrayscaleProcessor.processLuminanceMask(
            luminance = midtones,
            width = width,
            height = height,
            contrast = 0f,
        )
        val expanded = ScheduleGrayscaleProcessor.processLuminanceMask(
            luminance = midtones,
            width = width,
            height = height,
            contrast = 0.85f,
        )

        // At contrast = 0, both 105 and 150 fall inside the middle gray band (128).
        assertTrue(neutral.all { it == 128 })
        // With positive contrast, 105 drops into dark (0) and 150 rises into light (255).
        assertTrue(expanded.any { it == 0 })
        assertTrue(expanded.any { it == 255 })
    }

    @Test
    fun sharpenBoostsEdgeContrastAcrossStepBoundary() {
        val width = 12
        val height = 6
        // Subtle step edge across x=5 -> x=6 inside the midtone band (110 vs 145 -> normally all 128)
        val stepEdge = IntArray(width * height) { i ->
            val x = i % width
            if (x < 6) 110 else 145
        }

        val unsharpened = ScheduleGrayscaleProcessor.processLuminanceMask(
            luminance = stepEdge,
            width = width,
            height = height,
            sharpen = 0f,
        )
        val sharpened = ScheduleGrayscaleProcessor.processLuminanceMask(
            luminance = stepEdge,
            width = width,
            height = height,
            sharpen = 1.0f,
        )

        assertTrue(unsharpened.all { it == 128 })
        // Unsharp mask pushes edge pixel at x=5 below 85 (-> 0) and x=6 above 170 (-> 255).
        assertTrue(sharpened.any { it < 128 })
        assertTrue(sharpened.any { it > 128 })
    }

    @Test
    fun simplificationSmoothsHighFrequencyCheckerboardIntoUniformMidtone() {
        val width = 24
        val height = 24
        val checkerboard = IntArray(width * height) { idx ->
            val x = idx % width
            val y = idx / width
            if ((x + y) % 2 == 0) 240 else 16
        }

        val sharp = ScheduleGrayscaleProcessor.processLuminanceMask(
            luminance = checkerboard,
            width = width,
            height = height,
            simplification = 0f,
        )
        val simplified = ScheduleGrayscaleProcessor.processLuminanceMask(
            luminance = checkerboard,
            width = width,
            height = height,
            simplification = 0.85f,
        )

        assertEquals(checkerboard.size / 2, sharp.count { it == 0 })
        assertEquals(checkerboard.size / 2, sharp.count { it == 255 })
        // Blurring averages ~128 across the checkerboard so all pixels settle on the middle bar tone.
        assertTrue(simplified.all { it == 128 })
    }

    @Test
    fun pencilOutlineExtractsRazorSharpLinesWithoutShadowsOrGrain() {
        val width = 16
        val height = 16

        // 1. Silhouette shadow block (20 for x<8 vs 235 for x>=8): shadow interior x=0..6 stays 0;
        // only boundary pixel x=7 produces a razor-sharp 255 pencil stroke; bright x=8..15 stays 0.
        val step = IntArray(width * height) { idx ->
            if ((idx % width) < 8) 20 else 235
        }
        val stepEdges = ScheduleGrayscaleProcessor.extractOutlineLuminance(step, width, height, strength = 0f)
        for (x in 0..6) assertEquals("Shadow interior x=$x should be 0", 0, stepEdges[x])
        assertEquals(255, stepEdges[7])
        for (x in 8 until width) assertEquals("Bright interior x=$x should be 0", 0, stepEdges[x])

        // 2. Smooth linear shadow ramp (240 -> 90): zero retained shadows anywhere.
        val ramp = IntArray(width * height) { idx ->
            240 - (idx % width) * 10
        }
        val rampEdges = ScheduleGrayscaleProcessor.extractOutlineLuminance(ramp, width, height, strength = 0f)
        assertTrue(rampEdges.all { it == 0 })

        // 3. Thin 1px dark line (x=7) on bright paper (235): single crisp stroke without double lines.
        val thinLine = IntArray(width * height) { idx ->
            if ((idx % width) == 7) 20 else 235
        }
        val thinEdges = ScheduleGrayscaleProcessor.extractOutlineLuminance(thinLine, width, height, strength = 0f)
        assertEquals(255, thinEdges[7])
        assertEquals(0, thinEdges[6])
        assertEquals(0, thinEdges[8])

        // 4. Subtle low-amplitude grain (+/-3 around 180) is cleanly suppressed to 0.
        val grain = IntArray(width * height) { idx ->
            if (((idx % width) + (idx / width)) % 2 == 0) 183 else 177
        }
        val grainEdges = ScheduleGrayscaleProcessor.extractOutlineLuminance(grain, width, height, strength = 0f)
        assertTrue(grainEdges.all { it == 0 })

        // Downstream mask adjustment reacts cleanly to tolerance/brightness on the sharp pencil line.
        val baseMask = ScheduleGrayscaleProcessor.processLuminanceMask(
            luminance = step,
            width = width,
            height = height,
            outlineEnabled = true,
            outline = 0f,
        )
        assertEquals(0, baseMask[0])
        assertEquals(255, baseMask[7])
        assertEquals(0, baseMask[8])
    }

    @Test
    fun brightnessMonotonicallyShiftsThreeToneOutput() {
        val width = 32
        val height = 4
        val gradient = IntArray(width * height) { i ->
            ((i % width) * 255) / (width - 1)
        }

        val darker = ScheduleGrayscaleProcessor.processLuminanceMask(
            luminance = gradient,
            width = width,
            height = height,
            brightness = -0.50f,
        )
        val neutral = ScheduleGrayscaleProcessor.processLuminanceMask(
            luminance = gradient,
            width = width,
            height = height,
            brightness = 0f,
        )
        val brighter = ScheduleGrayscaleProcessor.processLuminanceMask(
            luminance = gradient,
            width = width,
            height = height,
            brightness = 0.50f,
        )

        assertTrue(darker.sum() < neutral.sum())
        assertTrue(neutral.sum() < brighter.sum())
    }

    @Test
    fun independentThresholdsShiftLowAndHighBoundariesSeparately() {
        val width = 64
        val height = 4
        val gradient = IntArray(width * height) { i ->
            val x = i % width
            ((x * 255) / (width - 1)).coerceIn(0, 255)
        }

        val neutral = ScheduleGrayscaleProcessor.processLuminanceMask(
            luminance = gradient,
            width = width,
            height = height,
            thresholdLow = 0f,
            thresholdHigh = 0f,
        )
        val neutralLightCount = neutral.count { it == 255 }
        val neutralDarkCount = neutral.count { it == 0 }

        // Raising thresholdLow expands dark (0) into mid (128) without changing light (255) count.
        val raisedLow = ScheduleGrayscaleProcessor.processLuminanceMask(
            luminance = gradient,
            width = width,
            height = height,
            thresholdLow = 0.50f,
            thresholdHigh = 0f,
        )
        assertTrue(raisedLow.count { it == 0 } > neutralDarkCount)
        assertEquals(neutralLightCount, raisedLow.count { it == 255 })

        // Lowering thresholdHigh expands light (255) into mid (128) without changing dark (0) count.
        val loweredHigh = ScheduleGrayscaleProcessor.processLuminanceMask(
            luminance = gradient,
            width = width,
            height = height,
            thresholdLow = 0f,
            thresholdHigh = -0.50f,
        )
        assertEquals(neutralDarkCount, loweredHigh.count { it == 0 })
        assertTrue(loweredHigh.count { it == 255 } > neutralLightCount)
    }

    @Test
    fun invertFlipsDarkAndLightTonesForNormalAndOutlinedInputs() {
        val width = 12
        val height = 12
        val step = IntArray(width * height) { idx ->
            if ((idx % width) < 6) 10 else 245
        }

        val normal = ScheduleGrayscaleProcessor.processLuminanceMask(step, width, height, invert = false)
        val inverted = ScheduleGrayscaleProcessor.processLuminanceMask(step, width, height, invert = true)
        assertEquals(0, normal[0])
        assertEquals(255, normal[width - 1])
        assertEquals(255, inverted[0])
        assertEquals(0, inverted[width - 1])

        val lineArt = ScheduleGrayscaleProcessor.processLuminanceMask(
            luminance = step,
            width = width,
            height = height,
            outlineEnabled = true,
            invert = false,
        )
        val invertedLineArt = ScheduleGrayscaleProcessor.processLuminanceMask(
            luminance = step,
            width = width,
            height = height,
            outlineEnabled = true,
            invert = true,
        )
        assertEquals(0, lineArt[0])
        assertEquals(255, lineArt[5])
        assertEquals(255, invertedLineArt[0])
        assertEquals(0, invertedLineArt[5])
    }

    @Test
    fun threeToneLutMapsDarkMidAndLightEndpointsAccurately() {
        val dark = 0xFF0E141B.toInt()
        val mid = 0xFF374760.toInt()
        val light = 0xFFB4C8EA.toInt()
        val lut = ScheduleGrayscaleProcessor.buildThreeToneLut(dark, mid, light)

        assertEquals(256, lut.size)
        assertEquals(dark, lut[0])
        assertEquals(mid, lut[128])
        assertEquals(light, lut[255])
    }

    @Test
    fun cropGeometryPreservesTargetAspectWithinSourceBounds() {
        val aspect = 0.6f
        for (zoom in listOf(1f, 2f, 4f)) {
            for (pan in listOf(-1f, 0f, 1f)) {
                val rect = ScheduleGrayscaleProcessor.computeCropGeometry(
                    sourceWidth = 1600,
                    sourceHeight = 1200,
                    targetAspect = aspect,
                    zoom = zoom,
                    panX = pan,
                    panY = pan,
                )
                assertEquals(aspect, rect.width / rect.height, 0.01f)
                assertTrue(rect.left >= -0.01f)
                assertTrue(rect.top >= -0.01f)
                assertTrue(rect.left + rect.width <= 1600.01f)
                assertTrue(rect.top + rect.height <= 1200.01f)
            }
        }
    }
}
