package com.pokechampions.tracker.capture

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.annotation.RequiresApi
import com.pokechampions.tracker.R
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 캡처 프레임을 PNG로 저장합니다.
 *
 * - Android 10+: MediaStore `Pictures/PokeChampionsTracker` → 갤러리에서 바로 확인 가능, 권한 불필요
 * - Android 8~9: 앱 전용 외부 저장소 (`WRITE_EXTERNAL_STORAGE` 권한을 피하기 위함)
 *   → `adb pull /sdcard/Android/data/com.pokechampions.tracker/files/Pictures`
 */
class FrameStore(private val context: Context) {

    private val nameFormat = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US)

    /** @return 저장된 파일 이름, 실패 시 null (저장 실패가 캡처 세션을 중단시키지 않도록 예외를 삼킴) */
    fun save(frame: Bitmap): String? {
        val name = "pct_${nameFormat.format(Date())}.png"
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) saveToMediaStore(frame, name)
            else saveToAppDirectory(frame, name)
            name
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save frame $name", e)
            null
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun saveToMediaStore(frame: Bitmap, name: String) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$ALBUM_NAME")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("MediaStore insert returned null")
        try {
            resolver.openOutputStream(uri)?.use { frame.compress(Bitmap.CompressFormat.PNG, 100, it) }
                ?: throw IOException("Cannot open output stream for $uri")
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null) // 반쯤 쓰인 항목이 갤러리에 남지 않도록 정리
            throw e
        }
    }

    private fun saveToAppDirectory(frame: Bitmap, name: String) {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES)
            ?: throw IOException("External files dir unavailable")
        File(dir, name).outputStream().use { frame.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    companion object {
        private const val TAG = "FrameStore"
        const val ALBUM_NAME = "PokeChampionsTracker"

        fun locationLabel(context: Context): String = context.getString(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) R.string.capture_location_gallery
            else R.string.capture_location_app_dir
        )
    }
}
