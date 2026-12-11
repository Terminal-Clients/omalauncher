package dev.omalauncher.xr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.view.View
import kotlin.math.max

/**
 * The panel that wraps the scene: the current wallpaper, read the way a 360 backdrop wants it.
 *
 * A wide panorama (2:1 or wider) is stretched round the whole cylinder, where it belongs. An ordinary photo would
 * only repeat and stretch there, so it hangs as one picture in front of the user and fades out on both sides into the
 * wallpaper's own average colour — a wall with a poster on it rather than a duplicated texture.
 *
 * A View, not Compose: Spatial SDK draws it into the scene's own texture, and a plain Canvas keeps that path short.
 * The theme loads while the scene is already up, so the bitmap is asked for again on a timer until it arrives.
 */
internal class BackdropView(
    context: Context,
    private val wallpaper: () -> Bitmap?,
    private val scrim: Int,
) : View(context) {
    private val photoPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val backgroundPaint = Paint()
    private val fadePaint = Paint()

    /** Fills the picture without stretching: the wallpaper keeps its proportions and the edges are cropped. */
    private val src = Rect()

    private var bitmap: Bitmap? = null
    private var average = scrim

    override fun onDraw(canvas: Canvas) {
        val image = bitmap ?: wallpaper()?.also { loaded ->
            bitmap = loaded
            average = SceneWallpaper.average(loaded)
            invalidate()
        }
        if (image == null) {
            canvas.drawColor(scrim)
            postInvalidateDelayed(RETRY_MS)
            return
        }
        if (width <= 0 || height <= 0) return
        val base = shade(average, 0.5f)
        drawBackground(canvas, base)
        if (image.width >= image.height * 2) {
            // Already a panorama: the whole texture round the cylinder, cropped vertically by the view's aspect.
            src.set(0, 0, image.width, image.height)
            canvas.drawBitmap(image, src, Rect(0, 0, width, height), photoPaint)
            return
        }
        drawMural(canvas, image, base)
    }

    /** The colour past the picture: a vertical gradient of the wallpaper's own tone, not a flat chip of it. */
    private fun drawBackground(
        canvas: Canvas,
        base: Int,
    ) {
        backgroundPaint.shader =
            LinearGradient(
                0f,
                0f,
                0f,
                height.toFloat(),
                shade(base, 1.25f),
                shade(base, 0.55f),
                Shader.TileMode.CLAMP,
            )
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), backgroundPaint)
    }

    private fun drawMural(
        canvas: Canvas,
        image: Bitmap,
        base: Int,
    ) {
        // The front half of the cylinder: 180 degrees of the 360 the panel covers.
        val left = width / 4f
        val right = left + width / 2f
        val top = height * 0.08f
        val bottom = height * 0.92f
        crop(image, Rect(left.toInt(), top.toInt(), right.toInt(), bottom.toInt()))
        canvas.drawBitmap(image, src, Rect(left.toInt(), top.toInt(), right.toInt(), bottom.toInt()), photoPaint)

        // The sides dissolve into the background, so the photo's own edges never show as a hard frame.
        val fade = width / 8f
        fadePaint.shader =
            LinearGradient(left, 0f, left + fade, 0f, shade(base, 1.0f), clear(shade(base, 1.0f)), Shader.TileMode.CLAMP)
        canvas.drawRect(left, top, left + fade, bottom, fadePaint)
        fadePaint.shader =
            LinearGradient(right - fade, 0f, right, 0f, clear(shade(base, 1.0f)), shade(base, 1.0f), Shader.TileMode.CLAMP)
        canvas.drawRect(right - fade, top, right, bottom, fadePaint)
    }

    /** Centre-crop [image] into [target]'s aspect, leaving the result in [src]. */
    private fun crop(
        image: Bitmap,
        target: Rect,
    ) {
        val scale = max(target.width() / image.width.toFloat(), target.height() / image.height.toFloat())
        val w = (image.width * scale).toInt().coerceAtMost(image.width)
        val h = (image.height * scale).toInt().coerceAtMost(image.height)
        val left = (image.width - w) / 2
        val top = (image.height - h) / 2
        src.set(left, top, left + w, top + h)
    }

    private fun shade(
        color: Int,
        factor: Float,
    ): Int =
        Color.rgb(
            ((color shr 16 and 0xFF) * factor).toInt().coerceIn(0, 255),
            ((color shr 8 and 0xFF) * factor).toInt().coerceIn(0, 255),
            ((color and 0xFF) * factor).toInt().coerceIn(0, 255),
        )

    private fun clear(color: Int): Int = color and 0x00FFFFFF

    private companion object {
        const val RETRY_MS = 300L
    }
}
