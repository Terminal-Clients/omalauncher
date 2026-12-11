package dev.omalauncher.xr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.View
import kotlin.math.max

/**
 * The panel that hangs behind the launcher: the current wallpaper, centre-cropped to the panel's aspect and dimmed
 * so text on the launcher stays readable. A View, not Compose: Spatial SDK draws it into the scene's own texture,
 * and a plain Canvas keeps that path short.
 *
 * The theme loads while the scene is already up, so the bitmap is asked for again on a timer until it arrives.
 */
internal class BackdropView(
    context: Context,
    private val wallpaper: () -> Bitmap?,
    private val scrim: Int,
) : View(context) {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    /** Fills the panel without stretching: the wallpaper keeps its proportions and the edges are cropped. */
    private val src = Rect()

    private var bitmap: Bitmap? = null

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(scrim)
        val image = bitmap ?: wallpaper()?.also { bitmap = it; invalidate() }
        if (image == null) {
            postInvalidateDelayed(RETRY_MS)
            return
        }
        if (width <= 0 || height <= 0) return
        val scale = max(width / image.width.toFloat(), height / image.height.toFloat())
        val w = (image.width * scale).toInt().coerceAtMost(image.width)
        val h = (image.height * scale).toInt().coerceAtMost(image.height)
        val left = (image.width - w) / 2
        val top = (image.height - h) / 2
        src.set(left, top, left + w, top + h)
        canvas.drawBitmap(image, src, Rect(0, 0, width, height), paint)
    }

    private companion object {
        const val RETRY_MS = 300L
    }
}
