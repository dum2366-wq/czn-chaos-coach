package com.example.cznchaoscoach.data

import android.content.Context
import android.net.Uri
import com.example.cznchaoscoach.domain.IconPathResolver
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

/**
 * Safely extracts user-supplied icon pack ZIP files into `filesDir/icons/`
 * using ZipInputStream and strict validation from [IconPathResolver].
 */
class IconZipImporter(private val context: Context) {

    fun iconsRootDir(): File = File(context.filesDir, "icons")

    /**
     * Imports a ZIP archive from a SAF content [uri]. Must be invoked on a background thread.
     */
    fun importFromUri(
        uri: Uri,
        mode: IconImportMode = IconImportMode.REPLACE
    ): IconImportSummary {
        val iconsRoot = iconsRootDir()
        if (mode == IconImportMode.REPLACE && iconsRoot.exists()) {
            iconsRoot.deleteRecursively()
        }
        iconsRoot.mkdirs()
        IconCategory.entries.forEach { cat ->
            File(iconsRoot, cat.folderName).mkdirs()
        }

        var combatantsCount = 0
        var equipmentCount = 0
        var cardsCount = 0
        var skippedCount = 0
        var processedFiles = 0
        var totalExtractedBytes = 0L
        var abortedReason: String? = null

        val inputStream = context.contentResolver.openInputStream(uri)
            ?: return IconImportSummary(0, 0, 0, 0, "Tidak dapat membuka file ZIP yang dipilih.")

        val buffer = ByteArray(8192)

        inputStream.use { rawIn ->
            ZipInputStream(BufferedInputStream(rawIn)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (entry.isDirectory) {
                        zis.closeEntry()
                        continue
                    }

                    val resolved = IconPathResolver.resolveZipEntry(entry.name)
                    if (resolved == null) {
                        skippedCount++
                        zis.closeEntry()
                        continue
                    }

                    if (processedFiles >= IconPathResolver.MAX_FILE_COUNT) {
                        abortedReason = "Batas maksimum ${IconPathResolver.MAX_FILE_COUNT} file tercapai."
                        zis.closeEntry()
                        break
                    }

                    // Declared size guard (if available)
                    if (entry.size > IconPathResolver.MAX_FILE_BYTES) {
                        skippedCount++
                        zis.closeEntry()
                        continue
                    }

                    val destFile = IconPathResolver.safeDestinationFile(iconsRoot, resolved.relativePath)
                    if (destFile == null) {
                        skippedCount++
                        zis.closeEntry()
                        continue
                    }

                    destFile.parentFile?.mkdirs()
                    var entryBytes = 0L
                    var exceededFileLimit = false
                    var exceededTotalLimit = false

                    FileOutputStream(destFile).use { fos ->
                        while (true) {
                            val read = zis.read(buffer)
                            if (read <= 0) break
                            entryBytes += read
                            if (entryBytes > IconPathResolver.MAX_FILE_BYTES) {
                                exceededFileLimit = true
                                break
                            }
                            if (totalExtractedBytes + entryBytes > IconPathResolver.MAX_TOTAL_BYTES) {
                                exceededTotalLimit = true
                                break
                            }
                            fos.write(buffer, 0, read)
                        }
                    }

                    if (exceededTotalLimit) {
                        destFile.delete()
                        abortedReason = "Batas total ukuran ekstrak 60 MB tercapai."
                        zis.closeEntry()
                        break
                    }

                    if (exceededFileLimit || entryBytes == 0L) {
                        destFile.delete()
                        skippedCount++
                        zis.closeEntry()
                        continue
                    }

                    totalExtractedBytes += entryBytes
                    processedFiles++

                    when (resolved.category) {
                        IconCategory.COMBATANTS -> combatantsCount++
                        IconCategory.EQUIPMENT -> equipmentCount++
                        IconCategory.CARDS -> cardsCount++
                    }

                    zis.closeEntry()
                }
            }
        }

        // Invalidate bitmap cache after importing a pack
        LocalIconStore.getInstance(context).clearCache()

        return IconImportSummary(
            combatantsImported = combatantsCount,
            equipmentImported = equipmentCount,
            cardsImported = cardsCount,
            skippedCount = skippedCount,
            abortedReason = abortedReason
        )
    }

    fun deleteIconPack() {
        val root = iconsRootDir()
        if (root.exists()) {
            root.deleteRecursively()
        }
        LocalIconStore.getInstance(context).clearCache()
    }
}
