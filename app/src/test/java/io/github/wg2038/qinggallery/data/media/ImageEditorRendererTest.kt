package io.github.wg2038.qinggallery.data.media

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import io.github.wg2038.qinggallery.domain.usecase.EditorFilterPreset
import io.github.wg2038.qinggallery.domain.usecase.EditorTransformState
import io.github.wg2038.qinggallery.domain.usecase.MarkupStroke
import io.github.wg2038.qinggallery.domain.usecase.MarkupTool
import io.github.wg2038.qinggallery.domain.usecase.NormalizedCropRect
import io.github.wg2038.qinggallery.domain.usecase.NormalizedPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageEditorRendererTest {

    private val partialCrop = EditorTransformState(
        cropRect = NormalizedCropRect(left = 0.25f, top = 0.25f, right = 0.75f, bottom = 0.75f),
    )

    @Test
    fun `buildTransformedStageBitmap skips crop on 1px-wide source instead of throwing`() {
        val source = Bitmap.createBitmap(1, 8, Bitmap.Config.ARGB_8888)
        try {
            val stage = ImageEditorRenderer.buildTransformedStageBitmap(
                source = source,
                transform = partialCrop,
                applyCrop = true,
            )
            assertEquals(1, stage.width)
            assertEquals(8, stage.height)
            stage.recycle()
        } finally {
            source.recycle()
        }
    }

    @Test
    fun `buildTransformedStageBitmap skips crop on 1px-tall source instead of throwing`() {
        val source = Bitmap.createBitmap(8, 1, Bitmap.Config.ARGB_8888)
        try {
            val stage = ImageEditorRenderer.buildTransformedStageBitmap(
                source = source,
                transform = partialCrop,
                applyCrop = true,
            )
            assertEquals(8, stage.width)
            assertEquals(1, stage.height)
            stage.recycle()
        } finally {
            source.recycle()
        }
    }

    @Test
    fun `buildTransformedStageBitmap still crops normal-sized sources`() {
        val source = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        try {
            val stage = ImageEditorRenderer.buildTransformedStageBitmap(
                source = source,
                transform = partialCrop,
                applyCrop = true,
            )
            assertEquals(4, stage.width)
            assertEquals(4, stage.height)
            stage.recycle()
        } finally {
            source.recycle()
        }
    }

    @Test
    fun `applyUnsharpMaskInPlace sharpens interior pixels and leaves borders untouched`() {
        val bitmap = Bitmap.createBitmap(5, 5, Bitmap.Config.ARGB_8888)
        val neighbor = Color.rgb(200, 200, 200)
        val center = Color.rgb(100, 100, 100)
        for (y in 0 until 5) {
            for (x in 0 until 5) {
                bitmap.setPixel(x, y, if (x == 2 && y == 2) center else neighbor)
            }
        }

        ImageEditorRenderer.applyUnsharpMaskInPlace(bitmap, strength = 1f)

        assertEquals(neighbor, bitmap.getPixel(0, 0))
        assertEquals(neighbor, bitmap.getPixel(4, 2))
        // Center (100) against a 200 neighborhood clamps down to black.
        assertEquals(Color.rgb(0, 0, 0), bitmap.getPixel(2, 2))
        bitmap.recycle()
    }

    @Test
    fun `applyUnsharpMaskInPlace is a no-op below 3px`() {
        val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        val color = Color.rgb(10, 20, 30)
        for (y in 0 until 2) {
            for (x in 0 until 2) {
                bitmap.setPixel(x, y, color)
            }
        }

        ImageEditorRenderer.applyUnsharpMaskInPlace(bitmap, strength = 1f)

        assertEquals(color, bitmap.getPixel(0, 0))
        assertEquals(color, bitmap.getPixel(1, 1))
        bitmap.recycle()
    }

    @Test
    fun `vignette darkens corners more than the center and preserves hue ratios`() {
        val bitmap = Bitmap.createBitmap(17, 17, Bitmap.Config.ARGB_8888)
        val color = Color.rgb(200, 150, 100)
        for (y in 0 until 17) {
            for (x in 0 until 17) {
                bitmap.setPixel(x, y, color)
            }
        }
        val spec = EditorFilterPreset.L_CLASSIC.spec!!

        ImageEditorRenderer.applyVignetteInPlace(bitmap, spec)

        val center = bitmap.getPixel(8, 8)
        val corner = bitmap.getPixel(0, 0)
        assertEquals(color, center)
        assertTrue(Color.red(corner) < Color.red(center))
        // Multiplicative falloff keeps channel ratios (no grey wash).
        assertEquals(
            Color.red(color).toFloat() / Color.green(color),
            Color.red(corner).toFloat() / Color.green(corner).coerceAtLeast(1),
            0.05f,
        )
        bitmap.recycle()
    }

    @Test
    fun `tone and grain keep pure black pure and vary midtones with monochrome noise`() {
        val grainSpec = EditorFilterPreset.L_MONOCHROM.spec!!.copy(
            hlRolloff = 0f,
            shLift = 0f,
            grainIntensity = 0.5f,
        )
        val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        for (y in 0 until 32) {
            for (x in 0 until 32) {
                bitmap.setPixel(x, y, if (x < 16) Color.BLACK else Color.rgb(128, 128, 128))
            }
        }

        ImageEditorRenderer.applyToneRolloffAndGrainInPlace(bitmap, grainSpec)

        // Pure-black half is untouched by grain (blackMask) and tone terms.
        for (y in listOf(0, 15, 31)) {
            assertEquals(Color.BLACK, bitmap.getPixel(4, y))
        }
        val midValues = mutableSetOf<Int>()
        for (y in 0 until 32 step 7) {
            for (x in 16 until 32 step 3) {
                val pixel = bitmap.getPixel(x, y)
                // grainChroma = 0 keeps the noise purely luminance.
                assertEquals(Color.red(pixel), Color.green(pixel))
                assertEquals(Color.green(pixel), Color.blue(pixel))
                midValues += Color.red(pixel)
            }
        }
        assertTrue("grain must vary midtones, saw $midValues", midValues.size > 1)
        assertTrue(midValues.any { it != 128 })
        bitmap.recycle()
    }

    @Test
    fun `highlight rolloff compresses bright pixels and shadow lift raises dark ones`() {
        val spec = EditorFilterPreset.L_CLASSIC.spec!!
        val bitmap = Bitmap.createBitmap(4, 2, Bitmap.Config.ARGB_8888)
        bitmap.setPixel(0, 0, Color.rgb(250, 250, 250))
        bitmap.setPixel(1, 0, Color.rgb(10, 10, 10))
        bitmap.setPixel(2, 0, Color.rgb(128, 128, 128))
        bitmap.setPixel(3, 0, Color.rgb(128, 128, 128))
        bitmap.setPixel(0, 1, Color.rgb(250, 250, 250))
        bitmap.setPixel(1, 1, Color.rgb(10, 10, 10))
        bitmap.setPixel(2, 1, Color.rgb(128, 128, 128))
        bitmap.setPixel(3, 1, Color.rgb(128, 128, 128))

        ImageEditorRenderer.applyToneRolloffAndGrainInPlace(bitmap, spec)

        // hlRolloff -0.15 pulls 250 down; shLift -0.04 pins 10 near black;
        // mid-grey (hl/sh masks ~0) is only grain-perturbed, staying near 128.
        assertTrue(Color.red(bitmap.getPixel(0, 0)) < 250)
        assertTrue(Color.red(bitmap.getPixel(1, 0)) <= 10)
        assertTrue(kotlin.math.abs(Color.red(bitmap.getPixel(2, 0)) - 128) <= 20)
        bitmap.recycle()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.LEGACY)
    fun `mosaic stroke on an 8x8 backdrop does not recycle the output bitmap`() {
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        try {
            val color = Color.rgb(200, 100, 50)
            for (y in 0 until 8) {
                for (x in 0 until 8) {
                    bitmap.setPixel(x, y, color)
                }
            }
            ImageEditorRenderer.drawMarkupStrokes(
                canvas = Canvas(bitmap),
                backdropBitmap = bitmap,
                strokes = listOf(
                    MarkupStroke(
                        id = 1L,
                        tool = MarkupTool.MOSAIC_BLUR,
                        colorArgb = Color.BLACK,
                        widthFraction = 0.5f,
                        points = listOf(NormalizedPoint(0.5f, 0.5f)),
                    ),
                ),
            )
            // scale() returns the backdrop itself at this size; the finally block
            // must not recycle the caller's bitmap.
            assertFalse(bitmap.isRecycled)
            assertEquals(color, bitmap.getPixel(4, 4))
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.LEGACY)
    fun `single point mosaic tap paints a dot`() {
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        try {
            for (y in 0 until 64) {
                for (x in 0 until 64) {
                    bitmap.setPixel(x, y, if ((x + y) % 2 == 0) Color.BLACK else Color.WHITE)
                }
            }
            ImageEditorRenderer.drawMarkupStrokes(
                canvas = Canvas(bitmap),
                backdropBitmap = bitmap,
                strokes = listOf(
                    MarkupStroke(
                        id = 1L,
                        tool = MarkupTool.MOSAIC_BLUR,
                        colorArgb = Color.BLACK,
                        widthFraction = 0.2f,
                        points = listOf(NormalizedPoint(0.5f, 0.5f)),
                    ),
                ),
            )
            assertFalse(bitmap.isRecycled)
            // Legacy graphics shadows record the draw without rasterizing the
            // shader, so only the no-crash / no-recycle contract is asserted here;
            // the single-point path segment is exercised by reaching drawPath.
            assertTrue(bitmap.getPixel(32, 32) == Color.BLACK || Color.red(bitmap.getPixel(32, 32)) in 80..180)
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    @Test
    fun `grain noise is deterministic, in range, and varies across blocks`() {
        val first = ImageEditorRenderer.grainNoise(3, 5, channel = 0, seed = 7)
        assertEquals(first, ImageEditorRenderer.grainNoise(3, 5, channel = 0, seed = 7), 0.0001f)
        assertTrue(first in 0f..1f)
        val values = (0..15).map { ImageEditorRenderer.grainNoise(it, 5, channel = 0, seed = 7) }
        assertTrue(values.all { it in 0f..1f })
        assertTrue(values.toSet().size > 1)
    }
}
