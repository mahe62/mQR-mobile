package id.pindai.app

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.*
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    companion object { const val ACTION_SCAN = "id.pindai.app.SCAN" }
    private var shared by mutableStateOf<Uri?>(null)
    private var scanTick by mutableIntStateOf(0)

    override fun onCreate(s: Bundle?) {
        super.onCreate(s); enableEdgeToEdge(); handle(intent)
        val db = AppDb.get(this)
        setContent {
            val p by ds.data.collectAsState(initial = null as Preferences?)
            val pr = p
            if (pr == null) { Box(Modifier.fillMaxSize().background(Color(0xFF0E1621))); return@setContent }
            CompositionLocalProvider(LocalEn provides isEn(pr.i("lang"))) {
                MqrTheme(pr.i("theme"), pr.i("accent", 2)) { App(db, pr, shared, { shared = null }, scanTick) }
            }
        }
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); handle(i) }
    @Suppress("DEPRECATION")
    private fun handle(i: Intent?) {
        if (i?.action == Intent.ACTION_SEND) shared = i.getParcelableExtra(Intent.EXTRA_STREAM)
        if (i?.action == ACTION_SCAN) scanTick++
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun App(db: AppDb, p: Preferences, sharedUri: Uri?, consumeShared: () -> Unit, scanTick: Int) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val dao = db.dao(); val en = LocalEn.current
    var tab by remember { mutableIntStateOf(0) }
    var hit by remember { mutableStateOf<Hit?>(null) }
    var multi by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var multiBmp by remember { mutableStateOf<Bitmap?>(null) }
    var last by remember { mutableStateOf("" to 0L) }
    var lastFeedback by remember { mutableLongStateOf(0L) }
    var showBatch by remember { mutableStateOf(false) }
    val batch = remember { mutableStateListOf<Hit>() }
    val snack = remember { SnackbarHostState() }
    val batchOn = p.b("continuous", false)

    LaunchedEffect(scanTick) { if (scanTick > 0) tab = 0 }
    LaunchedEffect(Unit) { p.i("purgeDays").takeIf { it > 0 }?.let { dao.purge(System.currentTimeMillis() - it * 86_400_000L) } }

    fun accept(raw: String, fmt: String, bmp: Bitmap? = null) {
        val now = System.currentTimeMillis()
        if (batchOn) { if (batch.any { it.raw == raw }) return }
        else if (raw == last.first && now - last.second < 2500) return
        last = raw to now
        if (now - lastFeedback > 150) { lastFeedback = now; feedback(ctx, p.b("vibrate"), p.b("sound")) }
        if (p.b("saveHistory")) scope.launch { dao.add(ScanItem(time = now, format = fmt, kind = detectKind(raw, fmt).name, content = raw)) }
        if (batchOn) batch.add(Hit(raw, fmt, now, bmp)) else hit = Hit(raw, fmt, now, bmp)
    }
    fun onHits(found: List<Pair<String, String>>, bmp: Bitmap?) {
        if (batchOn) { found.forEach { accept(it.first, it.second, bmp) }; return }
        if (found.size == 1) { accept(found[0].first, found[0].second, bmp); return }
        val now = System.currentTimeMillis()
        if (now - lastFeedback > 150) { lastFeedback = now; feedback(ctx, p.b("vibrate"), p.b("sound")) }
        if (p.b("saveHistory")) scope.launch { found.forEach { (raw, fmt) -> dao.add(ScanItem(time = now, format = fmt, kind = detectKind(raw, fmt).name, content = raw)) } }
        multiBmp = bmp; multi = found
    }
    fun fromImage(u: Uri) = decodeImage(ctx, u) { r, bmp -> when {
        r.isEmpty() -> scope.launch { snack.showSnackbar(l(en, "Tidak ada kode ditemukan di gambar", "No code found in the image")) }
        batchOn -> r.forEach { accept(it.first, it.second, bmp) }
        r.size == 1 -> accept(r[0].first, r[0].second, bmp)
        else -> {
            if (p.b("saveHistory")) { val now = System.currentTimeMillis(); scope.launch { r.forEach { (raw, fmt) -> dao.add(ScanItem(time = now, format = fmt, kind = detectKind(raw, fmt).name, content = raw)) } } }
            multiBmp = bmp; multi = r
        } } }
    LaunchedEffect(sharedUri) { sharedUri?.let { fromImage(it); consumeShared() } }

    if (!p.b("onboarded", false)) { Onboarding { scope.launch { ctx.ds.edit { it[booleanPreferencesKey("onboarded")] = true } } }; return }

    Scaffold(containerColor = MaterialTheme.colorScheme.background, contentWindowInsets = WindowInsets(0), snackbarHost = { SnackbarHost(snack) }, bottomBar = {
        NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
            listOf(tr("Scan", "Scan") to Icons.Default.QrCodeScanner, tr("Riwayat", "History") to Icons.Default.History, tr("Buat", "Create") to Icons.Default.QrCode, tr("Pengaturan", "Settings") to Icons.Default.Settings)
                .forEachIndexed { i, (lb, ic) -> NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { Icon(ic, null) }, label = { Text(lb) }) } }
    }) { pad -> Box(Modifier.padding(bottom = pad.calculateBottomPadding()).fillMaxSize().let { if (tab == 0) it else it.statusBarsPadding() }) { when (tab) {
        0 -> ScanScreen(p, hit != null || multi.isNotEmpty() || showBatch, batchOn, batch, ::onHits, ::fromImage,
            onBatchToggle = { batch.clear(); scope.launch { ctx.ds.edit { it[booleanPreferencesKey("continuous")] = !batchOn } } },
            onBatchList = { showBatch = true },
            onBatchDone = { shareText(ctx, csvOf(batch.map { ScanItem(time = it.time, format = it.format, kind = detectKind(it.raw, it.format).name, content = it.raw) }), "text/csv"); batch.clear() })
        1 -> HistoryScreen(dao) { hit = Hit(it.content, it.format, it.time) }
        2 -> CreateScreen(dao)
        else -> SettingsScreen(p)
    } } }

    hit?.let { h -> ModalBottomSheet(onDismissRequest = { hit = null }) { ResultSheet(h, p) { hit = null } } }
    if (showBatch) BatchSheet(batch) { showBatch = false }
    if (multi.isNotEmpty()) ModalBottomSheet(onDismissRequest = { multi = emptyList(); multiBmp = null }) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("${multi.size} Kode Ditemukan", "${multi.size} Codes Found"), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                multiBmp?.let { bmp ->
                    FilledTonalButton({ saveBitmapToGallery(ctx, bmp, en) }) {
                        Icon(Icons.Default.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(tr("Unduh", "Download"))
                    }
                }
            }
            multiBmp?.let { bmp ->
                Image(bmp.asImageBitmap(), tr("Hasil tangkapan", "Captured image"), Modifier.fillMaxWidth().heightIn(max = 180.dp).clip(RoundedCornerShape(14.dp)), contentScale = ContentScale.Fit)
            }
            LazyColumn(Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(multi) { i, (r, f) ->
                    Surface(onClick = { val b = multiBmp; multi = emptyList(); multiBmp = null; hit = Hit(r, f, bitmap = b) }, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${i + 1}. $f", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                Text(r, maxLines = 2, fontFamily = FontFamily.Monospace)
                            }
                            IconButton({ copyText(ctx, r) }) { Icon(Icons.Default.ContentCopy, tr("Salin", "Copy")) }
                        }
                    }
                }
            }
        }
    }
}
