package com.worktools.emptylog

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.File
import java.io.FileOutputStream

/** The signature shown in the app, on QR codes and in reports. */
const val SIGNATURE = "By: Operator85"

/** Where the newest app version can always be downloaded (for colleagues to scan and install). */
const val APP_DOWNLOAD_URL = "https://github.com/nxunit85/EtosOP85/releases/latest/download/EmptyLog.apk"

private const val MAX_QR_CHARS = 1000

/** Encodes [text] as a QR code (minimal size, 2-module quiet zone). Null if empty or too long. */
fun qrMatrix(text: String): BitMatrix? {
    if (text.isBlank() || text.length > MAX_QR_CHARS) return null
    return try {
        QRCodeWriter().encode(
            text,
            BarcodeFormat.QR_CODE,
            0,
            0,
            mapOf(
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                EncodeHintType.CHARACTER_SET to "UTF-8",
                EncodeHintType.MARGIN to 2,
            ),
        )
    } catch (e: Exception) {
        null
    }
}

/** Draws the QR modules, black on white, square. */
@Composable
private fun QrImage(matrix: BitMatrix, modifier: Modifier = Modifier) {
    Canvas(modifier.aspectRatio(1f).background(Color.White)) {
        val cell = size.width / matrix.width
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                if (matrix.get(x, y)) {
                    // +0.5px overlap so no hairline gaps appear between modules
                    drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
                }
            }
        }
    }
}

/** PNG with the QR code, its text and the signature underneath, then the share menu. */
private fun shareQr(ctx: Context, text: String, matrix: BitMatrix) {
    try {
        val side = 1080
        val labelH = 230
        val bmp = Bitmap.createBitmap(side, side + labelH, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        c.drawColor(android.graphics.Color.WHITE)
        val cell = side.toFloat() / matrix.width
        val p = Paint().apply { color = android.graphics.Color.BLACK; style = Paint.Style.FILL }
        for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
            if (matrix.get(x, y)) c.drawRect(x * cell, y * cell, (x + 1) * cell + 0.5f, (y + 1) * cell + 0.5f, p)
        }
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.BLACK
            textSize = 40f
            textAlign = Paint.Align.CENTER
        }
        val label = if (text.length > 48) text.take(46) + "…" else text
        c.drawText(label, side / 2f, side + 70f, tp)
        tp.apply { textSize = 34f; typeface = Typeface.DEFAULT_BOLD; color = 0xFF5F6368.toInt() }
        c.drawText(SIGNATURE, side / 2f, side + 150f, tp)

        val dir = File(ctx.cacheDir, "qr").apply { mkdirs() }
        val file = File(dir, "EmptyLog-QR.png")
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = android.content.ClipData.newRawUri("qr", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, "Share QR code"))
    } catch (e: Exception) {
        Toast.makeText(ctx, t("Couldn't share: {0}", e.message), Toast.LENGTH_LONG).show()
    }
}

private enum class QrMode(private val labelEn: String) {
    LOCATION("Location"), TEXT("Text / link");

    val label: String get() = t(labelEn)
}

/** Text that the SEALZONE button puts in the QR code. */
const val SEALZONE = "SEALZONE"

@Composable
internal fun QrScreen(logoSpace: Float, recentLocations: List<String>, onBack: () -> Unit) {
    val context = LocalContext.current
    var mode by rememberSaveable { mutableStateOf(QrMode.LOCATION) }
    var location by rememberSaveable { mutableStateOf("") }   // stored as text so it survives rotation
    var text by rememberSaveable { mutableStateOf("") }
    var fullScreen by remember { mutableStateOf(false) }
    val parts = parseLocation(location)

    val content = when (mode) {
        QrMode.LOCATION -> location.takeIf { isValidLocation(it) } ?: ""
        QrMode.TEXT -> text.trim()
    }
    val matrix = remember(content) { qrMatrix(content) }

    fun showText(t: String) {
        mode = QrMode.TEXT
        text = t
        fullScreen = true
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(logoSpace.dp))
        ScreenHeader(t("QR code"), onBack)
        Spacer(Modifier.height(8.dp))

        // ---- quick codes: one tap -> full screen, ready to scan
        PanelCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(t("Quick codes"), fontWeight = FontWeight.Bold)
                Text(t("Tap to show it full screen, ready to scan"), style = MaterialTheme.typography.bodySmall, color = Muted)
                Spacer(Modifier.height(8.dp))
                IndustrialButton(
                    onClick = { showText(SEALZONE) },
                    modifier = Modifier.fillMaxWidth().height(72.dp),
                    base = Gunmetal,
                    contentColor = HazardYellow,
                    hazard = true,
                    depth = 6.dp,
                ) { IndustrialLabel(t("Sealzone"), fontSize = 26.sp) }
                Spacer(Modifier.height(8.dp))
                IndustrialButton(
                    onClick = { showText(APP_DOWNLOAD_URL) },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    base = EtosBlue,
                    contentColor = Color.White,
                    rivets = false,
                    depth = 4.dp,
                ) { IndustrialLabel(t("App download link"), fontSize = 14.sp) }
                if (recentLocations.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(t("Recent locations"), style = MaterialTheme.typography.bodySmall, color = Muted)
                    Spacer(Modifier.height(4.dp))
                    recentLocations.chunked(3).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { loc ->
                                IndustrialButton(
                                    onClick = {
                                        mode = QrMode.LOCATION
                                        location = loc
                                        fullScreen = true
                                    },
                                    modifier = Modifier.weight(1f).height(46.dp),
                                    base = Steel,
                                    contentColor = Ink,
                                    rivets = false,
                                    depth = 4.dp,
                                ) { IndustrialLabel(loc, fontSize = 12.sp, shadowColor = Color.White) }
                            }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))

        // ---- build your own: location or free text
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QrMode.values().forEach { m ->
                val selected = m == mode
                IndustrialButton(
                    onClick = { mode = m },
                    modifier = Modifier.weight(1f).height(50.dp),
                    base = if (selected) EtosBlue else Steel,
                    contentColor = if (selected) Color.White else Ink,
                    rivets = false,
                    depth = if (selected) 2.dp else 4.dp,
                ) { IndustrialLabel(m.label, fontSize = 14.sp, shadowColor = if (selected) Color.Black else Color.White) }
            }
        }
        Spacer(Modifier.height(8.dp))
        PanelCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                when (mode) {
                    QrMode.LOCATION -> LocationInput(parts = parts, autoFocus = false, onChange = { location = it.asString() })
                    QrMode.TEXT -> {
                        OutlinedTextField(
                            value = text,
                            onValueChange = { text = it.take(MAX_QR_CHARS) },
                            label = { Text(t("Text or link")) },
                            minLines = 2,
                            maxLines = 5,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        IndustrialButton(
                            onClick = { text = "" },
                            modifier = Modifier.fillMaxWidth().height(46.dp),
                            rivets = false,
                            depth = 4.dp,
                        ) { IndustrialLabel(t("Clear"), fontSize = 14.sp) }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))

        // ---- the code
        PanelCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                when {
                    content.isEmpty() && mode == QrMode.LOCATION ->
                        Text(t("Enter aisle, position and slot (+ number) to make a location code."), color = Muted, textAlign = TextAlign.Center)
                    content.isEmpty() -> Text(t("Type something above to make a QR code."), color = Muted)
                    matrix == null -> Text(t("Too long for a QR code."), color = StopRed)
                    else -> {
                        Text(content, fontWeight = FontWeight.Bold, fontSize = if (content.length <= 16) 26.sp else 14.sp,
                            textAlign = TextAlign.Center, maxLines = 3)
                        Spacer(Modifier.height(8.dp))
                        QrImage(matrix, Modifier.fillMaxWidth().clickable { fullScreen = true })
                        Spacer(Modifier.height(6.dp))
                        Text(SIGNATURE, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Muted)
                        Spacer(Modifier.height(12.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            IndustrialButton(
                                onClick = { fullScreen = true },
                                modifier = Modifier.weight(1f).height(54.dp),
                            ) { IndustrialLabel(t("Full screen"), fontSize = 14.sp) }
                            IndustrialButton(
                                onClick = { shareQr(context, content, matrix) },
                                modifier = Modifier.weight(1f).height(54.dp),
                                base = EtosBlue,
                                contentColor = Color.White,
                            ) { IndustrialLabel(t("Share"), fontSize = 14.sp) }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }

    // Big, plain white version for scanning from another phone. Tap or Back to close.
    if (fullScreen && matrix != null) {
        BackHandler { fullScreen = false }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.White)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { fullScreen = false },
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(16.dp)) {
                Text(
                    content,
                    color = Color.Black,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (content.length <= 16) 40.sp else 16.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                )
                Spacer(Modifier.height(12.dp))
                QrImage(matrix, Modifier.fillMaxWidth())
                Spacer(Modifier.height(12.dp))
                Text(SIGNATURE, fontWeight = FontWeight.Bold, color = Color.Gray, fontSize = 13.sp)
                Text(t("Tap to close"), color = Color.Gray, fontSize = 12.sp, modifier = Modifier.padding(top = 16.dp))
            }
        }
    }
}
