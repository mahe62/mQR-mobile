package id.pindai.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.Executors

class Hit(val raw: String, val format: String, val time: Long = System.currentTimeMillis(), val bitmap: Bitmap? = null)

fun fmtName(f: Int) = allFormats.firstOrNull { it.first == f }?.second ?: "Other"
val allFormats = listOf(Barcode.FORMAT_QR_CODE to "QR Code", Barcode.FORMAT_DATA_MATRIX to "Data Matrix", Barcode.FORMAT_AZTEC to "Aztec",
    Barcode.FORMAT_PDF417 to "PDF417", Barcode.FORMAT_EAN_8 to "EAN-8", Barcode.FORMAT_EAN_13 to "EAN-13", Barcode.FORMAT_UPC_A to "UPC-A",
    Barcode.FORMAT_UPC_E to "UPC-E", Barcode.FORMAT_CODE_39 to "Code 39", Barcode.FORMAT_CODE_93 to "Code 93", Barcode.FORMAT_CODE_128 to "Code 128",
    Barcode.FORMAT_ITF to "ITF", Barcode.FORMAT_CODABAR to "Codabar")

private fun Barcode.decodedText(): String? = rawValue ?: rawBytes?.let { String(it, Charsets.UTF_8) }?.takeIf { it.isNotEmpty() }

private fun decodeWithZxing(bmp: Bitmap): List<Pair<String, String>> = runCatching {
    val maxDim = 1600
    val scale = maxOf(bmp.width, bmp.height).let { if (it > maxDim) maxDim.toFloat() / it else 1f }
    val b = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true) else bmp
    val w = b.width; val h = b.height
    val pixels = IntArray(w * h); b.getPixels(pixels, 0, w, 0, 0, w, h)
    val src = RGBLuminanceSource(w, h, pixels)
    val hints = mapOf(DecodeHintType.TRY_HARDER to true, DecodeHintType.ALSO_INVERTED to true)
    val reader = MultiFormatReader().apply { setHints(hints) }
    val res = runCatching { reader.decodeWithState(BinaryBitmap(HybridBinarizer(src))) }.getOrNull()
        ?: runCatching { reader.reset(); reader.setHints(hints); reader.decodeWithState(BinaryBitmap(GlobalHistogramBinarizer(src))) }.getOrNull()
    res?.text?.takeIf { it.isNotEmpty() }?.let {
        val fmt = if (res.barcodeFormat == com.google.zxing.BarcodeFormat.QR_CODE) "QR Code" else res.barcodeFormat.name
        listOf(it to fmt)
    } ?: emptyList()
}.getOrDefault(emptyList())

fun decodeImage(ctx: Context, uri: Uri, cb: (List<Pair<String, String>>, Bitmap?) -> Unit) {
    runCatching {
        val bmp = runCatching { ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } }.getOrNull()
        BarcodeScanning.getClient().process(InputImage.fromFilePath(ctx, uri))
            .addOnSuccessListener { l ->
                val found = l.mapNotNull { b -> b.decodedText()?.let { it to fmtName(b.format) } }.distinctBy { it.first }
                cb(if (found.isNotEmpty() || bmp == null) found else decodeWithZxing(bmp), bmp)
            }
            .addOnFailureListener { cb(bmp?.let { decodeWithZxing(it) } ?: emptyList(), bmp) }
    }.onFailure { cb(emptyList(), null) }
}

private fun ImageProxy.toUprightBitmap(): Bitmap? = runCatching {
    val b = toBitmap()
    val rot = imageInfo.rotationDegrees
    if (rot == 0) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(rot.toFloat()) }, true)
}.getOrNull()

fun feedback(ctx: Context, vibrate: Boolean, sound: Boolean) {
    if (vibrate) @Suppress("DEPRECATION") (ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator).let {
        if (Build.VERSION.SDK_INT >= 26) it.vibrate(VibrationEffect.createOneShot(60, 150)) else it.vibrate(60) }
    if (sound) runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 80).startTone(ToneGenerator.TONE_PROP_BEEP, 100) }
}

@Composable fun ScanScreen(p: androidx.datastore.preferences.core.Preferences, paused: Boolean, batchOn: Boolean, batch: List<Hit>,
                           onHits: (List<Pair<String, String>>, Bitmap?) -> Unit, onImage: (Uri) -> Unit, onBatchToggle: () -> Unit, onBatchList: () -> Unit, onBatchDone: () -> Unit) {
    val ctx = LocalContext.current; val owner = LocalLifecycleOwner.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(onImage) }
    val pausedState by rememberUpdatedState(paused); val hitCb by rememberUpdatedState(onHits)
    var cam by remember { mutableStateOf<Camera?>(null) }
    var torch by remember { mutableStateOf(false) }
    val pv = remember { PreviewView(ctx) }
    val accent = MaterialTheme.colorScheme.primary
    val enabled = allFormats.filter { p.b("fmt_${it.second}", true) }.map { it.first }
    val galleryBtn = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

    if (!granted) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(24.dp), contentAlignment = Alignment.Center) {
            Card2(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(shape = CircleShape, color = accent.copy(alpha = .18f), modifier = Modifier.size(84.dp)) { Icon(Icons.Default.CameraAlt, null, Modifier.padding(22.dp), tint = accent) }
                    Text(tr("Izin Kamera Dibutuhkan", "Camera Permission Required"), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                    Text(tr("Kamera hanya dipakai untuk memindai QR & barcode langsung di perangkat. Tidak ada gambar yang dikirim ke server.",
                        "The camera is only used to scan QR & barcodes on the device. No images are sent to any server."), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button({ perm.launch(Manifest.permission.CAMERA) }, Modifier.fillMaxWidth().height(52.dp)) { Text(tr("Izinkan Kamera", "Allow Camera")) }
                    TextButton({ ctx.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))) }) { Text(tr("Buka Pengaturan Sistem", "Open System Settings")) }
                    TextButton(galleryBtn) { Text(tr("Pindai dari Galeri Saja", "Scan from Gallery Only")) }
                }
            }
        }
        return
    }

    DisposableEffect(enabled) {
        val exec = Executors.newSingleThreadExecutor()
        val opts = BarcodeScannerOptions.Builder().apply { if (enabled.isNotEmpty()) setBarcodeFormats(enabled[0], *enabled.drop(1).toIntArray()) }.build()
        val scanner = BarcodeScanning.getClient(opts)
        val f = ProcessCameraProvider.getInstance(ctx)
        f.addListener({
            val provider = f.get(); provider.unbindAll()
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(pv.surfaceProvider) }
            val res = ResolutionSelector.Builder().setResolutionStrategy(ResolutionStrategy(android.util.Size(1920, 1080), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build()
            val an = ImageAnalysis.Builder().setResolutionSelector(res).setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
            an.setAnalyzer(exec) { px ->
                val img = px.image
                if (img == null || pausedState) px.close() else
                    scanner.process(InputImage.fromMediaImage(img, px.imageInfo.rotationDegrees))
                        .addOnSuccessListener { l ->
                            val found = l.mapNotNull { b -> b.decodedText()?.let { it to fmtName(b.format) } }.distinctBy { it.first }
                            if (found.isNotEmpty()) hitCb(found, px.toUprightBitmap())
                        }
                        .addOnCompleteListener { px.close() }
            }
            cam = provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, an)
        }, ContextCompat.getMainExecutor(ctx))
        onDispose { runCatching { f.get().unbindAll() }; scanner.close(); exec.shutdown(); torch = false }
    }

    val t = rememberInfiniteTransition(label = "scan")
    val line by t.animateFloat(0.08f, 0.92f, infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Reverse), label = "line")
    val pulse by t.animateFloat(0.7f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulse")

    Box(Modifier.fillMaxSize()) {
        AndroidView({ pv }, Modifier.fillMaxSize().pointerInput(Unit) {
            detectTapGestures { o -> cam?.cameraControl?.startFocusAndMetering(FocusMeteringAction.Builder(pv.meteringPointFactory.createPoint(o.x, o.y)).build()) }
        }.pointerInput(Unit) {
            detectTransformGestures { _, _, z, _ -> cam?.let { c -> c.cameraControl.setZoomRatio((c.cameraInfo.zoomState.value?.zoomRatio ?: 1f) * z) } }
        })
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.size(260.dp)) {
                val s = 44.dp.toPx(); val w = size.width; val st = Stroke(6.dp.toPx(), cap = StrokeCap.Round)
                listOf(Offset(0f, 0f) to (1f to 1f), Offset(w, 0f) to (-1f to 1f), Offset(0f, w) to (1f to -1f), Offset(w, w) to (-1f to -1f)).forEach { (o, d) ->
                    drawPath(Path().apply { moveTo(o.x + d.first * s, o.y); lineTo(o.x, o.y); lineTo(o.x, o.y + d.second * s) }, accent.copy(alpha = pulse), style = st) }
                drawLine(accent.copy(alpha = .85f), Offset(14.dp.toPx(), w * line), Offset(w - 14.dp.toPx(), w * line), 3.dp.toPx(), StrokeCap.Round)
            }
            Spacer(Modifier.height(16.dp))
            Surface(shape = CircleShape, color = Color.Black.copy(alpha = .45f)) { Text(tr("Arahkan kamera ke kode QR atau Barcode", "Point the camera at a QR code or barcode"), Modifier.padding(horizontal = 14.dp, vertical = 6.dp), color = Color.White, style = MaterialTheme.typography.bodySmall) }
        }
        Column(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(shape = CircleShape, color = Color.Black.copy(alpha = .5f)) { Row(Modifier.padding(4.dp)) {
                IconButton({ torch = !torch; cam?.cameraControl?.enableTorch(torch) }) { Icon(if (torch) Icons.Default.FlashOn else Icons.Default.FlashOff, tr("Senter", "Flashlight"), tint = if (torch) accent else Color.White) }
                IconButton(onBatchToggle) { Icon(Icons.Default.Layers, tr("Mode batch", "Batch mode"), tint = if (batchOn) accent else Color.White) }
                IconButton(galleryBtn) { Icon(Icons.Default.Image, tr("Pindai dari galeri", "Scan from gallery"), tint = Color.White) }
            } }
            if (batchOn) Pill(tr("Mode Batch Aktif • ${batch.size} Dipindai", "Batch Mode On • ${batch.size} Scanned"), accent, onCol(accent))
        }
        if (batchOn && batch.isNotEmpty()) Surface(Modifier.align(Alignment.BottomCenter).padding(16.dp).fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = .96f)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr("Pemindaian Terakhir", "Last Scan"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("${batch.last().raw}  (${batch.last().format})", fontFamily = FontFamily.Monospace, maxLines = 2)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onBatchList, Modifier.weight(1f)) { Text(tr("Lihat Daftar (${batch.size})", "View List (${batch.size})")) }
                    Button(onBatchDone, Modifier.weight(1f)) { Text(tr("Selesai & Ekspor", "Finish & Export")) }
                }
            }
        }
    }
}
