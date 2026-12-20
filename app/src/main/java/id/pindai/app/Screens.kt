package id.pindai.app

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.datastore.preferences.core.*
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.launch

@Composable fun Onboarding(done: () -> Unit) {
    var p by remember { mutableIntStateOf(0) }
    val pages = listOf(
        Triple(tr("Pindai Cepat, Tanpa Gangguan", "Fast Scanning, No Distractions"), tr("Arahkan kamera ke QR atau barcode. Hasil langsung dikenali dan siap diaksikan.", "Point the camera at any QR or barcode. Results are recognised instantly, with the right action ready."), 0),
        Triple(tr("Bebas Iklan & Pelacak", "No Ads, No Trackers"), tr("Nol iklan, nol pelacak, dan tanpa izin internet. Semua pemrosesan tetap di perangkat Anda.", "Zero ads, zero trackers and no internet permission. Everything is processed on your device."), 0),
        Triple(tr("Data Milik Anda", "Your Data Is Yours"), tr("Riwayat tersimpan lokal dan bisa dihapus atau diekspor kapan saja.", "History stays local and can be deleted or exported at any time."), 0))
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.weight(1f))
        Image(painterResource(R.drawable.logo), "mQR", Modifier.size(180.dp))
        Spacer(Modifier.height(32.dp))
        Text(pages[p].first, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Text(pages[p].second, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(done) { Text(tr("Lewati", "Skip")) }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center) { repeat(3) { Box(Modifier.padding(3.dp).size(if (it == p) 10.dp else 8.dp).background(if (it == p) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, CircleShape)) } }
            Button({ if (p < 2) p++ else done() }, Modifier.height(52.dp)) { Text(if (p < 2) tr("Lanjut", "Next") else tr("Mulai", "Start"), Modifier.padding(horizontal = 12.dp)) }
        }
    }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun ResultSheet(h: Hit, p: Preferences, onDismiss: () -> Unit) {
    val ctx = LocalContext.current; val en = LocalEn.current; val kind = detectKind(h.raw, h.format)
    val warn = if (kind == Kind.URL && p.b("warnLinks")) linkWarnings(h.raw, en) else emptyList()
    val acts = actionsFor(ctx, kind, h.raw, en)
    var showQrisApps by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Pill(tr("${kind.lbl(false)} Terdeteksi", "${kind.lbl(true)} Detected")); Pill(h.format, MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.weight(1f)); Text(DateUtils.getRelativeTimeSpanString(h.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        h.bitmap?.let { bmp ->
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                Column(Modifier.fillMaxWidth().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Image(bmp.asImageBitmap(), tr("Hasil tangkapan", "Captured image"), Modifier.fillMaxWidth().heightIn(max = 200.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Fit)
                    OutlinedButton({ saveBitmapToGallery(ctx, bmp, en) }, Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(tr("Unduh Gambar", "Download Image"))
                    }
                }
            }
        }
        if (kind == Kind.WIFI) {
            val (ssid, type, pass) = parseWifi(h.raw); var show by remember { mutableStateOf(false) }
            Text(ssid, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            if (type.isNotEmpty()) Pill(type.uppercase(), MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurface)
            if (pass.isNotEmpty()) OutlinedTextField(pass, {}, Modifier.fillMaxWidth(), readOnly = true, singleLine = true, label = { Text(tr("Kata sandi", "Password")) },
                visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = { IconButton({ show = !show }) { Icon(if (show) Icons.Default.VisibilityOff else Icons.Default.Visibility, tr("Tampilkan kata sandi", "Toggle password")) } })
        } else if (kind == Kind.QRIS) {
            val q = parseQris(h.raw)
            if (q != null) {
                if (q.merchantName.isNotEmpty()) Text(q.merchantName, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                if (q.merchantCity.isNotEmpty()) Text(q.merchantCity, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Pill(if (q.isDynamic) tr("QRIS Dinamis", "Dynamic QRIS") else tr("QRIS Statis", "Static QRIS"))
                    if (q.crcValid) Pill(tr("CRC Valid", "Valid CRC"), MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurface)
                }
                if (q.amount.isNotEmpty()) {
                    Text(formatQrisAmount(q.amount, q.currency), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
                if (q.nmid.isNotEmpty() || q.acquirer.isNotEmpty() || q.billNumber.isNotEmpty()) {
                    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (q.nmid.isNotEmpty()) Text("NMID: ${q.nmid}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                            if (q.acquirer.isNotEmpty()) Text(tr("Penyedia: ", "Provider: ") + q.acquirer, style = MaterialTheme.typography.bodySmall)
                            if (q.billNumber.isNotEmpty()) Text(tr("No. Tagihan: ", "Bill No.: ") + q.billNumber, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
                if (!q.crcValid) Surface(shape = RoundedCornerShape(16.dp), color = Warn) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Warning, null, tint = Color(0xFF3A2A00)); Spacer(Modifier.width(8.dp))
                        Text(tr("Checksum CRC QRIS tidak valid. Periksa sebelum membayar.", "Invalid QRIS CRC checksum. Verify before paying."), color = Color(0xFF3A2A00), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                SelectionContainer { Text(h.raw, Modifier.padding(14.dp), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
            }
        } else if (kind == Kind.PASSKEY) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Default.Key, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                Text(tr("Autentikasi Passkey (FIDO2)", "Passkey Authentication (FIDO2)"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            Text(tr("Ketuk tombol di bawah untuk melanjutkan masuk dengan Passkey di perangkat ini.", "Tap the button below to continue signing in with a Passkey on this device."), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                SelectionContainer { Text(h.raw, Modifier.padding(14.dp), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
            }
        } else {
            if (kind == Kind.URL) Text(tr("Tujuan: ", "Destination: ") + hostOf(h.raw), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (kind == Kind.URL && h.raw.startsWith("https", true)) { Icon(Icons.Default.Lock, null, Modifier.size(18.dp), MaterialTheme.colorScheme.primary); Spacer(Modifier.width(8.dp)) }
                    SelectionContainer { Text(h.raw, fontFamily = FontFamily.Monospace) }
                }
            }
        }
        if (warn.isNotEmpty()) Surface(shape = RoundedCornerShape(16.dp), color = Warn) { Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.Warning, null, tint = Color(0xFF3A2A00)); Spacer(Modifier.width(8.dp)); Text(tr("Peringatan Keamanan", "Security Warning"), fontWeight = FontWeight.Bold, color = Color(0xFF3A2A00)) }
            warn.forEach { Text("• $it", color = Color(0xFF3A2A00)) }; Text(tr("Periksa sebelum membuka.", "Check before opening."), color = Color(0xFF3A2A00))
        } }
        if (warn.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(acts[0].run, Modifier.weight(1f).height(52.dp)) { Text(tr("Tetap Buka", "Open Anyway")) }
            Button(onDismiss, Modifier.weight(1f).height(52.dp)) { Text(tr("Batal", "Cancel")) }
        } else if (kind == Kind.QRIS) {
            Button({ showQrisApps = true }, Modifier.fillMaxWidth().height(52.dp)) {
                Icon(Icons.Default.OpenInNew, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                Text(tr("Buka dengan...", "Open with..."))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                acts.forEach { a -> OutlinedButton(a.run, Modifier.weight(1f).heightIn(min = 48.dp)) { Text(a.label, maxLines = 1) } }
            }
        } else {
            Button(acts[0].run, Modifier.fillMaxWidth().height(52.dp)) { Text(acts[0].label) }
            acts.drop(1).chunked(3).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { row.forEach { a -> OutlinedButton(a.run, Modifier.weight(1f).heightIn(min = 48.dp)) { Text(a.label, maxLines = 1) } } } }
        }
    }
    if (showQrisApps) QrisOpenWithSheet(h.raw, parseQris(h.raw)) { showQrisApps = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun QrisOpenWithSheet(raw: String, info: QrisInfo?, onDismiss: () -> Unit) {
    val ctx = LocalContext.current; val en = LocalEn.current
    val apps = remember { installedPaymentApps(ctx) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(tr("Buka QRIS dengan", "Open QRIS with"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            info?.let { q ->
                val sub = listOfNotNull(q.merchantName.ifEmpty { null }, q.amount.ifEmpty { null }?.let { formatQrisAmount(it, q.currency) }).joinToString(" • ")
                if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (apps.isEmpty()) {
                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                    Text(
                        tr("Tidak ada aplikasi e-wallet/bank yang terdeteksi otomatis. Gunakan tombol di bawah untuk memilih aplikasi lainnya.",
                           "No e-wallet/bank apps detected automatically. Use the button below to pick another app."),
                        Modifier.fillMaxWidth().padding(16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                val sections = listOf(
                    tr("Dompet Digital", "Digital Wallets") to apps.filter { !it.isBank },
                    tr("Bank", "Banks") to apps.filter { it.isBank }
                ).filter { it.second.isNotEmpty() }
                LazyColumn(Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    sections.forEach { (heading, group) ->
                        item(key = "hdr_$heading") {
                            Text(heading, Modifier.padding(top = 4.dp, bottom = 2.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        }
                        items(group, key = { it.pkg }) { app ->
                            val iconBmp = remember(app.pkg) { runCatching { app.icon?.toBitmap(96, 96)?.asImageBitmap() }.getOrNull() }
                            Surface(
                                onClick = { onDismiss(); openQrisWithApp(ctx, raw, app, en) },
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    if (iconBmp != null) {
                                        Image(iconBmp, app.label, Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)))
                                    } else {
                                        Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.primary.copy(alpha = .15f), modifier = Modifier.size(40.dp)) {
                                            Icon(Icons.Default.Payments, null, Modifier.padding(8.dp), tint = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(app.label, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            if (app.supportsImageShare) tr("Kirim gambar QR langsung", "Send QR image directly")
                                            else tr("Simpan QR ke galeri & buka aplikasi", "Save QR to gallery & open app"),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
            OutlinedButton({ onDismiss(); openQrisChooser(ctx, raw, en) }, Modifier.fillMaxWidth().height(50.dp)) {
                Icon(Icons.Default.Apps, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                Text(tr("Pilih Aplikasi Lainnya...", "Choose Another App..."))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun BatchSheet(batch: List<Hit>, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(tr("${batch.size} Kode Dipindai", "${batch.size} Codes Scanned"), Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.titleLarge)
        LazyColumn(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { items(batch.reversed()) { h ->
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant) { Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = 10.dp)) { Text(h.format, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary); Text(h.raw, fontFamily = FontFamily.Monospace, maxLines = 2) }
                IconButton({ copyText(ctx, h.raw) }) { Icon(Icons.Default.ContentCopy, tr("Salin", "Copy")) } } } } }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable fun HistoryScreen(dao: ScanDao, onOpen: (ScanItem) -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val en = LocalEn.current
    val items by dao.all().collectAsState(emptyList())
    var q by remember { mutableStateOf("") }; var kind by remember { mutableStateOf<Kind?>(null) }; var favOnly by remember { mutableStateOf(false) }
    var asc by remember { mutableStateOf(false) }; var confirmAll by remember { mutableStateOf(false) }; var confirmSel by remember { mutableStateOf(false) }
    var sel by remember { mutableStateOf(setOf<Long>()) }
    val shown = items.filter { (kind == null || it.kind == kind?.name) && (!favOnly || it.fav) && it.content.contains(q, true) }.let { if (asc) it.reversed() else it }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
            if (sel.isEmpty()) {
                Text(tr("Riwayat Scan", "Scan History"), Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                IconButton({ shareText(ctx, csvOf(items), "text/csv") }, enabled = items.isNotEmpty()) { Icon(Icons.Default.IosShare, tr("Ekspor CSV", "Export CSV")) }
                IconButton({ confirmAll = true }, enabled = items.isNotEmpty()) { Icon(Icons.Default.DeleteSweep, tr("Hapus semua", "Delete all")) }
            } else {
                IconButton({ sel = emptySet() }) { Icon(Icons.Default.Close, tr("Batal pilih", "Clear selection")) }
                Text(tr("${sel.size} dipilih", "${sel.size} selected"), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                IconButton({ sel = shown.map { it.id }.toSet() }) { Icon(Icons.Default.SelectAll, tr("Pilih semua", "Select all")) }
                IconButton({ confirmSel = true }) { Icon(Icons.Default.Delete, tr("Hapus terpilih", "Delete selected")) }
            }
        }
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), placeholder = { Text(tr("Cari riwayat scan...", "Search scan history...")) }, singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, null) }, shape = CircleShape)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(kind == null && !favOnly, { kind = null; favOnly = false }, { Text(tr("Semua", "All")) }, shape = CircleShape)
            FilterChip(favOnly, { favOnly = !favOnly }, { Text(tr("Favorit", "Favorites")) }, shape = CircleShape)
            FilterChip(asc, { asc = !asc }, { Text(if (asc) tr("Terlama", "Oldest") else tr("Terbaru", "Newest")) }, shape = CircleShape)
            Kind.values().forEach { k -> FilterChip(kind == k, { kind = if (kind == k) null else k }, { Text(k.lbl(en)) }, shape = CircleShape) }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 16.dp)) { items(shown, key = { it.id }) { s ->
            val k = runCatching { Kind.valueOf(s.kind) }.getOrDefault(Kind.TEXT); val selected = s.id in sel
            val title = when (k) {
                Kind.URL -> hostOf(s.content).ifEmpty { s.content }
                Kind.WIFI -> parseWifi(s.content).first
                Kind.QRIS -> parseQris(s.content)?.let { q ->
                    listOfNotNull(q.merchantName.ifEmpty { null }, q.amount.ifEmpty { null }?.let { a -> formatQrisAmount(a, q.currency) }).joinToString(" • ").ifEmpty { "QRIS" }
                } ?: "QRIS"
                Kind.PASSKEY -> "Passkey (FIDO2)"
                else -> s.content.take(80)
            }
            Surface(Modifier.fillMaxWidth().combinedClickable(onClick = { if (sel.isNotEmpty()) sel = if (selected) sel - s.id else sel + s.id else onOpen(s) },
                onLongClick = { sel = if (selected) sel - s.id else sel + s.id }), shape = RoundedCornerShape(20.dp),
                color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = .2f) else MaterialTheme.colorScheme.surface) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.size(48.dp)) {
                        Icon(if (selected) Icons.Default.Check else kindIcon(k), null, Modifier.padding(12.dp), tint = MaterialTheme.colorScheme.primary) }
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(title, maxLines = 1, fontWeight = FontWeight.SemiBold, fontFamily = if (k == Kind.PRODUCT || k == Kind.TEXT) FontFamily.Monospace else null)
                        Text("${s.format} • " + DateUtils.getRelativeTimeSpanString(s.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    IconButton({ scope.launch { dao.upd(s.copy(fav = !s.fav)) } }) { Icon(if (s.fav) Icons.Default.Star else Icons.Default.StarBorder, tr("Favorit", "Favorite"), tint = if (s.fav) Warn else MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        } }
    }
    if (confirmAll || confirmSel) AlertDialog({ confirmAll = false; confirmSel = false },
        confirmButton = { TextButton({
            val delAll = confirmAll; val toDel = items.filter { it.id in sel }
            sel = emptySet(); confirmAll = false; confirmSel = false
            scope.launch { if (delAll) dao.clear() else dao.delMany(toDel) }
        }) { Text(tr("Hapus", "Delete")) } },
        dismissButton = { TextButton({ confirmAll = false; confirmSel = false }) { Text(tr("Batal", "Cancel")) } },
        title = { Text(if (confirmAll) tr("Hapus seluruh riwayat?", "Delete all history?") else tr("Hapus ${sel.size} item?", "Delete ${sel.size} items?")) }, text = { Text(tr("Tindakan ini tidak dapat dibatalkan.", "This cannot be undone.")) })
}

@Composable fun CreateScreen(dao: ScanDao) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val en = LocalEn.current
    val types = listOf("Teks" to listOf("Teks"), "URL" to listOf("Alamat Website (URL)"), "WiFi" to listOf("SSID", "Kata sandi"), "Kontak" to listOf("Nama", "Telepon", "Email"),
        "Email" to listOf("Alamat email"), "Telepon" to listOf("Nomor"), "SMS" to listOf("Nomor", "Pesan"), "Lokasi" to listOf("Latitude", "Longitude"))
    val enNames = mapOf("Teks" to "Text", "Kontak" to "Contact", "Telepon" to "Phone", "Lokasi" to "Location")
    var type by remember { mutableStateOf("Teks") }; var f by remember { mutableStateOf(listOf("", "", "")) }
    var ecSel by remember { mutableStateOf(ErrorCorrectionLevel.M) }; var colorIdx by remember { mutableIntStateOf(0) }; var size by remember { mutableFloatStateOf(768f) }
    var useLogo by remember { mutableStateOf(true) }; var history by remember { mutableStateOf(false) }
    val colors = listOf(0xFF000000, 0xFF047857, 0xFF1E3A8A, 0xFF6D28D9).map { it.toInt() }
    val logo = remember(useLogo) { if (useLogo) BitmapFactory.decodeResource(ctx.resources, R.drawable.logo) else null }
    val ec = if (logo != null) ErrorCorrectionLevel.H else ecSel
    fun v(i: Int) = f.getOrElse(i) { "" }
    val content = when (type) {
        "WiFi" -> "WIFI:T:WPA;S:${v(0)};P:${v(1)};;"; "Kontak" -> "BEGIN:VCARD\nVERSION:3.0\nFN:${v(0)}\nTEL:${v(1)}\nEMAIL:${v(2)}\nEND:VCARD"
        "Email" -> "mailto:${v(0)}"; "Telepon" -> "tel:${v(0)}"; "SMS" -> "smsto:${v(0)}:${v(1)}"; "Lokasi" -> "geo:${v(0)},${v(1)}"; else -> v(0) }
    val valid = when (type) { "URL" -> Regex("^https?://\\S+$").matches(v(0)); "Email" -> Regex("^[^@\\s]+@[^@\\s]+$").matches(v(0)); "Telepon" -> v(0).matches(Regex("^\\+?[0-9 ]{3,}$"))
        "Lokasi" -> v(0).toDoubleOrNull() != null && v(1).toDoubleOrNull() != null; else -> v(0).isNotBlank() }
    val matrix = remember(content, ec, valid) { if (valid) runCatching { qrMatrix(content, ec) }.getOrNull() else null }
    val bmp = remember(matrix, colorIdx, size, logo) { matrix?.let { renderQr(it, size.toInt(), colors[colorIdx], logo) } }
    fun record() = scope.launch { dao.add(ScanItem(time = System.currentTimeMillis(), format = "QR Code", kind = detectKind(content, "QR Code").name, content = content, created = true)) }
    fun toast(s: String) = android.widget.Toast.makeText(ctx, s, android.widget.Toast.LENGTH_SHORT).show()

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Buat Kode QR", "Create QR Code"), Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            FilledTonalButton({ history = true }) { Icon(Icons.Default.History, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(tr("Riwayat", "History")) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            types.forEach { (t, _) -> FilterChip(type == t, { type = t; f = listOf("", "", "") }, { Text(if (en) enNames[t] ?: t else t) }, shape = CircleShape) } }
        Card2(Modifier.fillMaxWidth()) { types.first { it.first == type }.second.forEachIndexed { i, label ->
            OutlinedTextField(v(i), { n -> f = f.toMutableList().also { it[i] = n } }, Modifier.fillMaxWidth().padding(vertical = 4.dp), label = { Text(label) }, singleLine = type != "Teks", isError = !valid && v(i).isNotEmpty() && i == 0) } }
        Card2(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().heightIn(min = 240.dp), contentAlignment = Alignment.Center) {
                bmp?.let { Image(it.asImageBitmap(), tr("Pratinjau kode QR", "QR code preview"), Modifier.size(240.dp).background(Color.White, RoundedCornerShape(12.dp)).padding(6.dp)) }
                    ?: Text(tr("Isi form untuk melihat pratinjau", "Fill the form to see a preview"), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Text(tr("Warna", "Color"), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { colors.forEachIndexed { i, c -> Box(Modifier.size(48.dp).padding(6.dp).background(androidx.compose.ui.graphics.Color(c), CircleShape).clickable { colorIdx = i }, contentAlignment = Alignment.Center) {
                if (colorIdx == i) Icon(Icons.Default.Check, tr("Terpilih", "Selected"), tint = Color.White) } } }
            Text(tr("Koreksi Kesalahan", "Error Correction") + if (logo != null) " (H)" else "", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf(ErrorCorrectionLevel.L, ErrorCorrectionLevel.M, ErrorCorrectionLevel.Q, ErrorCorrectionLevel.H).forEach { FilterChip(ec == it, { ecSel = it }, { Text(it.name) }, enabled = logo == null, shape = CircleShape) } }
            Text(tr("Ukuran: ${size.toInt()} px", "Size: ${size.toInt()} px"), style = MaterialTheme.typography.labelLarge)
            Slider(size, { size = it }, valueRange = 256f..1024f)
            SwitchRow(tr("Logo aplikasi di tengah QR", "App logo in QR center"), useLogo, { useLogo = it })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ bmp?.let { b -> val u = cacheShare(ctx, "mqr.png") { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)); record() } },
                Modifier.weight(1f).height(52.dp), enabled = bmp != null) { Icon(Icons.Default.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(tr("Bagikan", "Share")) }
            Button({ bmp?.let { b ->
                val cv = ContentValues().apply { put(MediaStore.Images.Media.DISPLAY_NAME, "mqr_${System.currentTimeMillis()}.png"); put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/mQR") }
                ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv)?.let { u -> ctx.contentResolver.openOutputStream(u)?.use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }; record(); toast(l(en, "PNG tersimpan di galeri", "PNG saved to gallery")) } } },
                Modifier.weight(1f).height(52.dp), enabled = bmp != null) { Text("PNG") }
            Button({ matrix?.let { m -> val svg = qrSvg(m, colors[colorIdx], logo)
                if (Build.VERSION.SDK_INT >= 29) {
                    val cv = ContentValues().apply { put(MediaStore.Downloads.DISPLAY_NAME, "mqr_${System.currentTimeMillis()}.svg"); put(MediaStore.Downloads.MIME_TYPE, "image/svg+xml") }
                    ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)?.let { u -> ctx.contentResolver.openOutputStream(u)?.use { it.write(svg.toByteArray()) }; record(); toast(l(en, "SVG tersimpan di Unduhan", "SVG saved to Downloads")) }
                } else { val u = cacheShare(ctx, "mqr.svg") { it.write(svg.toByteArray()) }
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("image/svg+xml").putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)); record() } } },
                Modifier.weight(1f).height(52.dp), enabled = matrix != null) { Text("SVG") }
        }
        Spacer(Modifier.height(16.dp))
    }
    if (history) { val made by dao.all(true).collectAsState(emptyList())
        AlertDialog({ history = false }, confirmButton = { TextButton({ history = false }) { Text(tr("Tutup", "Close")) } },
            dismissButton = { TextButton({ scope.launch { dao.clear(true) } }, enabled = made.isNotEmpty()) { Text(tr("Hapus semua", "Delete all")) } },
            title = { Text(tr("Riwayat QR yang Dibuat", "Created QR History")) },
            text = { if (made.isEmpty()) Text(tr("Belum ada.", "Nothing yet.")) else LazyColumn { items(made) { m -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(m.content.take(60), Modifier.weight(1f).clickable { copyText(ctx, m.content); toast(l(en, "Disalin", "Copied")) }.padding(vertical = 10.dp), maxLines = 2)
                IconButton({ scope.launch { dao.del(m) } }) { Icon(Icons.Default.Delete, tr("Hapus", "Delete")) } } } } }) }
}

@Composable fun SettingsScreen(p: Preferences) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val en = LocalEn.current
    fun setB(k: String, v: Boolean) { scope.launch { ctx.ds.edit { it[booleanPreferencesKey(k)] = v } } }
    fun setI(k: String, v: Int) { scope.launch { ctx.ds.edit { it[intPreferencesKey(k)] = v } } }
    @Composable fun Sec(title: String, c: @Composable ColumnScope.() -> Unit) { Text(title, Modifier.padding(start = 4.dp, top = 4.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary); Card2(Modifier.fillMaxWidth(), c) }
    @Composable fun Seg(options: List<String>, sel: Int, on: (Int) -> Unit) = Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, CircleShape).padding(4.dp)) {
        options.forEachIndexed { i, o -> Box(Modifier.weight(1f).heightIn(min = 44.dp).background(if (i == sel) MaterialTheme.colorScheme.primary else Color.Transparent, CircleShape).clickable { on(i) }, contentAlignment = Alignment.Center) {
            Text(o, color = if (i == sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface, fontWeight = if (i == sel) FontWeight.SemiBold else FontWeight.Normal) } } }
    var fmtOpen by remember { mutableStateOf(false) }
    val fmtOn = allFormats.count { p.b("fmt_${it.second}", true) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(tr("Pengaturan", "Settings"), Modifier.heightIn(min = 64.dp).wrapContentHeight(Alignment.CenterVertically), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Sec(tr("Tampilan", "Appearance")) {
            Seg(listOf(tr("Sistem", "System"), tr("Terang", "Light"), tr("Gelap", "Dark")), p.i("theme"), { setI("theme", it) })
            Text(tr("Warna Aksen", "Accent Color"), Modifier.padding(top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge)
            Row { accents.forEachIndexed { i, c -> Box(Modifier.size(48.dp).padding(6.dp).background(c, CircleShape).clickable { setI("accent", i) }, contentAlignment = Alignment.Center) { if (p.i("accent", 2) == i) Icon(Icons.Default.Check, tr("Terpilih", "Selected"), tint = onCol(c)) } } }
            Text(tr("Bahasa", "Language"), Modifier.padding(top = 8.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge)
            Seg(listOf(tr("Sistem", "System"), "Indonesia", "English"), p.i("lang"), { setI("lang", it) })
        }
        Sec(tr("Pemindaian", "Scanning")) {
            SwitchRow(tr("Getar saat berhasil", "Vibrate on success"), p.b("vibrate"), { setB("vibrate", it) })
            SwitchRow(tr("Bunyi", "Beep"), p.b("sound"), { setB("sound", it) })
            SwitchRow(tr("Mode scan berkelanjutan (batch)", "Continuous scan mode (batch)"), p.b("continuous", false), { setB("continuous", it) })
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { fmtOpen = !fmtOpen }, verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Format barcode aktif", "Active barcode formats"), Modifier.weight(1f)); Text("$fmtOn/${allFormats.size}", color = MaterialTheme.colorScheme.primary)
                Icon(if (fmtOpen) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null) }
            if (fmtOpen) allFormats.forEach { SwitchRow(it.second, p.b("fmt_${it.second}", true), { v -> setB("fmt_${it.second}", v) }) }
        }
        Sec(tr("Keamanan & Data", "Security & Data")) {
            SwitchRow(tr("Peringatan tautan mencurigakan", "Suspicious link warning"), p.b("warnLinks"), { setB("warnLinks", it) })
            SwitchRow(tr("Simpan riwayat otomatis", "Auto-save history"), p.b("saveHistory"), { setB("saveHistory", it) })
            Text(tr("Hapus otomatis riwayat", "Auto-clear history"), Modifier.padding(top = 8.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge)
            val opts = listOf(0, 30, 90)
            Seg(opts.map { if (it == 0) tr("Mati", "Off") else tr("$it hari", "$it days") }, opts.indexOf(p.i("purgeDays")).coerceAtLeast(0), { setI("purgeDays", opts[it]) })
        }
        if (Build.VERSION.SDK_INT >= 33) Sec(tr("Pintasan", "Shortcut")) {
            Text(tr("Buka scanner langsung dari Panel Cepat Android.", "Open the scanner straight from Android Quick Settings."), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button({ runCatching { ctx.getSystemService(StatusBarManager::class.java).requestAddTileService(ComponentName(ctx, ScanTileService::class.java), "mQR Scan",
                Icon.createWithResource(ctx, R.drawable.ic_tile), ctx.mainExecutor) { } } }, Modifier.fillMaxWidth().padding(top = 8.dp).height(52.dp)) { Text(tr("Tambahkan ke Panel Cepat", "Add to Quick Settings")) }
        }
        Sec(tr("Privasi & Tentang", "Privacy & About")) {
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primary) { Text(tr("100% Bebas Iklan • Tanpa Izin Internet • Proses Lokal", "100% Ad-Free • No Internet Permission • Local Processing"),
                Modifier.padding(12.dp).fillMaxWidth(), color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center) }
            Text("mQR 1.0", Modifier.padding(top = 12.dp), fontWeight = FontWeight.SemiBold)
            Text(tr("Lisensi sumber terbuka: AndroidX, CameraX, Room, DataStore, ZXing core (Apache-2.0) dan ML Kit Barcode Scanning (model bundel). Seluruh data tersimpan di perangkat dan dapat dihapus kapan saja.",
                "Open-source licenses: AndroidX, CameraX, Room, DataStore, ZXing core (Apache-2.0) and ML Kit Barcode Scanning (bundled model). All data stays on the device and can be deleted at any time."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(16.dp))
    }
}
