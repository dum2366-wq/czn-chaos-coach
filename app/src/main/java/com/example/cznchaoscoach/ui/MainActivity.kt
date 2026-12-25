package com.example.cznchaoscoach.ui

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.cznchaoscoach.R
import com.example.cznchaoscoach.data.AppPreferences
import com.example.cznchaoscoach.data.IconImportMode
import com.example.cznchaoscoach.data.IconZipImporter
import com.example.cznchaoscoach.data.JsonRepository
import com.example.cznchaoscoach.data.LocalIconStore
import com.example.cznchaoscoach.data.OcrCropMode
import com.example.cznchaoscoach.databinding.ActivityMainBinding
import com.example.cznchaoscoach.overlay.FloatingOverlayService
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: AppPreferences
    private lateinit var repo: JsonRepository
    private lateinit var zipImporter: IconZipImporter
    private lateinit var iconStore: LocalIconStore

    private val bgExecutor = Executors.newSingleThreadExecutor()

    private var pendingJsonTargetFile: String = JsonRepository.FILE_ENCOUNTERS
    private var pendingExportTargetFile: String = JsonRepository.FILE_ENCOUNTERS
    private var pendingZipImportMode: IconImportMode = IconImportMode.REPLACE

    private val overlaySettingsLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        updatePermissionStatus()
    }

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        updatePermissionStatus()
    }

    private val mediaProjectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            FloatingOverlayService.startWithProjection(this, result.resultCode, result.data!!)
            toast("Overlay Tap-to-Scan aktif.")
        } else {
            toast("Izin tangkap layar dibatalkan.")
        }
    }

    private val importJsonLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            importJsonFromUri(uri, pendingJsonTargetFile)
        }
    }

    private val exportJsonLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            exportTemplateToUri(uri, pendingExportTargetFile)
        }
    }

    private val importZipLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            importIconZipFromUri(uri, pendingZipImportMode)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = AppPreferences(this)
        repo = JsonRepository(this)
        zipImporter = IconZipImporter(this)
        iconStore = LocalIconStore.getInstance(this)

        setupCard1PermissionsAndModes()
        setupCard2JsonData()
        setupCard3IconPack()
        setupCard4OcrSettings()
    }

    override fun onResume() {
        super.onResume()
        updatePermissionStatus()
        updateJsonStatus()
        updateIconStats()
    }

    private fun setupCard1PermissionsAndModes() {
        binding.btnGrantOverlay.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                overlaySettingsLauncher.launch(intent)
            } else {
                toast("Izin Overlay sudah aktif.")
            }
        }

        binding.btnGrantNotif.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                toast("Notifikasi sudah aktif di versi Android ini.")
            }
        }

        binding.btnStartManual.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                toast("Berikan izin Overlay terlebih dahulu.")
                return@setOnClickListener
            }
            FloatingOverlayService.startManual(this)
            toast("Overlay Manual Only aktif.")
        }

        binding.btnStartScan.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                toast("Berikan izin Overlay terlebih dahulu.")
                return@setOnClickListener
            }
            // Always request a fresh MediaProjection consent per session (Android 14/15/16)
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            mediaProjectionLauncher.launch(mpm.createScreenCaptureIntent())
        }
    }

    private fun setupCard2JsonData() {
        val jsonChoices = arrayOf(
            "encounters.json (Encounter Radar)",
            "rules.json (Save Data Rules)",
            "decks.json (Deck Notes)"
        )
        val fileNames = arrayOf(
            JsonRepository.FILE_ENCOUNTERS,
            JsonRepository.FILE_RULES,
            JsonRepository.FILE_DECKS
        )

        binding.btnImportJson.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Pilih file target JSON")
                .setItems(jsonChoices) { _, which ->
                    pendingJsonTargetFile = fileNames[which]
                    importJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                }
                .show()
        }

        binding.btnExportTemplate.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Export Template JSON")
                .setItems(jsonChoices) { _, which ->
                    pendingExportTargetFile = fileNames[which]
                    exportJsonLauncher.launch(pendingExportTargetFile)
                }
                .show()
        }

        binding.btnResetJson.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Reset Data JSON")
                .setMessage("Hapus semua file override di filesDir dan kembali ke seed default APK?")
                .setPositiveButton("Reset") { _, _ ->
                    repo.resetAllOverrides()
                    FloatingOverlayService.refreshData(this)
                    updateJsonStatus()
                    toast("Data JSON dikembalikan ke seed default.")
                }
                .setNegativeButton("Batal", null)
                .show()
        }
    }

    private fun setupCard3IconPack() {
        binding.switchShowIcons.isChecked = prefs.showIconsInOverlay
        binding.switchShowIcons.setOnCheckedChangeListener { _, isChecked ->
            prefs.showIconsInOverlay = isChecked
            FloatingOverlayService.refreshData(this)
        }

        binding.btnImportZipIcons.setOnClickListener {
            val modes = arrayOf("Replace (Ganti pack lama)", "Merge (Gabung dengan pack lama)")
            AlertDialog.Builder(this)
                .setTitle("Mode Import ZIP Ikon")
                .setItems(modes) { _, which ->
                    pendingZipImportMode = if (which == 0) IconImportMode.REPLACE else IconImportMode.MERGE
                    importZipLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
                }
                .show()
        }

        binding.btnDeleteIcons.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Hapus Pack Ikon Lokal")
                .setMessage("Hapus seluruh ikon di filesDir/icons/? Overlay akan menggunakan badge monogram.")
                .setPositiveButton("Hapus") { _, _ ->
                    zipImporter.deleteIconPack()
                    FloatingOverlayService.refreshData(this)
                    updateIconStats()
                    toast("Pack ikon lokal dihapus.")
                }
                .setNegativeButton("Batal", null)
                .show()
        }
    }

    private fun setupCard4OcrSettings() {
        when (prefs.ocrCropMode) {
            OcrCropMode.FULL -> binding.rbCropFull.isChecked = true
            OcrCropMode.CENTER_60 -> binding.rbCropCenter60.isChecked = true
            OcrCropMode.TOP_45 -> binding.rbCropTop45.isChecked = true
        }

        binding.rgOcrCrop.setOnCheckedChangeListener { _, checkedId ->
            val mode = when (checkedId) {
                R.id.rbCropFull -> OcrCropMode.FULL
                R.id.rbCropTop45 -> OcrCropMode.TOP_45
                else -> OcrCropMode.CENTER_60
            }
            prefs.ocrCropMode = mode
        }
    }

    private fun updatePermissionStatus() {
        val overlayOk = Settings.canDrawOverlays(this)
        binding.tvOverlayPermStatus.text = if (overlayOk) "✓ Overlay: Diizinkan" else "✕ Overlay: Belum diizinkan"
        binding.tvOverlayPermStatus.setTextColor(
            ContextCompat.getColor(this, if (overlayOk) R.color.status_ok else R.color.status_warn)
        )

        val notifOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        binding.tvNotifPermStatus.text = if (notifOk) "✓ Notifikasi: Diizinkan" else "✕ Notifikasi: Belum diizinkan"
        binding.tvNotifPermStatus.setTextColor(
            ContextCompat.getColor(this, if (notifOk) R.color.status_ok else R.color.status_warn)
        )
    }

    private fun updateJsonStatus() {
        val rules = repo.loadRules()
        val encounters = repo.loadEncounters()
        val decks = repo.loadDecks()

        val srcRules = if (repo.hasOverride(JsonRepository.FILE_RULES)) "override" else "seed"
        val srcEnc = if (repo.hasOverride(JsonRepository.FILE_ENCOUNTERS)) "override" else "seed"
        val srcDecks = if (repo.hasOverride(JsonRepository.FILE_DECKS)) "override" else "seed"

        binding.tvJsonStatus.text = buildString {
            appendLine("• encounters.json: ${encounters.size} entri ($srcEnc)")
            appendLine("• decks.json: ${decks.size} catatan ($srcDecks)")
            append("• rules.json: ${rules.version} ($srcRules)")
        }
    }

    private fun updateIconStats() {
        val stats = iconStore.getPackStats()
        val sizeStr = String.format(Locale.US, "%.2f", stats.totalSizeMb)
        binding.tvIconStats.text =
            "Combatant: ${stats.combatantsCount} • Equipment: ${stats.equipmentCount} • Cards: ${stats.cardsCount} ($sizeStr MB)"
    }

    private fun importJsonFromUri(uri: Uri, targetFile: String) {
        bgExecutor.execute {
            val result = runCatching {
                val raw = contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() }
                    ?: error("Tidak bisa membaca file.")
                repo.saveOverride(targetFile, raw).getOrThrow()
            }
            runOnUiThread {
                if (result.isSuccess) {
                    FloatingOverlayService.refreshData(this)
                    updateJsonStatus()
                    toast("Berhasil impor $targetFile")
                } else {
                    toast("Gagal impor $targetFile: ${result.exceptionOrNull()?.message}")
                }
            }
        }
    }

    private fun exportTemplateToUri(uri: Uri, templateFile: String) {
        bgExecutor.execute {
            val result = runCatching {
                val content = repo.exportTemplateJson(templateFile)
                contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(content.toByteArray(Charsets.UTF_8))
                } ?: error("Tidak bisa menulis file.")
            }
            runOnUiThread {
                if (result.isSuccess) {
                    toast("Template $templateFile berhasil diexport.")
                } else {
                    toast("Gagal export: ${result.exceptionOrNull()?.message}")
                }
            }
        }
    }

    private fun importIconZipFromUri(uri: Uri, mode: IconImportMode) {
        toast("Mengimpor pack ikon...")
        bgExecutor.execute {
            val summary = runCatching {
                zipImporter.importFromUri(uri, mode)
            }.getOrElse { e ->
                runOnUiThread { toast("Gagal impor ZIP: ${e.message}") }
                return@execute
            }

            runOnUiThread {
                FloatingOverlayService.refreshData(this)
                updateIconStats()
                val msg = buildString {
                    append("Impor selesai: ")
                    append("${summary.combatantsImported} combatant, ")
                    append("${summary.equipmentImported} equipment, ")
                    append("${summary.cardsImported} card ")
                    append("(skip: ${summary.skippedCount})")
                    if (summary.abortedReason != null) {
                        append("\nCatatan: ${summary.abortedReason}")
                    }
                }
                AlertDialog.Builder(this)
                    .setTitle("Ringkasan Import Ikon")
                    .setMessage(msg)
                    .setPositiveButton("OK", null)
                    .show()
            }
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        super.onDestroy()
        bgExecutor.shutdown()
    }
}
