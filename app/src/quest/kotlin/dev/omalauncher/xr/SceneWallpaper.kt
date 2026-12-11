package dev.omalauncher.xr

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

/**
 * The wallpaper as the scene's texture. The launcher's own [dev.omalauncher.theme.ThemeStore.wallpaper] is a Compose
 * bitmap for a phone-sized window; a texture 25 m around needs more pixels, so the background file is decoded at up
 * to 4096 px on the long side instead of being scaled up from the window's copy.
 */
internal object SceneWallpaper {
    private var decoded: Pair<File, Bitmap>? = null

    /** One file at a time: the backdrop asks again on every frame until the theme has loaded. */
    fun decode(file: File?): Bitmap? {
        if (file == null || !file.isFile) return null
        decoded?.let { (known, bitmap) -> if (known.path == file.path) return bitmap }
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, size)
        if (size.outWidth <= 0 || size.outHeight <= 0) return null
        var sample = 1
        while (maxOf(size.outWidth, size.outHeight) / (sample * 2) >= 4096) sample *= 2
        val bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
        if (bitmap != null) decoded = file to bitmap
        return bitmap
    }

    /** The colour the scene fades into past the photo: a coarse average, which is all a backdrop needs. */
    fun average(bitmap: Bitmap): Int {
        // The launcher's own wallpaper is often a HARDWARE bitmap, which refuses getPixel.
        val readable = if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) else bitmap
        if (readable == null) return android.graphics.Color.BLACK
        var r = 0L
        var g = 0L
        var b = 0L
        var n = 0
        for (y in 1 until 8) {
            for (x in 1 until 8) {
                val pixel = readable.getPixel(readable.width * x / 8, readable.height * y / 8)
                r += (pixel shr 16) and 0xFF
                g += (pixel shr 8) and 0xFF
                b += pixel and 0xFF
                n++
            }
        }
        if (readable !== bitmap) readable.recycle()
        return android.graphics.Color.rgb((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
    }
}
