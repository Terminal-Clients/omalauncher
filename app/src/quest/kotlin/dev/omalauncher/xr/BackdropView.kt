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
 */
internal class BackdropView(
    context: Context,
    private val wallpaper: Bitmap?,
    private val scrim: Int,
) : View(context) {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    /** Fills the panel without stretching: the wallpaper keeps its proportions and the edges are cropped. */
    private val src = Rect()

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(scrim)
        val bitmap = wallpaper ?: return
        if (width <= 0 || height <= 0) return
        val scale = max(width / bitmap.width.toFloat(), height / bitmap.height.toFloat())
        val w = (bitmap.width * scale).toInt().coerceAtMost(bitmap.width)
        val h = (bitmap.height * scale).toInt().coerceAtMost(bitmap.height)
        val left = (bitmap.width - w) / 2
        val top = (bitmap.height - h) / 2
        src.set(left, top, left + w, top + h)
        canvas.drawBitmap(bitmap, src, Rect(0, 0, width, height), paint)
    }
}
