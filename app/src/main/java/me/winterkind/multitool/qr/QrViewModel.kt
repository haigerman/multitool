package me.winterkind.multitool.qr

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ScanState { IDLE, BUSY, OK, BAD }

data class QrUiState(
    val settings: QrSettings = QrSettings(),
    val preview: Bitmap? = null,
    val logo: Bitmap? = null,
    val scan: ScanState = ScanState.IDLE,
    val error: String? = null,
    val busy: Boolean = false,
    val message: String? = null,
) {
    val encoded: EncodedInput get() = QrInput.encode(settings.data)
}

class QrViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("qr_generator", Context.MODE_PRIVATE)
    private val logoFile = File(app.filesDir, "qr_logo.png")
    private val _state = MutableStateFlow(QrUiState(settings = load()))
    val state: StateFlow<QrUiState> = _state.asStateFlow()
    private var renderJob: Job? = null

    companion object {
        const val PREVIEW_SIZE = 720
        const val MAX_LOGO_EDGE = 1024
    }

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val logo = if (_state.value.settings.hasLogo && logoFile.exists()) BitmapFactory.decodeFile(logoFile.path) else null
            _state.update { it.copy(logo = logo, settings = it.settings.copy(hasLogo = logo != null)) }
            scheduleRender(0)
        }
    }

    fun update(transform: (QrSettings) -> QrSettings) {
        val s = transform(_state.value.settings)
        _state.update { it.copy(settings = s, message = null) }
        save(s)
        scheduleRender(120)
    }

    fun reset() {
        val data = _state.value.settings.data
        removeLogo()
        update { QrSettings(data = data) }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    // ── Rendering & readability test ─────────────────────────────────────

    private fun scheduleRender(delayMs: Long) {
        renderJob?.cancel()
        renderJob = viewModelScope.launch(Dispatchers.Default) {
            delay(delayMs)
            val st = _state.value
            val text = st.encoded.value
            if (text.isEmpty()) {
                _state.update { it.copy(preview = null, scan = ScanState.IDLE, error = null) }
                return@launch
            }
            val bmp = try {
                QrRenderer.bitmap(text, st.settings, PREVIEW_SIZE, st.logo)
            } catch (e: QrTooLongException) {
                _state.update {
                    it.copy(preview = null, scan = ScanState.BAD,
                        error = "Der Text ist zu lang für einen QR-Code. Bitte kürzen oder eine niedrigere Fehlerkorrektur wählen.")
                }
                return@launch
            } catch (e: Exception) {
                _state.update { it.copy(preview = null, scan = ScanState.BAD, error = "Der QR-Code konnte nicht erstellt werden.") }
                return@launch
            }
            _state.update { it.copy(preview = bmp, scan = ScanState.BUSY, error = null) }
            delay(250)
            val ok = runCatching { QrRenderer.isReadable(text, st.settings, st.logo) }.getOrDefault(false)
            _state.update { it.copy(scan = if (ok) ScanState.OK else ScanState.BAD) }
        }
    }

    // ── Logo ─────────────────────────────────────────────────────────────

    fun setLogo(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            val bmp = runCatching {
                val raw = if (Build.VERSION.SDK_INT >= 28) {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(app.contentResolver, uri)) { d, _, _ ->
                        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    }
                } else {
                    app.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it) }
                }
                val edge = maxOf(raw.width, raw.height)
                if (edge > MAX_LOGO_EDGE) {
                    val f = MAX_LOGO_EDGE.toFloat() / edge
                    Bitmap.createScaledBitmap(raw, (raw.width * f).toInt().coerceAtLeast(1), (raw.height * f).toInt().coerceAtLeast(1), true)
                } else raw
            }.getOrNull()
            if (bmp == null) {
                _state.update { it.copy(message = "Das Bild konnte nicht geladen werden.") }
                return@launch
            }
            logoFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            _state.update { it.copy(logo = bmp) }
            update { it.copy(hasLogo = true) }
        }
    }

    fun removeLogo() {
        logoFile.delete()
        _state.update { it.copy(logo = null) }
        update { it.copy(hasLogo = false) }
    }

    // ── Export ───────────────────────────────────────────────────────────

    private fun fileName(s: QrSettings): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.GERMAN).format(Date())
        return "qr-code-$stamp.${s.exportFormat.ext}"
    }

    private suspend fun exportBytes(): ByteArray? {
        val st = _state.value
        val text = st.encoded.value
        if (text.isEmpty()) return null
        return withContext(Dispatchers.Default) {
            runCatching { QrRenderer.export(text, st.settings, st.logo) }.getOrNull()
        }
    }

    /** Writes the export to the cache and returns a content:// URI for the share sheet. */
    fun prepareShare(onReady: (Uri, String) -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val bytes = exportBytes()
            val s = _state.value.settings
            if (bytes == null) {
                _state.update { it.copy(busy = false, message = "Export fehlgeschlagen") }
                return@launch
            }
            val app = getApplication<Application>()
            val uri = withContext(Dispatchers.IO) {
                val dir = File(app.cacheDir, "shared").apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() }
                val f = File(dir, fileName(s))
                f.writeBytes(bytes)
                FileProvider.getUriForFile(app, "${app.packageName}.files", f)
            }
            _state.update { it.copy(busy = false) }
            onReady(uri, s.exportFormat.mime)
        }
    }

    /** Saves to Pictures/Intrepid (PNG/JPG) or Download/Intrepid (SVG), Android 10+. */
    fun saveToDevice() {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val bytes = exportBytes()
            val s = _state.value.settings
            if (bytes == null || Build.VERSION.SDK_INT < 29) {
                _state.update { it.copy(busy = false, message = "Speichern fehlgeschlagen") }
                return@launch
            }
            val app = getApplication<Application>()
            val name = fileName(s)
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val svg = s.exportFormat == ExportFormat.SVG
                    val collection = if (svg) MediaStore.Downloads.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                        put(MediaStore.MediaColumns.MIME_TYPE, s.exportFormat.mime)
                        put(
                            MediaStore.MediaColumns.RELATIVE_PATH,
                            (if (svg) Environment.DIRECTORY_DOWNLOADS else Environment.DIRECTORY_PICTURES) + "/Intrepid",
                        )
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                    val uri = app.contentResolver.insert(collection, values)!!
                    app.contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
                    values.clear(); values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    app.contentResolver.update(uri, values, null, null)
                    if (svg) "Download/Intrepid" else "Bilder/Intrepid"
                }.getOrNull()
            }
            _state.update {
                it.copy(busy = false, message = ok?.let { dir -> "Gespeichert in $dir: $name" } ?: "Speichern fehlgeschlagen")
            }
        }
    }

    /** Writes the export into a document the user picked ("Speichern unter …"). */
    fun saveTo(uri: Uri) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val bytes = exportBytes()
            val ok = bytes != null && withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
                }.isSuccess
            }
            _state.update { it.copy(busy = false, message = if (ok) "Gespeichert" else "Speichern fehlgeschlagen") }
        }
    }

    fun suggestedFileName() = fileName(_state.value.settings)

    // ── Persistence ──────────────────────────────────────────────────────

    private fun save(s: QrSettings) {
        prefs.edit()
            .putString("data", s.data)
            .putString("dots", s.dots.name).putString("cornerSquare", s.cornerSquare.name).putString("cornerDot", s.cornerDot.name)
            .putInt("fg", s.fg).putInt("fg2", s.fg2).putInt("bg", s.bg)
            .putBoolean("gradient", s.gradient).putString("gradientType", s.gradientType.name)
            .putBoolean("cornerColorOn", s.cornerColorOn).putInt("cornerColor", s.cornerColor)
            .putBoolean("transparent", s.transparent)
            .putBoolean("hasLogo", s.hasLogo).putFloat("logoSize", s.logoSize).putInt("logoMargin", s.logoMargin)
            .putBoolean("hideDots", s.hideDots)
            .putString("shape", s.shape.name).putString("ecl", s.ecl.name)
            .putInt("margin", s.margin).putFloat("round", s.round)
            .putInt("exportSize", s.exportSize).putString("exportFormat", s.exportFormat.name)
            .apply()
    }

    private fun load(): QrSettings {
        val d = QrSettings()
        fun <E : Enum<E>> enumOf(key: String, def: E, values: Array<E>) =
            values.firstOrNull { it.name == prefs.getString(key, null) } ?: def
        return QrSettings(
            data = prefs.getString("data", d.data) ?: "",
            dots = enumOf("dots", d.dots, DotStyle.entries.toTypedArray()),
            cornerSquare = enumOf("cornerSquare", d.cornerSquare, CornerSquareStyle.entries.toTypedArray()),
            cornerDot = enumOf("cornerDot", d.cornerDot, CornerDotStyle.entries.toTypedArray()),
            fg = prefs.getInt("fg", d.fg), fg2 = prefs.getInt("fg2", d.fg2), bg = prefs.getInt("bg", d.bg),
            gradient = prefs.getBoolean("gradient", d.gradient),
            gradientType = enumOf("gradientType", d.gradientType, GradientType.entries.toTypedArray()),
            cornerColorOn = prefs.getBoolean("cornerColorOn", d.cornerColorOn),
            cornerColor = prefs.getInt("cornerColor", d.cornerColor),
            transparent = prefs.getBoolean("transparent", d.transparent),
            hasLogo = prefs.getBoolean("hasLogo", false),
            logoSize = prefs.getFloat("logoSize", d.logoSize),
            logoMargin = prefs.getInt("logoMargin", d.logoMargin),
            hideDots = prefs.getBoolean("hideDots", d.hideDots),
            shape = enumOf("shape", d.shape, QrShape.entries.toTypedArray()),
            ecl = enumOf("ecl", d.ecl, Ecl.entries.toTypedArray()),
            margin = prefs.getInt("margin", d.margin),
            round = prefs.getFloat("round", d.round),
            exportSize = prefs.getInt("exportSize", d.exportSize),
            exportFormat = enumOf("exportFormat", d.exportFormat, ExportFormat.entries.toTypedArray()),
        )
    }
}
