@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.pluvist.sachet.next

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InvertColors
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Tracks the live pixel dimensions of the SchedulePage viewport so custom backgrounds are cropped
 * to the exact displayed aspect ratio.
 */
internal object ScheduleDisplayDimensionTracker {
    private const val PREFS = "schedule_bg_prefs"
    private const val KEY_WIDTH = "scheduleViewportWidthPx"
    private const val KEY_HEIGHT = "scheduleViewportHeightPx"

    private val measuredSize = MutableStateFlow<IntSize?>(null)

    fun record(context: Context, widthPx: Int, heightPx: Int) {
        if (widthPx < 120 || heightPx < 120) return
        val current = measuredSize.value
        if (current != null && current.width == widthPx && current.height == heightPx) return
        measuredSize.value = IntSize(widthPx, heightPx)
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_WIDTH, widthPx)
            .putInt(KEY_HEIGHT, heightPx)
            .apply()
    }

    fun resolveTargetSize(context: Context): Pair<Int, Int> {
        measuredSize.value?.let { size ->
            if (size.width >= 120 && size.height >= 120) {
                return size.width to size.height
            }
        }
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val storedW = prefs.getInt(KEY_WIDTH, 0)
        val storedH = prefs.getInt(KEY_HEIGHT, 0)
        if (storedW >= 120 && storedH >= 120) {
            return storedW to storedH
        }
        val dm = context.resources.displayMetrics
        val fallbackW = dm.widthPixels.coerceAtLeast(360)
        val fallbackH = (dm.heightPixels * 0.78f).roundToInt().coerceAtLeast(360)
        return fallbackW to fallbackH
    }
}

@Immutable
internal data class CropRectF(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    val maxShiftX: Float,
    val maxShiftY: Float,
)

@Immutable
internal data class ScheduleBgConfig(
    val enabled: Boolean = false,
    val brightness: Float = 0.0f,
    val contrast: Float = 0.0f,
    val sharpen: Float = 0.0f,
    val outlineEnabled: Boolean = false,
    val outline: Float = 0.0f,
    val invert: Boolean = false,
    val tolerance: Float = 0.0f,
    val thresholdLow: Float = 0.0f,
    val thresholdHigh: Float = 0.0f,
    val simplification: Float = 0.0f,
    val zoom: Float = 1.0f,
    val panX: Float = 0.0f,
    val panY: Float = 0.0f,
    val version: Long = 0L,
) {
    companion object {
        fun fromSettingsJson(json: org.json.JSONObject): ScheduleBgConfig = ScheduleBgConfig(
            enabled = json.optBoolean("scheduleBgEnabled", false),
            brightness = json.optDouble("scheduleBgBrightness", 0.0).toFloat().coerceIn(-1f, 1f),
            contrast = json.optDouble("scheduleBgContrast", 0.0).toFloat().coerceIn(-1f, 1f),
            sharpen = json.optDouble("scheduleBgSharpen", 0.0).toFloat().coerceIn(0f, 1f),
            outlineEnabled = json.optBoolean("scheduleBgOutlineEnabled", false),
            outline = json.optDouble("scheduleBgOutline", 0.0).toFloat().coerceIn(-1f, 1f),
            invert = json.optBoolean("scheduleBgInvert", false),
            tolerance = json.optDouble("scheduleBgTolerance", 0.0).toFloat().coerceIn(-1f, 1f),
            thresholdLow = json.optDouble("scheduleBgThresholdLow", 0.0).toFloat().coerceIn(-1f, 1f),
            thresholdHigh = json.optDouble("scheduleBgThresholdHigh", 0.0).toFloat().coerceIn(-1f, 1f),
            simplification = json.optDouble("scheduleBgSimplification", 0.0).toFloat().coerceIn(0f, 1f),
            zoom = json.optDouble("scheduleBgZoom", 1.0).toFloat().coerceIn(1f, 4f),
            panX = json.optDouble("scheduleBgPanX", 0.0).toFloat().coerceIn(-1f, 1f),
            panY = json.optDouble("scheduleBgPanY", 0.0).toFloat().coerceIn(-1f, 1f),
            version = json.optLong("scheduleBgVersion", 0L),
        )
    }

    fun toSettingsMap(newVersion: Long): Map<String, Any> = mapOf(
        "scheduleBgEnabled" to true,
        "scheduleBgBrightness" to brightness.toDouble(),
        "scheduleBgContrast" to contrast.toDouble(),
        "scheduleBgSharpen" to sharpen.toDouble(),
        "scheduleBgOutlineEnabled" to outlineEnabled,
        "scheduleBgOutline" to outline.toDouble(),
        "scheduleBgInvert" to invert,
        "scheduleBgTolerance" to tolerance.toDouble(),
        "scheduleBgThresholdLow" to thresholdLow.toDouble(),
        "scheduleBgThresholdHigh" to thresholdHigh.toDouble(),
        "scheduleBgSimplification" to simplification.toDouble(),
        "scheduleBgZoom" to zoom.toDouble(),
        "scheduleBgPanX" to panX.toDouble(),
        "scheduleBgPanY" to panY.toDouble(),
        "scheduleBgVersion" to newVersion,
    )
}

internal object ScheduleGrayscaleProcessor {
    fun maskFile(context: Context): File = File(context.filesDir, "schedule-bg-mask.png")

    fun sourceFile(context: Context): File = File(context.filesDir, "schedule-bg-source.png")

    fun decodeUriDownsampled(context: Context, uri: Uri, maxEdge: Int = 1440): Bitmap? = runCatching {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width
            val h = info.size.height
            val longest = max(w, h)
            if (longest > maxEdge && longest > 0) {
                val scale = maxEdge.toFloat() / longest.toFloat()
                decoder.setTargetSize(
                    (w * scale).roundToInt().coerceAtLeast(1),
                    (h * scale).roundToInt().coerceAtLeast(1),
                )
            }
        }
    }.getOrNull()

    fun loadMaskBitmap(context: Context): Bitmap? {
        val file = maskFile(context)
        if (!file.exists()) return null
        return runCatching {
            BitmapFactory.decodeFile(file.absolutePath)
        }.getOrNull()
    }

    fun loadSavedSourceBitmap(context: Context): Bitmap? {
        val file = sourceFile(context)
        if (!file.exists()) return null
        return runCatching {
            BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
            })
        }.getOrNull()
    }

    fun deleteMaskAndSource(context: Context) {
        runCatching { maskFile(context).delete() }
        runCatching { sourceFile(context).delete() }
    }

    fun computeCropGeometry(
        sourceWidth: Int,
        sourceHeight: Int,
        targetAspect: Float,
        zoom: Float,
        panX: Float,
        panY: Float,
    ): CropRectF {
        val srcW = sourceWidth.coerceAtLeast(1).toFloat()
        val srcH = sourceHeight.coerceAtLeast(1).toFloat()
        val aspect = targetAspect.coerceIn(0.15f, 6.0f)
        val baseCropW = min(srcW, srcH * aspect)
        val baseCropH = baseCropW / aspect
        val clampedZoom = zoom.coerceIn(1f, 4f)
        val cropW = (baseCropW / clampedZoom).coerceIn(1f, srcW)
        val cropH = (baseCropH / clampedZoom).coerceIn(1f, srcH)
        val maxShiftX = ((srcW - cropW) * 0.5f).coerceAtLeast(0f)
        val maxShiftY = ((srcH - cropH) * 0.5f).coerceAtLeast(0f)
        val centerX = srcW * 0.5f + panX.coerceIn(-1f, 1f) * maxShiftX
        val centerY = srcH * 0.5f + panY.coerceIn(-1f, 1f) * maxShiftY
        val left = (centerX - cropW * 0.5f).coerceIn(0f, (srcW - cropW).coerceAtLeast(0f))
        val top = (centerY - cropH * 0.5f).coerceIn(0f, (srcH - cropH).coerceAtLeast(0f))
        return CropRectF(
            left = left,
            top = top,
            width = cropW,
            height = cropH,
            maxShiftX = maxShiftX,
            maxShiftY = maxShiftY,
        )
    }

    fun cropToTargetAspect(
        source: Bitmap,
        targetWidth: Int,
        targetHeight: Int,
        zoom: Float,
        panX: Float,
        panY: Float,
        maxOutputWidth: Int = 480,
        maxOutputHeight: Int = 860,
    ): Bitmap {
        val safeTargetW = targetWidth.coerceAtLeast(1)
        val safeTargetH = targetHeight.coerceAtLeast(1)
        val aspect = safeTargetW.toFloat() / safeTargetH.toFloat()
        val scale = min(
            1f,
            min(
                maxOutputWidth.toFloat() / safeTargetW.toFloat(),
                maxOutputHeight.toFloat() / safeTargetH.toFloat(),
            ),
        )
        val outW = (safeTargetW * scale).roundToInt().coerceAtLeast(1)
        val outH = (outW / aspect).roundToInt().coerceAtLeast(1)
        val crop = computeCropGeometry(source.width, source.height, aspect, zoom, panX, panY)
        val srcRect = Rect(
            crop.left.roundToInt().coerceIn(0, source.width - 1),
            crop.top.roundToInt().coerceIn(0, source.height - 1),
            (crop.left + crop.width).roundToInt().coerceIn(1, source.width),
            (crop.top + crop.height).roundToInt().coerceIn(1, source.height),
        )
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = AndroidCanvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, srcRect, Rect(0, 0, outW, outH), paint)
        return out
    }

    internal fun computeLuminance(pixels: IntArray): IntArray = IntArray(pixels.size) { i ->
        val c = pixels[i]
        val a = (c ushr 24) and 0xFF
        val r = (c ushr 16) and 0xFF
        val g = (c ushr 8) and 0xFF
        val b = c and 0xFF
        val raw = (77 * r + 150 * g + 29 * b) shr 8
        // Composite semi-transparent pixels over mid-dark before luminance calculation.
        ((raw * a) / 255).coerceIn(0, 255)
    }

    internal fun boxBlurLuminance(
        input: IntArray,
        width: Int,
        height: Int,
        radius: Int,
    ): IntArray {
        if (radius <= 0 || width <= 1 || height <= 1) return input.copyOf()
        val window = radius * 2 + 1
        val horiz = IntArray(input.size)
        for (y in 0 until height) {
            val rowOffset = y * width
            var sum = input[rowOffset] * radius
            for (k in 0..radius) {
                sum += input[rowOffset + min(k, width - 1)]
            }
            for (x in 0 until width) {
                horiz[rowOffset + x] = (sum + radius) / window
                val outX = (x - radius).coerceIn(0, width - 1)
                val inX = (x + radius + 1).coerceIn(0, width - 1)
                sum += input[rowOffset + inX] - input[rowOffset + outX]
            }
        }
        val out = IntArray(input.size)
        for (x in 0 until width) {
            var sum = horiz[x] * radius
            for (k in 0..radius) {
                sum += horiz[min(k, height - 1) * width + x]
            }
            for (y in 0 until height) {
                out[y * width + x] = (sum + radius) / window
                val outY = (y - radius).coerceIn(0, height - 1)
                val inY = (y + radius + 1).coerceIn(0, height - 1)
                sum += horiz[inY * width + x] - horiz[outY * width + x]
            }
        }
        return out
    }

    /**
     * Shadow-free razor-sharp pencil outline extractor:
     * Computes a tight single-pass high-pass dark-ridge difference (zero across solid shadows and
     * linear shadow ramps), followed by 4-direction Non-Maximum Suppression along the local
     * gradient normal and a steep gain curve to isolate crisp 1px pencil strokes without haze.
     */
    internal fun extractOutlineLuminance(
        luminance: IntArray,
        width: Int,
        height: Int,
        strength: Float = 0f,
    ): IntArray {
        if (width <= 1 || height <= 1) return IntArray(luminance.size)
        val clean = if (width >= 32 && height >= 32) {
            IntArray(luminance.size).also { denoised ->
                for (y in 0 until height) {
                    val ym = (y - 1).coerceAtLeast(0) * width
                    val yc = y * width
                    val yp = (y + 1).coerceAtMost(height - 1) * width
                    for (x in 0 until width) {
                        val xm = (x - 1).coerceAtLeast(0)
                        val xp = (x + 1).coerceAtMost(width - 1)
                        val sum =
                            luminance[ym + xm] + 2 * luminance[ym + x] + luminance[ym + xp] +
                            2 * luminance[yc + xm] + 4 * luminance[yc + x] + 2 * luminance[yc + xp] +
                            luminance[yp + xm] + 2 * luminance[yp + x] + luminance[yp + xp]
                        denoised[yc + x] = (sum + 8) shr 4
                    }
                }
            }
        } else {
            luminance
        }

        val tightRadius = if (max(width, height) >= 720) 2 else 1
        val tightEnv = boxBlurLuminance(clean, width, height, tightRadius)
        val raw = IntArray(clean.size) { idx ->
            (tightEnv[idx] - clean[idx]).coerceAtLeast(0)
        }

        val s = strength.coerceIn(-1f, 1f)
        val noiseFloor = (7f - s * 4.5f).coerceIn(2f, 18f)
        val gain = if (s >= 0f) 5.2f * (1f + s * 1.4f) else 5.2f * (1f + s * 0.65f)
        val out = IntArray(clean.size)

        for (y in 0 until height) {
            val ym = (y - 1).coerceAtLeast(0) * width
            val yc = y * width
            val yp = (y + 1).coerceAtMost(height - 1) * width
            for (x in 0 until width) {
                val rVal = raw[yc + x]
                if (rVal <= noiseFloor) continue

                val xm = (x - 1).coerceAtLeast(0)
                val xp = (x + 1).coerceAtMost(width - 1)
                val tl = clean[ym + xm]
                val tc = clean[ym + x]
                val tr = clean[ym + xp]
                val ml = clean[yc + xm]
                val mr = clean[yc + xp]
                val bl = clean[yp + xm]
                val bc = clean[yp + x]
                val br = clean[yp + xp]

                val absX = abs(-tl + tr - 2 * ml + 2 * mr - bl + br)
                val absY = abs(-tl - 2 * tc - tr + bl + 2 * bc + br)
                val gx = -tl + tr - 2 * ml + 2 * mr - bl + br
                val gy = -tl - 2 * tc - tr + bl + 2 * bc + br

                val dx: Int
                val dy: Int
                when {
                    absY * 1000L <= absX * 4142L -> {
                        dx = tightRadius; dy = 0
                    }
                    absX * 1000L <= absY * 4142L -> {
                        dx = 0; dy = tightRadius
                    }
                    (gx >= 0) == (gy >= 0) -> {
                        dx = tightRadius; dy = tightRadius
                    }
                    else -> {
                        dx = tightRadius; dy = -tightRadius
                    }
                }

                val x1 = (x + dx).coerceIn(0, width - 1)
                val y1 = (y + dy).coerceIn(0, height - 1)
                val x2 = (x - dx).coerceIn(0, width - 1)
                val y2 = (y - dy).coerceIn(0, height - 1)
                val peakNeighbor = max(raw[y1 * width + x1], raw[y2 * width + x2])
                if (rVal.toFloat() < peakNeighbor * 0.85f) continue

                val envLum = tightEnv[yc + x].toFloat()
                out[yc + x] = (((rVal - noiseFloor) * 255f) / (envLum + 36f) * gain).roundToInt().coerceIn(0, 255)
            }
        }
        return out
    }

    internal fun resolveThreeToneCutoffs(
        tolerance: Float,
        thresholdLow: Float,
        thresholdHigh: Float,
    ): Pair<Float, Float> {
        val shift = -tolerance.coerceIn(-1f, 1f) * 85f
        val rawLow = (85f + thresholdLow.coerceIn(-1f, 1f) * 85f + shift).coerceIn(2f, 253f)
        val rawHigh = (170f + thresholdHigh.coerceIn(-1f, 1f) * 85f + shift).coerceIn(2f, 253f)
        return min(rawLow, rawHigh) to max(rawLow, rawHigh)
    }

    /**
     * Pure JVM image processing core:
     * When [outlineEnabled] is true, extracts the sharp pencil outline image first so it replaces
     * the source image, then applies [brightness], [contrast], [sharpen], [simplification], [invert],
     * and quantizes luminance (0..255) into 3-tone levels using [resolveThreeToneCutoffs]:
     * 0 = dark (background), 128 = mid (view bar), 255 = light (active view bar).
     */
    internal fun processLuminanceMask(
        luminance: IntArray,
        width: Int,
        height: Int,
        brightness: Float = 0f,
        contrast: Float = 0f,
        sharpen: Float = 0f,
        tolerance: Float = 0f,
        thresholdLow: Float = 0f,
        thresholdHigh: Float = 0f,
        simplification: Float = 0f,
        outlineEnabled: Boolean = false,
        outline: Float = 0f,
        invert: Boolean = false,
    ): IntArray {
        val baseLum = if (outlineEnabled) {
            extractOutlineLuminance(luminance, width, height, outline)
        } else {
            luminance
        }

        val safeBrightness = brightness.coerceIn(-1f, 1f)
        val afterBrightness = if (abs(safeBrightness) > 0.005f) {
            val delta = safeBrightness * 128f
            IntArray(baseLum.size) { idx ->
                (baseLum[idx] + delta).roundToInt().coerceIn(0, 255)
            }
        } else {
            baseLum
        }

        val safeContrast = contrast.coerceIn(-1f, 1f)
        val afterContrast = if (abs(safeContrast) > 0.005f) {
            val factor = if (safeContrast >= 0f) {
                1f + safeContrast * 2.5f
            } else {
                1f + safeContrast * 0.75f
            }
            IntArray(afterBrightness.size) { idx ->
                ((afterBrightness[idx] - 127.5f) * factor + 127.5f).roundToInt().coerceIn(0, 255)
            }
        } else {
            afterBrightness
        }

        val safeSharpen = sharpen.coerceIn(0f, 1f)
        val afterSharpen = if (safeSharpen > 0.005f && width > 1 && height > 1) {
            val radius = if (min(width, height) < 64) 1 else 2
            val blurred = boxBlurLuminance(afterContrast, width, height, radius)
            val amount = safeSharpen * 2.5f
            IntArray(afterContrast.size) { idx ->
                val v = afterContrast[idx]
                (v + ((v - blurred[idx]) * amount).roundToInt()).coerceIn(0, 255)
            }
        } else {
            afterContrast
        }

        val safeSimp = simplification.coerceIn(0f, 1f)
        val smoothed = if (safeSimp > 0.005f) {
            val baseRadius = (max(width, height) / 36f).coerceAtLeast(3f)
            val radius = (safeSimp * baseRadius).roundToInt().coerceIn(1, 28)
            val pass1 = boxBlurLuminance(afterSharpen, width, height, radius)
            boxBlurLuminance(pass1, width, height, radius)
        } else {
            afterSharpen
        }

        val afterInvert = if (invert) {
            IntArray(smoothed.size) { idx -> (255 - smoothed[idx]).coerceIn(0, 255) }
        } else {
            smoothed
        }

        val (cutoffLow, cutoffHigh) = resolveThreeToneCutoffs(tolerance, thresholdLow, thresholdHigh)
        val gap = cutoffHigh - cutoffLow
        if (gap < 2f) {
            val midCutoff = (cutoffLow + cutoffHigh) * 0.5f
            val half = 3.5f
            val span = half * 2f
            return IntArray(afterInvert.size) { idx ->
                val lum = afterInvert[idx].toFloat()
                when {
                    lum <= midCutoff - half -> 0
                    lum >= midCutoff + half -> 255
                    else -> (((lum - (midCutoff - half)) / span) * 255f).roundToInt().coerceIn(0, 255)
                }
            }
        }

        val featherHalf = min(3.5f, gap * 0.45f)
        val span = featherHalf * 2f

        return IntArray(afterInvert.size) { idx ->
            val lum = afterInvert[idx].toFloat()
            when {
                lum <= cutoffLow - featherHalf -> 0
                lum < cutoffLow + featherHalf ->
                    (((lum - (cutoffLow - featherHalf)) / span) * 128f).roundToInt().coerceIn(0, 128)
                lum <= cutoffHigh - featherHalf -> 128
                lum < cutoffHigh + featherHalf ->
                    (128 + (((lum - (cutoffHigh - featherHalf)) / span) * 127f).roundToInt()).coerceIn(128, 255)
                else -> 255
            }
        }
    }

    internal fun buildThreeToneLut(
        darkColorArgb: Int,
        midColorArgb: Int,
        lightColorArgb: Int,
    ): IntArray {
        val dR = (darkColorArgb ushr 16) and 0xFF
        val dG = (darkColorArgb ushr 8) and 0xFF
        val dB = darkColorArgb and 0xFF
        val mR = (midColorArgb ushr 16) and 0xFF
        val mG = (midColorArgb ushr 8) and 0xFF
        val mB = midColorArgb and 0xFF
        val lR = (lightColorArgb ushr 16) and 0xFF
        val lG = (lightColorArgb ushr 8) and 0xFF
        val lB = lightColorArgb and 0xFF

        return IntArray(256) { v ->
            val (r, g, b) = if (v <= 128) {
                val inv = 128 - v
                Triple(
                    (dR * inv + mR * v + 64) / 128,
                    (dG * inv + mG * v + 64) / 128,
                    (dB * inv + mB * v + 64) / 128,
                )
            } else {
                val t = v - 128
                val inv = 127 - t
                Triple(
                    (mR * inv + lR * t + 63) / 127,
                    (mG * inv + lG * t + 63) / 127,
                    (mB * inv + lB * t + 63) / 127,
                )
            }
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    fun colorizeThreeToneMask(
        mask: Bitmap,
        darkColorArgb: Int,
        midColorArgb: Int,
        lightColorArgb: Int,
    ): Bitmap {
        val w = mask.width
        val h = mask.height
        val pixels = IntArray(w * h)
        mask.getPixels(pixels, 0, w, 0, 0, w, h)
        val lut = buildThreeToneLut(darkColorArgb, midColorArgb, lightColorArgb)
        for (i in pixels.indices) {
            val c = pixels[i]
            val a = (c ushr 24) and 0xFF
            val lum = c and 0xFF
            val level = ((a * lum) / 255).coerceIn(0, 255)
            pixels[i] = lut[level]
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    fun renderOutlineSourceBitmap(
        cropped: Bitmap,
        strength: Float = 0f,
        isDarkCanvas: Boolean = true,
    ): Bitmap {
        val w = cropped.width
        val h = cropped.height
        val pixels = IntArray(w * h)
        cropped.getPixels(pixels, 0, w, 0, 0, w, h)
        val outlineLum = extractOutlineLuminance(
            luminance = computeLuminance(pixels),
            width = w,
            height = h,
            strength = strength,
        )
        for (i in pixels.indices) {
            val v = if (isDarkCanvas) outlineLum[i] else 255 - outlineLum[i]
            pixels[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun computeToneMaskForBitmap(
        cropped: Bitmap,
        brightness: Float,
        contrast: Float,
        sharpen: Float,
        tolerance: Float,
        thresholdLow: Float,
        thresholdHigh: Float,
        simplification: Float,
        outlineEnabled: Boolean,
        outline: Float,
        invert: Boolean,
    ): IntArray {
        val w = cropped.width
        val h = cropped.height
        val pixels = IntArray(w * h)
        cropped.getPixels(pixels, 0, w, 0, 0, w, h)
        return processLuminanceMask(
            luminance = computeLuminance(pixels),
            width = w,
            height = h,
            brightness = brightness,
            contrast = contrast,
            sharpen = sharpen,
            tolerance = tolerance,
            thresholdLow = thresholdLow,
            thresholdHigh = thresholdHigh,
            simplification = simplification,
            outlineEnabled = outlineEnabled,
            outline = outline,
            invert = invert,
        )
    }

    fun renderThreeTonePreview(
        cropped: Bitmap,
        brightness: Float,
        contrast: Float,
        sharpen: Float,
        tolerance: Float,
        thresholdLow: Float,
        thresholdHigh: Float,
        simplification: Float,
        outlineEnabled: Boolean,
        outline: Float,
        invert: Boolean,
        darkColorArgb: Int,
        midColorArgb: Int,
        lightColorArgb: Int,
    ): Bitmap {
        val w = cropped.width
        val h = cropped.height
        val toneMask = computeToneMaskForBitmap(
            cropped = cropped,
            brightness = brightness,
            contrast = contrast,
            sharpen = sharpen,
            tolerance = tolerance,
            thresholdLow = thresholdLow,
            thresholdHigh = thresholdHigh,
            simplification = simplification,
            outlineEnabled = outlineEnabled,
            outline = outline,
            invert = invert,
        )
        val lut = buildThreeToneLut(darkColorArgb, midColorArgb, lightColorArgb)
        val pixels = IntArray(toneMask.size) { i -> lut[toneMask[i]] }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    fun renderThreeToneMaskBitmap(
        cropped: Bitmap,
        brightness: Float,
        contrast: Float,
        sharpen: Float,
        tolerance: Float,
        thresholdLow: Float,
        thresholdHigh: Float,
        simplification: Float,
        outlineEnabled: Boolean,
        outline: Float,
        invert: Boolean,
    ): Bitmap {
        val w = cropped.width
        val h = cropped.height
        val toneMask = computeToneMaskForBitmap(
            cropped = cropped,
            brightness = brightness,
            contrast = contrast,
            sharpen = sharpen,
            tolerance = tolerance,
            thresholdLow = thresholdLow,
            thresholdHigh = thresholdHigh,
            simplification = simplification,
            outlineEnabled = outlineEnabled,
            outline = outline,
            invert = invert,
        )
        val pixels = IntArray(toneMask.size) { i ->
            val v = toneMask[i]
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    fun writePngAtomic(target: File, bitmap: Bitmap) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        FileOutputStream(tmp).use { out ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) { "PNG 编码失败" }
        }
        if (target.exists()) target.delete()
        check(tmp.renameTo(target)) { "保存图片文件失败" }
    }
}

@Composable
internal fun ScheduleBackgroundMakerDialog(
    sourceBitmap: Bitmap,
    sourceIsNewUpload: Boolean,
    initialConfig: ScheduleBgConfig,
    onPickAnotherImage: () -> Unit,
    onDismiss: () -> Unit,
    onApplied: (ScheduleBgConfig) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val (targetW, targetH) = remember(context) {
        ScheduleDisplayDimensionTracker.resolveTargetSize(context)
    }
    val targetAspect = remember(targetW, targetH) {
        (targetW.toFloat() / targetH.coerceAtLeast(1).toFloat()).coerceIn(0.35f, 2.2f)
    }

    var zoom by remember(sourceBitmap, sourceIsNewUpload) {
        mutableFloatStateOf(if (sourceIsNewUpload) 1f else initialConfig.zoom.coerceIn(1f, 4f))
    }
    var panX by remember(sourceBitmap, sourceIsNewUpload) {
        mutableFloatStateOf(if (sourceIsNewUpload) 0f else initialConfig.panX.coerceIn(-1f, 1f))
    }
    var panY by remember(sourceBitmap, sourceIsNewUpload) {
        mutableFloatStateOf(if (sourceIsNewUpload) 0f else initialConfig.panY.coerceIn(-1f, 1f))
    }
    var brightness by remember(sourceBitmap, sourceIsNewUpload) {
        mutableFloatStateOf(if (sourceIsNewUpload) 0f else initialConfig.brightness.coerceIn(-1f, 1f))
    }
    var contrast by remember(sourceBitmap, sourceIsNewUpload) {
        mutableFloatStateOf(if (sourceIsNewUpload) 0f else initialConfig.contrast.coerceIn(-1f, 1f))
    }
    var sharpen by remember(sourceBitmap, sourceIsNewUpload) {
        mutableFloatStateOf(if (sourceIsNewUpload) 0f else initialConfig.sharpen.coerceIn(0f, 1f))
    }
    var outlineEnabled by remember(sourceBitmap, sourceIsNewUpload) {
        mutableStateOf(if (sourceIsNewUpload) false else initialConfig.outlineEnabled)
    }
    var outline by remember(sourceBitmap, sourceIsNewUpload) {
        mutableFloatStateOf(if (sourceIsNewUpload) 0f else initialConfig.outline.coerceIn(-1f, 1f))
    }
    var invert by remember(sourceBitmap, sourceIsNewUpload) {
        mutableStateOf(if (sourceIsNewUpload) false else initialConfig.invert)
    }
    var tolerance by remember(sourceBitmap, sourceIsNewUpload) {
        mutableFloatStateOf(if (sourceIsNewUpload) 0f else initialConfig.tolerance.coerceIn(-1f, 1f))
    }
    var thresholdLow by remember(sourceBitmap, sourceIsNewUpload) {
        mutableFloatStateOf(if (sourceIsNewUpload) 0f else initialConfig.thresholdLow.coerceIn(-1f, 1f))
    }
    var thresholdHigh by remember(sourceBitmap, sourceIsNewUpload) {
        mutableFloatStateOf(if (sourceIsNewUpload) 0f else initialConfig.thresholdHigh.coerceIn(-1f, 1f))
    }
    var simplification by remember(sourceBitmap, sourceIsNewUpload) {
        mutableFloatStateOf(if (sourceIsNewUpload) 0f else initialConfig.simplification.coerceIn(0f, 1f))
    }
    var showScheduleMock by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val darkColor = MaterialTheme.colorScheme.surface
    val midColor = MaterialTheme.colorScheme.secondaryContainer
    val lightColor = MaterialTheme.colorScheme.secondary
    val isDarkCanvas = remember(darkColor) { darkColor.luminance() < 0.5f }
    val darkArgb = darkColor.toArgb()
    val midArgb = midColor.toArgb()
    val lightArgb = lightColor.toArgb()

    // Cached cropped preview bitmap; recomputed only when image/crop geometry changes.
    var croppedPreview by remember(sourceBitmap) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(sourceBitmap, targetW, targetH, zoom, panX, panY) {
        val nextCropped = withContext(Dispatchers.Default) {
            ensureActive()
            ScheduleGrayscaleProcessor.cropToTargetAspect(
                source = sourceBitmap,
                targetWidth = targetW,
                targetHeight = targetH,
                zoom = zoom,
                panX = panX,
                panY = panY,
                maxOutputWidth = 440,
                maxOutputHeight = 760,
            )
        }
        croppedPreview = nextCropped
    }

    // Extracted pencil-sketch outline bitmap that replaces the original image in the left crop frame.
    var outlineSourceImageBitmap by remember(sourceBitmap) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(croppedPreview, outlineEnabled, outline, isDarkCanvas) {
        val crop = croppedPreview
        if (!outlineEnabled || crop == null) {
            outlineSourceImageBitmap = null
            return@LaunchedEffect
        }
        val renderedOutline = withContext(Dispatchers.Default) {
            ensureActive()
            ScheduleGrayscaleProcessor.renderOutlineSourceBitmap(
                cropped = crop,
                strength = outline,
                isDarkCanvas = isDarkCanvas,
            ).asImageBitmap()
        }
        outlineSourceImageBitmap = renderedOutline
    }

    // Immediate real-time 3-tone preview bitmap; updates on every adjustment step.
    var previewImageBitmap by remember(sourceBitmap) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(
        croppedPreview,
        brightness,
        contrast,
        sharpen,
        outlineEnabled,
        outline,
        invert,
        tolerance,
        thresholdLow,
        thresholdHigh,
        simplification,
        darkArgb,
        midArgb,
        lightArgb,
    ) {
        val crop = croppedPreview ?: return@LaunchedEffect
        val rendered = withContext(Dispatchers.Default) {
            ensureActive()
            ScheduleGrayscaleProcessor.renderThreeTonePreview(
                cropped = crop,
                brightness = brightness,
                contrast = contrast,
                sharpen = sharpen,
                tolerance = tolerance,
                thresholdLow = thresholdLow,
                thresholdHigh = thresholdHigh,
                simplification = simplification,
                outlineEnabled = outlineEnabled,
                outline = outline,
                invert = invert,
                darkColorArgb = darkArgb,
                midColorArgb = midArgb,
                lightColorArgb = lightArgb,
            ).asImageBitmap()
        }
        previewImageBitmap = rendered
    }

    Dialog(
        onDismissRequest = { if (!saving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.surface,
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = "制作课表灰度背景",
                                style = MaterialTheme.typography.titleLargeEmphasized,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "按当前课表显示尺寸 (${targetW}×${targetH}) 裁剪",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = { if (!saving) onDismiss() }) {
                            Icon(Icons.Rounded.Close, contentDescription = "关闭")
                        }
                    },
                    actions = {
                        TextButton(
                            enabled = !saving,
                            onClick = onPickAnotherImage,
                        ) {
                            Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("换一张图")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                )
            },
            bottomBar = {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    tonalElevation = 2.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedButton(
                            enabled = !saving,
                            onClick = onDismiss,
                            modifier = Modifier.weight(1f),
                            shapes = ButtonDefaults.shapes(),
                        ) {
                            Text("取消")
                        }
                        Button(
                            enabled = !saving,
                            onClick = {
                                saving = true
                                errorMessage = null
                                scope.launch {
                                    try {
                                        val version = System.currentTimeMillis()
                                        withContext(Dispatchers.IO) {
                                            if (sourceIsNewUpload || !ScheduleGrayscaleProcessor.sourceFile(context).exists()) {
                                                ScheduleGrayscaleProcessor.writePngAtomic(
                                                    ScheduleGrayscaleProcessor.sourceFile(context),
                                                    sourceBitmap,
                                                )
                                            }
                                            val hiResCropped = ScheduleGrayscaleProcessor.cropToTargetAspect(
                                                source = sourceBitmap,
                                                targetWidth = targetW,
                                                targetHeight = targetH,
                                                zoom = zoom,
                                                panX = panX,
                                                panY = panY,
                                                maxOutputWidth = 960,
                                                maxOutputHeight = 1720,
                                            )
                                            val maskBitmap = ScheduleGrayscaleProcessor.renderThreeToneMaskBitmap(
                                                cropped = hiResCropped,
                                                brightness = brightness,
                                                contrast = contrast,
                                                sharpen = sharpen,
                                                tolerance = tolerance,
                                                thresholdLow = thresholdLow,
                                                thresholdHigh = thresholdHigh,
                                                simplification = simplification,
                                                outlineEnabled = outlineEnabled,
                                                outline = outline,
                                                invert = invert,
                                            )
                                            ScheduleGrayscaleProcessor.writePngAtomic(
                                                ScheduleGrayscaleProcessor.maskFile(context),
                                                maskBitmap,
                                            )
                                        }
                                        onApplied(
                                            ScheduleBgConfig(
                                                enabled = true,
                                                brightness = brightness,
                                                contrast = contrast,
                                                sharpen = sharpen,
                                                outlineEnabled = outlineEnabled,
                                                outline = outline,
                                                invert = invert,
                                                tolerance = tolerance,
                                                thresholdLow = thresholdLow,
                                                thresholdHigh = thresholdHigh,
                                                simplification = simplification,
                                                zoom = zoom,
                                                panX = panX,
                                                panY = panY,
                                                version = version,
                                            ),
                                        )
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        errorMessage = e.message ?: "生成课表背景失败"
                                        saving = false
                                    }
                                }
                            },
                            modifier = Modifier.weight(1.4f),
                            shapes = ButtonDefaults.shapes(),
                        ) {
                            if (saving) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(if (saving) "正在应用..." else "应用为课表背景")
                        }
                    }
                }
            },
        ) { innerPadding ->
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                val maxBoxWidth = ((maxWidth - 44.dp) * 0.5f).coerceAtLeast(80.dp)
                val minBoxHeight = minOf(135.dp, maxHeight * 0.36f)
                val maxBoxHeight = (maxHeight * 0.34f).coerceIn(minBoxHeight, 210.dp)
                val fittedWidth = minOf(maxBoxWidth, maxBoxHeight * targetAspect)
                val fittedHeight = fittedWidth / targetAspect

                Column(modifier = Modifier.fillMaxSize()) {
                    // Fixed top section: compact Crop Frame & Preview Frame remain stationary while scrolling parameters.
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        errorMessage?.let { msg ->
                            ExpressiveMessageBanner(message = msg, isError = true, onDismiss = { errorMessage = null })
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            // Left: Interactive Crop Box (or grayscale outline source image when outlineEnabled)
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = if (outlineEnabled) "勾线原图" else "裁剪区域",
                                        style = MaterialTheme.typography.titleSmallEmphasized,
                                    )
                                    TextButton(
                                        onClick = {
                                            zoom = 1f
                                            panX = 0f
                                            panY = 0f
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    ) {
                                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(2.dp))
                                        Text("重置", style = MaterialTheme.typography.labelSmall)
                                    }
                                }

                                var cropBoxWidthPx by remember { mutableIntStateOf(1) }
                                val sourceComposeBitmap = remember(sourceBitmap) { sourceBitmap.asImageBitmap() }
                                val cropComposeBitmap = remember(croppedPreview) { croppedPreview?.asImageBitmap() }
                                val gridLineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.28f)
                                Box(
                                    modifier = Modifier
                                        .size(width = fittedWidth, height = fittedHeight)
                                        .clip(MaterialTheme.shapes.large)
                                        .background(
                                            if (outlineEnabled) {
                                                if (isDarkCanvas) Color.Black else Color.White
                                            } else {
                                                MaterialTheme.colorScheme.surfaceContainerHighest
                                            },
                                        )
                                        .border(
                                            BorderStroke(
                                                1.5.dp,
                                                if (outlineEnabled) {
                                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                                } else {
                                                    MaterialTheme.colorScheme.outlineVariant
                                                },
                                            ),
                                            MaterialTheme.shapes.large,
                                        )
                                        .onSizeChanged { cropBoxWidthPx = it.width.coerceAtLeast(1) }
                                        .pointerInput(sourceBitmap, targetAspect) {
                                            detectTransformGestures { _, pan, gestureZoom, _ ->
                                                val nextZoom = (zoom * gestureZoom).coerceIn(1f, 4f)
                                                zoom = nextZoom
                                                val geom = ScheduleGrayscaleProcessor.computeCropGeometry(
                                                    sourceWidth = sourceBitmap.width,
                                                    sourceHeight = sourceBitmap.height,
                                                    targetAspect = targetAspect,
                                                    zoom = nextZoom,
                                                    panX = panX,
                                                    panY = panY,
                                                )
                                                val srcPerScreen = geom.width / cropBoxWidthPx.toFloat().coerceAtLeast(1f)
                                                if (geom.maxShiftX > 0.5f) {
                                                    panX = (panX - (pan.x * srcPerScreen) / geom.maxShiftX).coerceIn(-1f, 1f)
                                                }
                                                if (geom.maxShiftY > 0.5f) {
                                                    panY = (panY - (pan.y * srcPerScreen) / geom.maxShiftY).coerceIn(-1f, 1f)
                                                }
                                            }
                                        },
                                ) {
                                    val displayBitmap = if (outlineEnabled && outlineSourceImageBitmap != null) {
                                        outlineSourceImageBitmap
                                    } else {
                                        cropComposeBitmap
                                    }
                                    if (displayBitmap != null) {
                                        Image(
                                            bitmap = displayBitmap,
                                            contentDescription = if (outlineEnabled) "勾线替代原图" else "拖动或双指缩放裁剪图片",
                                            contentScale = ContentScale.FillBounds,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        Image(
                                            bitmap = sourceComposeBitmap,
                                            contentDescription = "原图",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                    // Rule-of-thirds crop guide overlay
                                    ComposeCanvas(modifier = Modifier.fillMaxSize()) {
                                        val stroke = 1.dp.toPx()
                                        for (i in 1..2) {
                                            val x = size.width * (i / 3f)
                                            val y = size.height * (i / 3f)
                                            drawLine(gridLineColor, Offset(x, 0f), Offset(x, size.height), stroke)
                                            drawLine(gridLineColor, Offset(0f, y), Offset(size.width, y), stroke)
                                        }
                                    }
                                }
                                Text(
                                    text = "拖动平移 · 双指缩放",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            // Right: Real-time Grayscale Preview Box
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "预览框",
                                        style = MaterialTheme.typography.titleSmallEmphasized,
                                    )
                                    FilterChip(
                                        selected = showScheduleMock,
                                        onClick = { showScheduleMock = !showScheduleMock },
                                        label = { Text("叠层", style = MaterialTheme.typography.labelSmall) },
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .size(width = fittedWidth, height = fittedHeight)
                                        .clip(MaterialTheme.shapes.large)
                                        .background(darkColor)
                                        .border(
                                            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                                            MaterialTheme.shapes.large,
                                        ),
                                ) {
                                    previewImageBitmap?.let { previewBmp ->
                                        Image(
                                            bitmap = previewBmp,
                                            contentDescription = "课表灰度背景实时预览",
                                            contentScale = ContentScale.FillBounds,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                    if (showScheduleMock) {
                                        MiniScheduleOverlayMock(modifier = Modifier.fillMaxSize())
                                    }
                                }
                                Text(
                                    text = "每步调整实时更新",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                    // Scrollable bottom section: Parameter controls scroll independently beneath the pinned previews.
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // Controls Card: Switches, Zoom, Outline Strength, Contrast, Sharpen, Tolerance, Simplification & 3-Tone Legend
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.extraLarge,
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            ),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(Icons.Rounded.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        Text("灰度与简化参数", style = MaterialTheme.typography.titleSmallEmphasized)
                                    }
                                    TextButton(
                                        onClick = {
                                            outlineEnabled = false
                                            outline = 0f
                                            brightness = 0f
                                            contrast = 0f
                                            sharpen = 0f
                                            invert = false
                                            tolerance = 0f
                                            thresholdLow = 0f
                                            thresholdHigh = 0f
                                            simplification = 0f
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    ) {
                                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(2.dp))
                                        Text("重置参数", style = MaterialTheme.typography.labelSmall)
                                    }
                                }

                                // 3-Tone Color Legend + Live Threshold Distribution Bar
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    ColorMappingBadge(
                                        swatch = darkColor,
                                        label = "背景色",
                                        modifier = Modifier.weight(1f),
                                    )
                                    ColorMappingBadge(
                                        swatch = midColor,
                                        label = "bar色",
                                        modifier = Modifier.weight(1f),
                                    )
                                    ColorMappingBadge(
                                        swatch = lightColor,
                                        label = "bar激活色",
                                        modifier = Modifier.weight(1f),
                                    )
                                }

                                val (cutoffLow, cutoffHigh) = remember(tolerance, thresholdLow, thresholdHigh) {
                                    ScheduleGrayscaleProcessor.resolveThreeToneCutoffs(
                                        tolerance = tolerance,
                                        thresholdLow = thresholdLow,
                                        thresholdHigh = thresholdHigh,
                                    )
                                }
                                ComposeCanvas(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(10.dp)
                                        .clip(CircleShape)
                                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                                ) {
                                    val lowFrac = (cutoffLow / 255f).coerceIn(0f, 1f)
                                    val highFrac = (cutoffHigh / 255f).coerceIn(lowFrac, 1f)
                                    val w = size.width
                                    val h = size.height
                                    if (lowFrac > 0f) {
                                        drawRect(darkColor, Offset.Zero, androidx.compose.ui.geometry.Size(w * lowFrac, h))
                                    }
                                    if (highFrac > lowFrac) {
                                        drawRect(
                                            midColor,
                                            Offset(w * lowFrac, 0f),
                                            androidx.compose.ui.geometry.Size(w * (highFrac - lowFrac), h),
                                        )
                                    }
                                    if (highFrac < 1f) {
                                        drawRect(
                                            lightColor,
                                            Offset(w * highFrac, 0f),
                                            androidx.compose.ui.geometry.Size(w * (1f - highFrac), h),
                                        )
                                    }
                                }

                                ExpressiveSegmentedGroup {
                                    ExpressiveSwitchRow(
                                        index = 0,
                                        count = 2,
                                        title = "开启勾线",
                                        subtitle = "生成锐利铅笔线稿替代原图（不保留阴影）",
                                        checked = outlineEnabled,
                                        onCheckedChange = { outlineEnabled = it },
                                        leading = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                                    )
                                    ExpressiveSwitchRow(
                                        index = 1,
                                        count = 2,
                                        title = "图片反相",
                                        subtitle = "反转明暗层级（适合白底线稿转深底）",
                                        checked = invert,
                                        onCheckedChange = { invert = it },
                                        leading = { Icon(Icons.Rounded.InvertColors, contentDescription = null) },
                                    )
                                }

                                ParameterSliderRow(
                                    label = "裁剪缩放",
                                    valueText = "${"%.2f".format(zoom)}x",
                                    value = zoom,
                                    valueRange = 1f..4f,
                                    onValueChange = { zoom = it },
                                    onStep = { delta -> zoom = (zoom + delta * 3f).coerceIn(1f, 4f) },
                                )

                                if (outlineEnabled) {
                                    ParameterSliderRow(
                                        label = "勾线强度",
                                        valueText = formatSignedPercent(outline),
                                        value = outline,
                                        valueRange = -1f..1f,
                                        onValueChange = { outline = it },
                                        onStep = { delta -> outline = snapAdjustmentStep(outline, delta, -1f, 1f) },
                                    )
                                }

                                ParameterSliderRow(
                                    label = "亮度",
                                    valueText = formatSignedPercent(brightness),
                                    value = brightness,
                                    valueRange = -1f..1f,
                                    onValueChange = { brightness = it },
                                    onStep = { delta -> brightness = snapAdjustmentStep(brightness, delta, -1f, 1f) },
                                )

                                ParameterSliderRow(
                                    label = "对比度",
                                    valueText = formatSignedPercent(contrast),
                                    value = contrast,
                                    valueRange = -1f..1f,
                                    onValueChange = { contrast = it },
                                    onStep = { delta -> contrast = snapAdjustmentStep(contrast, delta, -1f, 1f) },
                                )

                                ParameterSliderRow(
                                    label = "锐化",
                                    valueText = "${(sharpen * 100f).roundToInt()}%",
                                    value = sharpen,
                                    valueRange = 0f..1f,
                                    onValueChange = { sharpen = it },
                                    onStep = { delta -> sharpen = snapAdjustmentStep(sharpen, delta, 0f, 1f) },
                                )

                                ParameterSliderRow(
                                    label = "容差",
                                    valueText = formatSignedPercent(tolerance),
                                    value = tolerance,
                                    valueRange = -1f..1f,
                                    onValueChange = { tolerance = it },
                                    onStep = { delta -> tolerance = snapAdjustmentStep(tolerance, delta, -1f, 1f) },
                                )

                                ParameterSliderRow(
                                    label = "背景 ↔ bar 阈值",
                                    valueText = "${formatSignedPercent(thresholdLow)} (${cutoffLow.roundToInt()})",
                                    value = thresholdLow,
                                    valueRange = -1f..1f,
                                    onValueChange = { next ->
                                        thresholdLow = next
                                        if (next > thresholdHigh + 1f) {
                                            thresholdHigh = (next - 1f).coerceIn(-1f, 1f)
                                        }
                                    },
                                    onStep = { delta ->
                                        val next = snapAdjustmentStep(thresholdLow, delta, -1f, 1f)
                                        thresholdLow = next
                                        if (next > thresholdHigh + 1f) {
                                            thresholdHigh = (next - 1f).coerceIn(-1f, 1f)
                                        }
                                    },
                                )

                                ParameterSliderRow(
                                    label = "bar ↔ 激活 阈值",
                                    valueText = "${formatSignedPercent(thresholdHigh)} (${cutoffHigh.roundToInt()})",
                                    value = thresholdHigh,
                                    valueRange = -1f..1f,
                                    onValueChange = { next ->
                                        thresholdHigh = next
                                        if (next < thresholdLow - 1f) {
                                            thresholdLow = (next + 1f).coerceIn(-1f, 1f)
                                        }
                                    },
                                    onStep = { delta ->
                                        val next = snapAdjustmentStep(thresholdHigh, delta, -1f, 1f)
                                        thresholdHigh = next
                                        if (next < thresholdLow - 1f) {
                                            thresholdLow = (next + 1f).coerceIn(-1f, 1f)
                                        }
                                    },
                                )

                                ParameterSliderRow(
                                    label = "简化程度",
                                    valueText = "${(simplification * 100f).roundToInt()}%",
                                    value = simplification,
                                    valueRange = 0f..1f,
                                    onValueChange = { simplification = it },
                                    onStep = { delta -> simplification = snapAdjustmentStep(simplification, delta, 0f, 1f) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColorMappingBadge(
    swatch: Color,
    label: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(swatch)
                    .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ParameterSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onStep: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(
                onClick = { onStep(-0.02f) },
                modifier = Modifier.size(32.dp),
            ) {
                Icon(Icons.Rounded.Remove, contentDescription = "减小$label", modifier = Modifier.size(18.dp))
            }
            Slider(
                value = value,
                onValueChange = onValueChange,
                valueRange = valueRange,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = { onStep(0.02f) },
                modifier = Modifier.size(32.dp),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "增大$label", modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun MiniScheduleOverlayMock(modifier: Modifier = Modifier) {
    val lineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
    val cardPrimary = MaterialTheme.colorScheme.primary.copy(alpha = 0.72f)
    val cardTertiary = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.72f)
    ComposeCanvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val gridStroke = 0.75.dp.toPx()
        for (row in 1..4) {
            val y = h * (row / 5f)
            drawLine(lineColor, Offset(0f, y), Offset(w, y), gridStroke)
        }
        for (col in 1..4) {
            val x = w * (col / 5f)
            drawLine(lineColor, Offset(x, 0f), Offset(x, h), gridStroke)
        }
        drawRoundRect(
            color = cardPrimary,
            topLeft = Offset(w * 0.14f, h * 0.10f),
            size = androidx.compose.ui.geometry.Size(w * 0.22f, h * 0.22f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(6.dp.toPx(), 6.dp.toPx()),
        )
        drawRoundRect(
            color = cardTertiary,
            topLeft = Offset(w * 0.56f, h * 0.42f),
            size = androidx.compose.ui.geometry.Size(w * 0.24f, h * 0.20f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(6.dp.toPx(), 6.dp.toPx()),
        )
    }
}

internal fun formatSignedPercent(value: Float): String {
    val pct = (value * 100f).roundToInt()
    return if (pct > 0) "+$pct%" else "$pct%"
}

internal fun snapAdjustmentStep(current: Float, delta: Float, minVal: Float, maxVal: Float): Float {
    val stepped = ((current + delta) * 50f).roundToInt() / 50f
    return stepped.coerceIn(minVal, maxVal)
}
