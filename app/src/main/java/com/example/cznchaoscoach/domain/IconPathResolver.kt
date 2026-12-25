package com.example.cznchaoscoach.domain

import com.example.cznchaoscoach.data.IconCategory
import java.io.File
import java.util.Locale

data class ResolvedIconEntry(
    val category: IconCategory,
    val slugId: String,
    val extension: String
) {
    val relativePath: String
        get() = "${category.folderName}/$slugId.$extension"
}

/**
 * Pure path normalization and security validator for local icon packs.
 * Has zero Android dependencies so it can be unit-tested directly with JUnit.
 */
object IconPathResolver {

    val ALLOWED_EXTENSIONS: Set<String> = setOf("webp", "png", "jpg", "jpeg")

    const val MAX_FILE_BYTES: Long = 2L * 1024L * 1024L      // 2 MB per file
    const val MAX_TOTAL_BYTES: Long = 60L * 1024L * 1024L    // 60 MB total extracted
    const val MAX_FILE_COUNT: Int = 1500                     // 1500 files per zip

    /**
     * Converts an arbitrary display name or filename stem into a safe lowercase slug `[a-z0-9_-]`.
     */
    fun slugify(raw: String): String {
        val lower = raw.trim().lowercase(Locale.ROOT)
        val replaced = lower
            .replace(Regex("[^a-z0-9_-]+"), "_")
            .replace(Regex("_+"), "_")
            .trim('_', '-')
        return replaced
    }

    /**
     * Resolves a raw ZIP entry path into a validated [ResolvedIconEntry], or returns null
     * if the entry must be skipped or rejected for security reasons.
     *
     * Supports:
     * - Direct root layout: `combatants/Orlea.webp`
     * - Single wrapper folder layout: `icons/combatants/Orlea.webp` or `pack/equipment/eq_001.png`
     */
    fun resolveZipEntry(rawEntryName: String): ResolvedIconEntry? {
        if (rawEntryName.isBlank()) return null

        // Reject null bytes
        if (rawEntryName.indexOf('\u0000') >= 0) return null

        // Reject absolute paths (POSIX or Windows drive) and backslash traversal
        if (rawEntryName.startsWith("/") || rawEntryName.startsWith("\\")) return null
        if (Regex("^[a-zA-Z]:").containsMatchIn(rawEntryName)) return null
        if (rawEntryName.contains("..\\") || rawEntryName.contains("\\..")) return null

        // Normalize backslashes to forward slashes AFTER checking backslash traversal
        val normalized = rawEntryName.replace('\\', '/')

        // Skip directories
        if (normalized.endsWith("/")) return null

        // Split segments and reject any empty / dot / dot-dot segments
        val rawSegments = normalized.split("/")
        if (rawSegments.any { it.isBlank() || it == "." || it == ".." }) {
            return null
        }

        // Ignore macOS metadata folders and hidden resource fork files
        if (rawSegments.any { it.equals("__MACOSX", ignoreCase = true) }) return null
        val fileName = rawSegments.last()
        if (fileName.startsWith("._") || fileName.startsWith(".")) return null

        // Allow either 2 segments (category/file) or 3 segments (wrapper/category/file)
        val (categorySegment, _) = when (rawSegments.size) {
            2 -> rawSegments[0] to rawSegments[1]
            3 -> rawSegments[1] to rawSegments[2]
            else -> return null
        }

        val category = IconCategory.fromFolder(categorySegment) ?: return null

        val dotIndex = fileName.lastIndexOf('.')
        if (dotIndex <= 0 || dotIndex >= fileName.length - 1) return null

        val stem = fileName.substring(0, dotIndex)
        val ext = fileName.substring(dotIndex + 1).lowercase(Locale.ROOT)
        if (ext !in ALLOWED_EXTENSIONS) return null

        val slug = slugify(stem)
        if (slug.isEmpty()) return null

        return ResolvedIconEntry(
            category = category,
            slugId = slug,
            extension = ext
        )
    }

    /**
     * Guards against Zip Slip by verifying that the canonical target file resides
     * strictly within the canonical [baseDir].
     */
    fun safeDestinationFile(baseDir: File, relativePath: String): File? {
        if (relativePath.contains("..") || relativePath.startsWith("/") || relativePath.contains("\\")) {
            return null
        }
        return try {
            val baseCanonical = baseDir.canonicalFile
            val targetCanonical = File(baseCanonical, relativePath).canonicalFile
            val basePathWithSep = baseCanonical.path.let {
                if (it.endsWith(File.separator)) it else it + File.separator
            }
            if (targetCanonical.path.startsWith(basePathWithSep)) {
                targetCanonical
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }
}
