package com.mastertracker.masterusage

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.util.concurrent.Executors

object IconLoader {
    private const val ICON_DP = 48
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newFixedThreadPool(2)

    private val cache = object : LruCache<String, Bitmap>(2048) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return (value.byteCount / 1024).coerceAtLeast(1)
        }
    }

    fun loadIcon(context: Context, packageName: String, target: ImageView) {
        target.tag = packageName
        val cached = cache.get(packageName)
        if (cached != null && !cached.isRecycled) {
            target.setImageBitmap(cached)
            return
        }

        target.setImageDrawable(null)
        val appContext = context.applicationContext
        val sizePx = ThemeManager.dpToPx(appContext, ICON_DP.toFloat()).coerceAtLeast(48)

        executor.execute {
            val bitmap = decodeDownscaled(appContext.packageManager, packageName, sizePx)
            if (bitmap != null) {
                cache.put(packageName, bitmap)
                mainHandler.post {
                    if (target.tag == packageName) {
                        target.setImageBitmap(bitmap)
                    }
                }
            }
        }
    }

    private fun decodeDownscaled(pm: PackageManager, packageName: String, sizePx: Int): Bitmap? {
        return try {
            val drawable = pm.getApplicationIcon(packageName)
            drawableToScaledBitmap(drawable, sizePx)
        } catch (_: Throwable) {
            null
        }
    }

    private fun drawableToScaledBitmap(drawable: Drawable, sizePx: Int): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null && !drawable.bitmap.isRecycled) {
            val src = drawable.bitmap
            if (src.width == sizePx && src.height == sizePx) return src
            return Bitmap.createScaledBitmap(src, sizePx, sizePx, true)
        }
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, sizePx, sizePx)
        drawable.draw(canvas)
        return bitmap
    }
}
