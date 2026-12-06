package com.pokechampions.tracker.core.capture

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 디버그 스냅샷/샘플 프레임을 PNG로 저장합니다.
 * - Android 10+: MediaStore `Pictures/PokeChampionsTracker`
 * - Android 8~9: 앱 전용 외부 저장소
 */
class FrameStore(private val context: Context) {

    private val nameFormat = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US)

    fun save(frame: Bitmap): String? {
        val name = "pct_${nameFormat.format(Date())}.jpg"
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) saveToMediaStore(frame, name)
            else saveToAppDirectory(frame, name)
            name
        } catch (e: Exception) {
            Timber.e(e, "Failed to save frame %s", name)
            null
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun saveToMediaStore(frame: Bitmap, name: String) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$ALBUM_NAME")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("MediaStore insert returned null")
        try {
            resolver.openOutputStream(uri)?.use { frame.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
                ?: throw IOException("Cannot open output stream for $uri")
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    private fun saveToAppDirectory(frame: Bitmap, name: String) {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES)
            ?: throw IOException("External files dir unavailable")
        File(dir, name).outputStream().use { frame.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
    }

    companion object {
        const val ALBUM_NAME = "PokeChampionsTracker"
        private const val JPEG_QUALITY = 88

        fun locationLabel(context: Context): String = context.getString(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) R.string.capture_location_gallery
            else R.string.capture_location_app_dir
        )
    }
}
