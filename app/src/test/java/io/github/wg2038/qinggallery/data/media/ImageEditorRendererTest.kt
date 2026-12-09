package io.github.wg2038.qinggallery.data.media

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import io.github.wg2038.qinggallery.domain.usecase.EditorTransformState
import io.github.wg2038.qinggallery.domain.usecase.NormalizedCropRect
import org.junit.Assert.assertEquals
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
}
