package com.example.cznchaoscoach.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.View
import android.widget.ImageView
import com.example.cznchaoscoach.domain.IconPathResolver
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * Runtime local icon loader from `filesDir/icons/<category>/<iconId>.<ext>`.
 * - Safe 2-pass BitmapFactory decoding targeting max 128x128 px (ARGB_8888)
 * - 8 MB LruCache cleared whenever icon pack changes
 * - Tag-checked async ImageView binding to prevent RecyclerView recycling glitches
 * - Deterministic monogram badge fallback when icon toggle is OFF or file is missing/corrupt
 */
class LocalIconStore private constructor(private val appContext: Context) {

    private val iconsRoot = File(appContext.filesDir, "icons")
    private val mainHandler = Handler(Looper.getMainLooper())
    private val decodeExecutor = Executors.newSingleThreadExecutor()

    private val maxCacheBytes = 8 * 1024 * 1024 // 8 MB
    private val memoryCache = object : LruCache<String, Bitmap>(maxCacheBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private val monogramColors = intArrayOf(
        Color.parseColor("#3B82F6"),
        Color.parseColor("#10B981"),
        Color.parseColor("#F59E0B"),
        Color.parseColor("#8B5CF6"),
        Color.parseColor("#EC4899"),
        Color.parseColor("#06B6D4"),
        Color.parseColor("#EF4444"),
        Color.parseColor("#6366F1")
    )

    fun clearCache() {
        memoryCache.evictAll()
    }

    fun getPackStats(): IconPackStats {
        var combatants = 0
        var equipment = 0
        var cards = 0
        var totalBytes = 0L

        IconCategory.entries.forEach { cat ->
            val dir = File(iconsRoot, cat.folderName)
            if (dir.exists() && dir.isDirectory) {
                val files = dir.listFiles()?.filter { it.isFile && isAllowedExtension(it.name) } ?: emptyList()
                val size = files.sumOf { it.length() }
                totalBytes += size
                when (cat) {
                    IconCategory.COMBATANTS -> combatants = files.size
                    IconCategory.EQUIPMENT -> equipment = files.size
                    IconCategory.CARDS -> cards = files.size
                }
            }
        }

        return IconPackStats(combatants, equipment, cards, totalBytes)
    }

    fun findIconFile(category: IconCategory, iconId: String?, fallbackName: String? = null): File? {
        val candidateRaw = iconId?.takeIf { it.isNotBlank() } ?: fallbackName?.takeIf { it.isNotBlank() } ?: return null
        val slug = IconPathResolver.slugify(candidateRaw)
        if (slug.isEmpty()) return null

        val catDir = File(iconsRoot, category.folderName)
        if (!catDir.exists() || !catDir.isDirectory) return null

        for (ext in IconPathResolver.ALLOWED_EXTENSIONS) {
            val file = File(catDir, "$slug.$ext")
            if (file.exists() && file.isFile && file.length() > 0L) {
                return file
            }
        }
        return null
    }

    fun hasIcon(category: IconCategory, iconId: String?, fallbackName: String? = null): Boolean {
        return findIconFile(category, iconId, fallbackName) != null
    }

    /**
     * Binds an icon or deterministic monogram fallback to [imageView].
     * Always sets `imageView.tag` so recycled views never show stale bitmaps.
     */
    fun bindIcon(
        imageView: ImageView,
        category: IconCategory,
        iconId: String?,
        displayName: String,
        iconsEnabled: Boolean,
        hideIfMissing: Boolean = false
    ) {
        val slug = IconPathResolver.slugify(iconId?.takeIf { it.isNotBlank() } ?: displayName)
        val cacheKey = "${category.folderName}:$slug"
        imageView.tag = cacheKey

        if (!iconsEnabled) {
            if (hideIfMissing) {
                imageView.visibility = View.GONE
            } else {
                imageView.visibility = View.VISIBLE
                imageView.setImageDrawable(createMonogramDrawable(displayName))
            }
            return
        }

        val cached = memoryCache.get(cacheKey)
        if (cached != null && !cached.isRecycled) {
            imageView.visibility = View.VISIBLE
            imageView.setImageBitmap(cached)
            return
        }

        val file = findIconFile(category, iconId, displayName)
        if (file == null) {
            if (hideIfMissing) {
                imageView.visibility = View.GONE
            } else {
                imageView.visibility = View.VISIBLE
                imageView.setImageDrawable(createMonogramDrawable(displayName))
            }
            return
        }

        // Show placeholder immediately while decoding off main thread
        if (!hideIfMissing) {
            imageView.visibility = View.VISIBLE
            imageView.setImageDrawable(createMonogramDrawable(displayName))
        } else {
            imageView.visibility = View.GONE
        }

        decodeExecutor.execute {
            val bitmap = decodeSampledBitmap(file, TARGET_MAX_PX, TARGET_MAX_PX)
            if (bitmap != null) {
                memoryCache.put(cacheKey, bitmap)
            }
            mainHandler.post {
                if (imageView.tag == cacheKey) {
                    if (bitmap != null) {
                        imageView.visibility = View.VISIBLE
                        imageView.setImageBitmap(bitmap)
                    } else if (hideIfMissing) {
                        imageView.visibility = View.GONE
                    } else {
                        imageView.visibility = View.VISIBLE
                        imageView.setImageDrawable(createMonogramDrawable(displayName))
                    }
                }
            }
        }
    }

    private fun decodeSampledBitmap(file: File, reqWidth: Int, reqHeight: Int): Bitmap? {
        return runCatching {
            val boundsOpts = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeFile(file.absolutePath, boundsOpts)
            if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) {
                return null
            }

            val sampleSize = calculateInSampleSize(boundsOpts.outWidth, boundsOpts.outHeight, reqWidth, reqHeight)
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
        }.getOrNull()
    }

    private fun calculateInSampleSize(width: Int, height: Int, reqWidth: Int, reqHeight: Int): Int {
        var inSampleSize = 1
        if (height > reqHeight || width > reqWidth) {
            val halfHeight = height / 2
            val halfWidth = width / 2
            while ((halfHeight / inSampleSize) >= reqHeight && (halfWidth / inSampleSize) >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return inSampleSize.coerceAtLeast(1)
    }

    fun createMonogramDrawable(displayName: String, sizePx: Int = 96): Drawable {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pickColor(displayName)
            style = Paint.Style.FILL
        }
        val radius = sizePx / 2f
        canvas.drawCircle(radius, radius, radius, bgPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(60, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = sizePx * 0.04f
        }
        canvas.drawCircle(radius, radius, radius - borderPaint.strokeWidth / 2f, borderPaint)

        val initials = extractInitials(displayName)
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = if (initials.length == 1) sizePx * 0.48f else sizePx * 0.38f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
        val bounds = Rect()
        textPaint.getTextBounds(initials, 0, initials.length, bounds)
        val y = radius - bounds.exactCenterY()
        canvas.drawText(initials, radius, y, textPaint)

        return BitmapDrawable(appContext.resources, bitmap)
    }

    private fun extractInitials(name: String): String {
        val parts = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (parts.isEmpty()) return "?"
        return if (parts.size >= 2) {
            "${parts[0].first()}${parts[1].first()}".uppercase()
        } else {
            parts[0].take(2).uppercase()
        }
    }

    private fun pickColor(key: String): Int {
        val idx = abs(key.lowercase().hashCode()) % monogramColors.size
        return monogramColors[idx]
    }

    private fun isAllowedExtension(fileName: String): Boolean {
        val dot = fileName.lastIndexOf('.')
        if (dot <= 0 || dot >= fileName.length - 1) return false
        return fileName.substring(dot + 1).lowercase() in IconPathResolver.ALLOWED_EXTENSIONS
    }

    companion object {
        private const val TARGET_MAX_PX = 128

        @Volatile
        private var instance: LocalIconStore? = null

        fun getInstance(context: Context): LocalIconStore {
            return instance ?: synchronized(this) {
                instance ?: LocalIconStore(context.applicationContext).also { instance = it }
            }
        }
    }
}
