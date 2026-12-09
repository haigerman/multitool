package me.winterkind.multitool.qr

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.winterkind.multitool.ui.LAutoText
import me.winterkind.multitool.ui.LText
import me.winterkind.multitool.ui.Lcars
import me.winterkind.multitool.ui.LcarsPill
import me.winterkind.multitool.ui.LcarsSectionHeader
import me.winterkind.multitool.ui.LcarsSegmentSelector
import me.winterkind.multitool.ui.lcarsText

private val EXPORT_SIZES = listOf(512, 1024, 2048, 4096)

/** Palette for the colour picker: the web app presets plus a few more. */
private val PALETTE = listOf(
    0xFF000000, 0xFF111111, 0xFF1C1F2E, 0xFF374151, 0xFF6B7280, 0xFFFFFFFF,
    0xFF4338CA, 0xFF1D4ED8, 0xFF0E7490, 0xFF0F5E66, 0xFF166534, 0xFF15803D,
    0xFF881337, 0xFFBE185D, 0xFFB91C1C, 0xFFC2410C, 0xFFB45309, 0xFF7C3AED,
    0xFFF0FDF4, 0xFFFFF1F2, 0xFFFFF7ED, 0xFFFFFBEB, 0xFFEFF6FF, 0xFFF5F3FF,
).map { it.toInt() }

@Composable
fun QrScreen(vm: QrViewModel, state: QrUiState) {
    val context = LocalContext.current
    val pickLogo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        uri?.let(vm::setLogo)
    }
    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(state.settings.exportFormat.mime)) { uri: Uri? ->
        uri?.let(vm::saveTo)
    }
    QrScreen(
        state,
        onUpdate = vm::update,
        onShare = {
            vm.prepareShare { uri, mime ->
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = mime
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(send, "QR-Code teilen").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            }
        },
        onSave = { if (Build.VERSION.SDK_INT >= 29) vm.saveToDevice() else saveAs.launch(vm.suggestedFileName()) },
        onSaveAs = { saveAs.launch(vm.suggestedFileName()) },
        onPickLogo = { pickLogo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        onRemoveLogo = vm::removeLogo,
        onReset = vm::reset,
        onMessageShown = vm::clearMessage,
    )
}

@Composable
fun QrScreen(
    state: QrUiState,
    onUpdate: ((QrSettings) -> QrSettings) -> Unit,
    onShare: () -> Unit,
    onSave: () -> Unit,
    onSaveAs: () -> Unit,
    onPickLogo: () -> Unit,
    onRemoveLogo: () -> Unit,
    onReset: () -> Unit,
    onMessageShown: () -> Unit = {},
) {
    val s = state.settings
    val hasData = state.encoded.value.isNotEmpty()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LcarsSectionHeader("QR-Code · Generator", Lcars.Orange)

        // ── Input ───────────────────────────────────────────────────────
        LcarsTextField(
            s.data, { v -> onUpdate { it.copy(data = v) } },
            placeholder = "https://www.beispiel.de", minHeight = 76,
        )
        Row {
            LAutoText(
                state.encoded.note.ifEmpty { "Links, Text, Telefonnummern, E-Mail-Adressen …" },
                Modifier.weight(1f), maxSize = 12.sp, color = if (state.encoded.note.isEmpty()) Lcars.Violet else Lcars.Sky,
            )
            if (s.data.isNotEmpty()) LText("${s.data.length} Zeichen", size = 12.sp, color = Lcars.Violet)
        }

        // ── Preview ─────────────────────────────────────────────────────
        Preview(state)
        ScanBar(state)

        // ── Export ──────────────────────────────────────────────────────
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LcarsPill("Teilen", Lcars.Peach, Modifier.weight(1f), enabled = hasData && !state.busy, height = 50.dp, onClick = onShare)
            LcarsPill("Speichern", Lcars.Sky, Modifier.weight(1f), enabled = hasData && !state.busy, height = 50.dp, onClick = onSave)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LcarsSegmentSelector(
                ExportFormat.entries.map { it to it.label }, s.exportFormat,
                { f -> onUpdate { it.copy(exportFormat = f) } }, Modifier.weight(1.3f),
            )
            LcarsPill(
                "${s.exportSize} px", Lcars.Violet, Modifier.weight(1f), height = 38.dp,
            ) { onUpdate { it.copy(exportSize = EXPORT_SIZES[(EXPORT_SIZES.indexOf(it.exportSize) + 1) % EXPORT_SIZES.size]) } }
        }
        LcarsPill("Speichern unter …", Lcars.Periwinkle, Modifier.fillMaxWidth(), enabled = hasData && !state.busy, height = 38.dp, onClick = onSaveAs)
        state.message?.let {
            LAutoText(it, Modifier.fillMaxWidth(), maxSize = 14.sp, color = Lcars.Green)
            LaunchedEffect(it) { kotlinx.coroutines.delay(5000); onMessageShown() }
        }
        LText(
            "Teilen öffnet die Android-Auswahl: WhatsApp, Signal, E-Mail, OpenCloud und alle anderen Apps, die Bilder annehmen.",
            size = 12.sp, color = Lcars.Violet,
        )

        // ── Pattern ─────────────────────────────────────────────────────
        LcarsSectionHeader("Muster", Lcars.Lilac)
        TileGrid(DotStyle.entries, { it.label }, s.dots, { d -> onUpdate { it.copy(dots = d) } }) { d ->
            QrSettings(dots = d, cornerSquare = CornerSquareStyle.SQUARE, cornerDot = CornerDotStyle.SQUARE, margin = 0) to false
        }

        // ── Corners ─────────────────────────────────────────────────────
        LcarsSectionHeader("Ecken", Lcars.Sky)
        LText("Rahmen", size = 14.sp, color = Lcars.Periwinkle)
        TileGrid(CornerSquareStyle.entries, { it.label }, s.cornerSquare, { c -> onUpdate { it.copy(cornerSquare = c) } }) { c ->
            QrSettings(dots = DotStyle.SQUARE, cornerSquare = c, cornerDot = CornerDotStyle.DOT, cornerColorOn = true, margin = 0) to true
        }
        LText("Mitte", size = 14.sp, color = Lcars.Periwinkle)
        TileGrid(CornerDotStyle.entries, { it.label }, s.cornerDot, { c -> onUpdate { it.copy(cornerDot = c) } }) { c ->
            QrSettings(dots = DotStyle.SQUARE, cornerSquare = CornerSquareStyle.EXTRA_ROUNDED, cornerDot = c, cornerColorOn = true, margin = 0) to true
        }

        // ── Colours ─────────────────────────────────────────────────────
        LcarsSectionHeader("Farben", Lcars.Peach)
        PresetChips { p -> onUpdate { it.applyPreset(p) } }
        ColorField("Code", s.fg) { c -> onUpdate { it.copy(fg = c) } }
        ColorField("Hintergrund", s.bg) { c -> onUpdate { it.copy(bg = c, transparent = false) } }
        LcarsToggle("Farbverlauf", s.gradient) { onUpdate { it.copy(gradient = !it.gradient) } }
        AnimatedVisibility(s.gradient) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(start = 16.dp)) {
                ColorField("Zweite Farbe", s.fg2) { c -> onUpdate { it.copy(fg2 = c) } }
                LcarsSegmentSelector(
                    GradientType.entries.map { it to if (it == GradientType.LINEAR) "Linear" else "Kreis" },
                    s.gradientType, { g -> onUpdate { it.copy(gradientType = g) } }, Modifier.fillMaxWidth(),
                )
            }
        }
        LcarsToggle("Eigene Farbe für die Ecken", s.cornerColorOn) { onUpdate { it.copy(cornerColorOn = !it.cornerColorOn) } }
        AnimatedVisibility(s.cornerColorOn) {
            Column(Modifier.padding(start = 16.dp)) {
                ColorField("Eckfarbe", s.cornerColor) { c -> onUpdate { it.copy(cornerColor = c) } }
            }
        }
        LcarsToggle("Transparenter Hintergrund (PNG, SVG)", s.transparent) { onUpdate { it.copy(transparent = !it.transparent) } }
        QrColors.warning(s)?.let { LText(it, size = 13.sp, color = Lcars.Gold) }

        // ── Logo ────────────────────────────────────────────────────────
        LcarsSectionHeader("Logo oder Bild", Lcars.Gold)
        if (state.logo == null) {
            LcarsPill("Bild auswählen", Lcars.Gold, Modifier.fillMaxWidth(), height = 46.dp, onClick = onPickLogo)
            LText("Mit Logo wird automatisch die höchste Fehlerkorrektur gewählt.", size = 12.sp, color = Lcars.Violet)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    state.logo.asImageBitmap(), "Logo",
                    Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(Color.White).padding(4.dp),
                    contentScale = ContentScale.Fit,
                )
                Spacer(Modifier.width(8.dp))
                LcarsPill("Ändern", Lcars.Gold, Modifier.weight(1f), height = 40.dp, onClick = onPickLogo)
                Spacer(Modifier.width(6.dp))
                LcarsPill("Entfernen", Lcars.Red, Modifier.weight(1f), height = 40.dp, onClick = onRemoveLogo)
            }
            LcarsSlider("Größe", "${(s.logoSize * 100).toInt()} %", s.logoSize, 0.1f..0.5f, 39) { v -> onUpdate { it.copy(logoSize = v) } }
            LcarsSlider("Abstand zum Muster", "${s.logoMargin} px", s.logoMargin.toFloat(), 0f..20f, 19) { v -> onUpdate { it.copy(logoMargin = v.toInt()) } }
            LcarsToggle("Punkte hinter dem Logo ausblenden", s.hideDots) { onUpdate { it.copy(hideDots = !it.hideDots) } }
        }

        // ── Options ─────────────────────────────────────────────────────
        LcarsSectionHeader("Form & Optionen", Lcars.Periwinkle)
        LText("Form", size = 14.sp, color = Lcars.Periwinkle)
        LcarsSegmentSelector(QrShape.entries.map { it to it.label }, s.shape, { sh -> onUpdate { it.copy(shape = sh) } }, Modifier.fillMaxWidth())
        LText("Fehlerkorrektur", size = 14.sp, color = Lcars.Periwinkle)
        LcarsSegmentSelector(
            Ecl.entries.map { it to if (it == Ecl.AUTO) "Auto" else it.name }, s.ecl,
            { e -> onUpdate { it.copy(ecl = e) } }, Modifier.fillMaxWidth(),
        )
        LText(s.ecl.label + if (s.ecl == Ecl.AUTO) " (${s.effectiveEcl().label})" else "", size = 12.sp, color = Lcars.Violet)
        LcarsSlider("Rand", "${s.margin} %", s.margin.toFloat(), 0f..15f, 14) { v -> onUpdate { it.copy(margin = v.toInt()) } }
        if (s.shape == QrShape.SQUARE) {
            LcarsSlider("Hintergrund abrunden", "${(s.round * 100).toInt()} %", s.round, 0f..0.5f, 9) { v -> onUpdate { it.copy(round = v) } }
        }
        LcarsPill("Alles zurücksetzen", Lcars.Violet, Modifier.fillMaxWidth(), height = 40.dp, onClick = onReset)
        Spacer(Modifier.height(16.dp))
    }
}

// ═══ Components ═════════════════════════════════════════════════════════

@Composable
private fun Preview(state: QrUiState) {
    Box(
        Modifier.fillMaxWidth().aspectRatio(1f)
            .clip(RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp, topEnd = 6.dp, bottomEnd = 6.dp))
            .background(Color(0xFF1A1424))
            .border(3.dp, Lcars.Orange, RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp, topEnd = 6.dp, bottomEnd = 6.dp))
            .padding(12.dp),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = state.preview
        if (bmp == null) {
            LText(state.error ?: "Text oder Adresse eingeben", size = 16.sp, color = if (state.error != null) Lcars.Mars else Lcars.Violet)
        } else {
            if (state.settings.transparent) Checkerboard(Modifier.fillMaxSize())
            Image(bmp.asImageBitmap(), "QR-Code-Vorschau", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
    }
}

@Composable
private fun Checkerboard(modifier: Modifier) {
    Canvas(modifier) {
        val n = 16
        val c = size.width / n
        for (i in 0 until n) for (j in 0 until n) {
            drawRect(if ((i + j) % 2 == 0) Color(0xFFDDDDDD) else Color.White, Offset(i * c, j * c), Size(c, c))
        }
    }
}

@Composable
private fun ScanBar(state: QrUiState) {
    val (text, color) = when (state.scan) {
        ScanState.IDLE -> "Noch kein Inhalt" to Lcars.Violet
        ScanState.BUSY -> "Lesbarkeit wird geprüft …" to Lcars.Gold
        ScanState.OK -> "Lesbar – der Code wurde erfolgreich getestet" to Lcars.Green
        ScanState.BAD -> (state.error ?: "Nicht sicher lesbar – Kontrast erhöhen, Logo verkleinern oder ein schlichteres Muster wählen") to Lcars.Mars
    }
    Row(Modifier.fillMaxWidth().height(34.dp)) {
        Box(Modifier.width(18.dp).fillMaxHeight().clip(RoundedCornerShape(topStartPercent = 50, bottomStartPercent = 50)).background(color))
        Spacer(Modifier.width(4.dp))
        Box(Modifier.weight(1f).fillMaxHeight().background(color.copy(alpha = 0.18f)).padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
            LAutoText(text, Modifier.fillMaxWidth(), maxSize = 14.sp, minSize = 9.sp, color = color, weight = FontWeight.Bold)
        }
    }
}

@Composable
fun LcarsTextField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    minHeight: Int = 48,
    singleLine: Boolean = false,
    keyboard: KeyboardType = KeyboardType.Text,
) {
    Row(Modifier.fillMaxWidth().height(minHeight.dp)) {
        Box(Modifier.width(14.dp).fillMaxHeight().clip(RoundedCornerShape(topStartPercent = 50, bottomStartPercent = 50)).background(Lcars.Orange))
        Spacer(Modifier.width(4.dp))
        Box(Modifier.weight(1f).fillMaxHeight().background(Color(0xFF1A1424)).padding(horizontal = 12.dp, vertical = 8.dp)) {
            if (value.isEmpty()) LText(placeholder, size = 17.sp, color = Lcars.Violet)
            BasicTextField(
                value = value, onValueChange = onChange, singleLine = singleLine,
                textStyle = lcarsText(17.sp, Lcars.Tan).copy(letterSpacing = 0.sp),
                cursorBrush = SolidColor(Lcars.Orange),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false,
                    keyboardType = keyboard, imeAction = if (singleLine) ImeAction.Done else ImeAction.Default,
                ),
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** Grid of style tiles with a real mini QR code rendered in that style. */
@Composable
private fun <T> TileGrid(
    items: List<T>,
    label: (T) -> String,
    selected: T,
    onSelect: (T) -> Unit,
    sample: (T) -> Pair<QrSettings, Boolean>,
) {
    val perRow = 3
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items.chunked(perRow).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { item ->
                    val isSel = item == selected
                    val thumb = remember(item) {
                        val (cfg, cornerCrop) = sample(item)
                        runCatching { thumbnail(cfg, cornerCrop) }.getOrNull()
                    }
                    Column(
                        Modifier.weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isSel) Lcars.Orange else Color(0xFF221A2C))
                            .clickable { onSelect(item) }
                            .padding(5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(6.dp)).background(Color.White).padding(4.dp)) {
                            thumb?.let { Image(it.asImageBitmap(), label(item), Modifier.fillMaxSize()) }
                        }
                        Spacer(Modifier.height(3.dp))
                        LAutoText(label(item), Modifier.fillMaxWidth(), maxSize = 12.sp, minSize = 8.sp,
                            color = if (isSel) Lcars.Black else Lcars.Tan, weight = FontWeight.Bold)
                    }
                }
                repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Mini code ("QR-Code", version 1); corner tiles show only the top-left finder pattern. */
private fun thumbnail(cfg: QrSettings, cornerCrop: Boolean): Bitmap {
    val s = cfg.copy(fg = 0xFF1C1F2E.toInt(), cornerColor = 0xFF4338CA.toInt(), bg = 0xFFFFFFFF.toInt())
    val m = QrMatrix.encode("QR-Code", Ecl.L, version = 1)
    val size = 210
    val scene = QrRenderer.scene(m, s, size, null)
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    QrRenderer.draw(android.graphics.Canvas(bmp), scene, null)
    return if (cornerCrop) Bitmap.createBitmap(bmp, 0, 0, size * 9 / 21, size * 9 / 21) else bmp
}

@Composable
private fun PresetChips(onPick: (ColorPreset) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        COLOR_PRESETS.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { p ->
                    Row(
                        Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(50)).background(Color(0xFF221A2C))
                            .clickable { onPick(p) }.padding(start = 4.dp, end = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Canvas(Modifier.size(28.dp)) {
                            drawCircle(Color(p.bg))
                            val r = size.minDimension / 2
                            if (p.fg2 != null) {
                                drawArc(Color(p.fg), 90f, 180f, true, Offset(r * 0.3f, r * 0.3f), Size(r * 1.4f, r * 1.4f))
                                drawArc(Color(p.fg2), 270f, 180f, true, Offset(r * 0.3f, r * 0.3f), Size(r * 1.4f, r * 1.4f))
                            } else drawCircle(Color(p.fg), r * 0.7f)
                        }
                        Spacer(Modifier.width(6.dp))
                        LAutoText(p.name, Modifier.weight(1f), maxSize = 13.sp, minSize = 8.sp, color = Lcars.Tan)
                    }
                }
            }
        }
    }
}

/** Colour row: swatch + hex; tap opens a palette and a hex field. */
@Composable
private fun ColorField(label: String, color: Int, onPick: (Int) -> Unit) {
    var open by rememberSaveable(label) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(topStartPercent = 50, bottomStartPercent = 50))
                .background(Color(0xFF221A2C)).clickable { open = !open },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(56.dp).fillMaxHeight().background(Color(color)))
            Spacer(Modifier.width(10.dp))
            LText(label, size = 15.sp, color = Lcars.Periwinkle, modifier = Modifier.weight(1f))
            LText(QrColors.hex(color), size = 15.sp, color = Lcars.Tan, modifier = Modifier.padding(end = 12.dp))
        }
        AnimatedVisibility(open) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                PALETTE.chunked(6).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        row.forEach { c ->
                            Box(
                                Modifier.weight(1f).height(30.dp).clip(RoundedCornerShape(4.dp)).background(Color(c))
                                    .border(if (c == color) 3.dp else 1.dp, if (c == color) Lcars.Orange else Color(0x55FFFFFF), RoundedCornerShape(4.dp))
                                    .clickable { onPick(c); open = false }
                            )
                        }
                    }
                }
                var hex by remember(color) { mutableStateOf(QrColors.hex(color)) }
                LcarsTextField(hex, { v ->
                    hex = v.take(7)
                    QrColors.parseHex(hex)?.let(onPick)
                }, placeholder = "#1C1F2E", minHeight = 44, singleLine = true)
            }
        }
    }
}

@Composable
private fun LcarsToggle(label: String, checked: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(38.dp).clip(RoundedCornerShape(50)).background(Color(0xFF221A2C)).clickable(onClick = onToggle),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.width(54.dp).fillMaxHeight().clip(RoundedCornerShape(50))
                .background(if (checked) Lcars.Green else Lcars.Dim),
            contentAlignment = Alignment.Center,
        ) { LText(if (checked) "An" else "Aus", size = 14.sp, color = if (checked) Lcars.Black else Lcars.Violet, weight = FontWeight.Bold) }
        Spacer(Modifier.width(10.dp))
        LAutoText(label, Modifier.weight(1f).padding(end = 10.dp), maxSize = 15.sp, minSize = 9.sp, color = if (checked) Lcars.Tan else Lcars.Periwinkle)
    }
}

@Composable
private fun LcarsSlider(label: String, valueText: String, value: Float, range: ClosedFloatingPointRange<Float>, steps: Int, onChange: (Float) -> Unit) {
    Column {
        Row {
            LText(label, size = 14.sp, color = Lcars.Periwinkle, modifier = Modifier.weight(1f))
            LText(valueText, size = 14.sp, color = Lcars.Tan)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive), onValueChange = onChange, valueRange = range, steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = Lcars.Orange, activeTrackColor = Lcars.Orange, inactiveTrackColor = Lcars.Dim,
                activeTickColor = Lcars.Black.copy(alpha = 0.3f), inactiveTickColor = Lcars.Violet.copy(alpha = 0.3f),
            ),
        )
    }
}
