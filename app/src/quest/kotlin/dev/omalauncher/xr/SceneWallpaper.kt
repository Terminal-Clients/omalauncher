package dev.omalauncher.xr

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

/**
 * The wallpaper as the scene's picture. The launcher's own [dev.omalauncher.theme.ThemeStore.wallpaper] is a Compose
 * bitmap for a phone-sized window; a frame 3.6 m wide needs more pixels, so the background file is decoded at up to
 * 4096 px on the long side instead of being scaled up from the window's copy.
 */
internal object SceneWallpaper {
    private var decoded: Pair<File, Bitmap>? = null

    /** One file at a time: the picture asks again on every frame until the theme has loaded. */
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


}
