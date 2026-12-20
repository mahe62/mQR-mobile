package id.pindai.app

import android.app.PendingIntent
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Base64
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.core.content.FileProvider
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.*
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.flow.Flow
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Locale

// ---------- Pengaturan (DataStore) & bahasa ----------
val Context.ds by preferencesDataStore("mqr")
fun Preferences.b(k: String, d: Boolean = true) = this[booleanPreferencesKey(k)] ?: d
fun Preferences.i(k: String, d: Int = 0) = this[intPreferencesKey(k)] ?: d
fun isEn(lang: Int) = lang == 2 || (lang == 0 && Locale.getDefault().language !in setOf("in", "id"))
val LocalEn = compositionLocalOf { false }
@Composable fun tr(id: String, en: String) = if (LocalEn.current) en else id
fun l(en: Boolean, id: String, e: String) = if (en) e else id

// ---------- Jenis isi ----------
enum class Kind(val idn: String, val eng: String) {
    URL("Tautan", "Link"), QRIS("QRIS", "QRIS"), PASSKEY("Passkey", "Passkey"), TEXT("Teks", "Text"), WIFI("WiFi", "WiFi"), CONTACT("Kontak", "Contact"), EMAIL("Email", "Email"),
    PHONE("Telepon", "Phone"), SMS("SMS", "SMS"), GEO("Lokasi", "Location"), EVENT("Acara", "Event"), PRODUCT("Produk", "Product")
}
fun Kind.lbl(en: Boolean) = if (en) eng else idn

fun detectKind(raw: String, format: String): Kind {
    val trimmed = raw.trim()
    val l = trimmed.lowercase()
    return when {
        l.startsWith("fido:/") || l.startsWith("webauthn://") -> Kind.PASSKEY
        parseQris(trimmed) != null -> Kind.QRIS
        l.startsWith("wifi:") -> Kind.WIFI
        l.startsWith("begin:vcard") || l.startsWith("mecard:") -> Kind.CONTACT
        l.startsWith("begin:vevent") -> Kind.EVENT
        l.startsWith("mailto:") || Regex("^[^@\\s]+@[^@\\s]+\\.[a-z]{2,}$").matches(l) -> Kind.EMAIL
        l.startsWith("tel:") -> Kind.PHONE
        l.startsWith("smsto:") || l.startsWith("sms:") -> Kind.SMS
        l.startsWith("geo:") -> Kind.GEO
        l.startsWith("http://") || l.startsWith("https://") -> Kind.URL
        format.startsWith("EAN") || format.startsWith("UPC") -> Kind.PRODUCT
        else -> Kind.TEXT
    }
}

data class QrisInfo(
    val merchantName: String,
    val merchantCity: String,
    val amount: String,
    val currency: String,
    val isDynamic: Boolean,
    val nmid: String,
    val acquirer: String,
    val billNumber: String,
    val crcValid: Boolean
)

private fun parseEmvTlv(s: String): Map<String, String>? {
    val out = linkedMapOf<String, String>()
    var i = 0
    while (i < s.length) {
        if (i + 4 > s.length) return null
        val tag = s.substring(i, i + 2)
        if (!tag[0].isDigit() || !tag[1].isDigit()) return null
        val len = s.substring(i + 2, i + 4).toIntOrNull() ?: return null
        val end = i + 4 + len
        if (end > s.length) return null
        out[tag] = s.substring(i + 4, end)
        i = end
    }
    return out
}

private fun crc16Ccitt(data: String): String {
    var crc = 0xFFFF
    for (b in data.toByteArray(Charsets.UTF_8)) {
        crc = crc xor ((b.toInt() and 0xFF) shl 8)
        repeat(8) { crc = if ((crc and 0x8000) != 0) ((crc shl 1) xor 0x1021) and 0xFFFF else (crc shl 1) and 0xFFFF }
    }
    return "%04X".format(crc)
}

fun parseQris(raw: String): QrisInfo? {
    val s = raw.trim()
    if (!s.startsWith("000201") || s.length < 20) return null
    val tlv = parseEmvTlv(s) ?: return null
    val crcTag = tlv["63"] ?: return null
    if (crcTag.length != 4) return null

    var nmid = ""
    var acquirer = ""
    var hasQrisGui = false
    for (t in 26..51) {
        val v = tlv["%02d".format(t)] ?: continue
        val sub = parseEmvTlv(v) ?: continue
        val gui = sub["00"].orEmpty()
        if (gui.contains("QRIS", ignoreCase = true) || gui.startsWith("ID.", ignoreCase = true)) hasQrisGui = true
        if (t == 51 && sub["02"] != null) nmid = sub["02"].orEmpty()
        if (t in 26..50 && acquirer.isEmpty() && gui.isNotEmpty()) acquirer = gui
    }
    if (nmid.isEmpty()) {
        for (t in 26..51) {
            val sub = tlv["%02d".format(t)]?.let { parseEmvTlv(it) } ?: continue
            if (sub["00"]?.contains("QRIS", ignoreCase = true) == true && !sub["02"].isNullOrEmpty()) {
                nmid = sub["02"].orEmpty(); break
            }
        }
    }
    if (acquirer.isEmpty()) acquirer = tlv["51"]?.let { parseEmvTlv(it)?.get("00") }.orEmpty()

    val country = tlv["58"].orEmpty()
    val currency = tlv["53"].orEmpty()
    val isQris = country.equals("ID", ignoreCase = true) || currency == "360" || hasQrisGui || s.contains("ID.CO.QRIS.WWW", ignoreCase = true)
    if (!isQris) return null

    val addData = tlv["62"]?.let { parseEmvTlv(it) }
    val crcValid = s.length >= 8 && s.substring(s.length - 8, s.length - 4) == "6304" &&
        crc16Ccitt(s.substring(0, s.length - 4)).equals(crcTag, ignoreCase = true)

    return QrisInfo(
        merchantName = tlv["59"].orEmpty(),
        merchantCity = tlv["60"].orEmpty(),
        amount = tlv["54"].orEmpty(),
        currency = currency,
        isDynamic = tlv["01"] == "12",
        nmid = nmid,
        acquirer = acquirer,
        billNumber = addData?.get("01").orEmpty(),
        crcValid = crcValid
    )
}

fun formatQrisAmount(amount: String, currency: String): String {
    if (amount.isBlank()) return ""
    val num = amount.toDoubleOrNull() ?: return amount
    val prefix = if (currency == "360" || currency.isEmpty()) "Rp " else "$currency "
    val whole = num.toLong()
    val frac = kotlin.math.round((num - whole) * 100).toLong()
    val wholeStr = whole.toString().reversed().chunked(3).joinToString(".").reversed()
    return if (frac > 0) "$prefix$wholeStr,${"%02d".format(frac)}" else "$prefix$wholeStr"
}

/** WIFI:S:ssid;T:WPA;P:pass;; -> Triple(ssid, type, pass) */
fun parseWifi(raw: String): Triple<String, String, String> {
    fun f(k: String) = Regex("(?<![A-Za-z])$k:((?:\\\\.|[^;])*)", RegexOption.IGNORE_CASE).find(raw.substring(5))
        ?.groupValues?.get(1)?.replace(Regex("\\\\(.)"), "$1") ?: ""
    return Triple(f("S"), f("T"), f("P"))
}

val shorteners = setOf("bit.ly", "t.co", "tinyurl.com", "goo.gl", "is.gd", "ow.ly", "cutt.ly", "rb.gy", "s.id", "shorturl.at")
fun hostOf(url: String): String = runCatching { URI(url.trim()).host ?: "" }.getOrDefault("")

fun linkWarnings(url: String, en: Boolean): List<String> {
    val w = mutableListOf<String>(); val h = hostOf(url).lowercase()
    if (h.isEmpty()) return listOf(l(en, "Alamat tautan tidak valid", "Invalid link address"))
    if (!url.lowercase().startsWith("https://")) w += l(en, "Tidak memakai HTTPS", "Not using HTTPS")
    if (h in shorteners) w += l(en, "Tautan pemendek: domain tujuan tersembunyi", "Shortened link: real destination is hidden")
    if (Regex("^\\d{1,3}(\\.\\d{1,3}){3}$").matches(h)) w += l(en, "Memakai alamat IP langsung", "Uses a raw IP address")
    if (h.any { it.code > 127 } || h.contains("xn--")) w += l(en, "Domain memuat karakter mirip (homoglyph)", "Domain contains look-alike characters (homoglyph)")
    return w
}

class Act(val label: String, val run: () -> Unit)

fun copyText(ctx: Context, t: String) {
    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("mQR", t))
}
fun shareText(ctx: Context, t: String, mime: String = "text/plain") = runCatching {
    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_TEXT, t), null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }

fun actionsFor(ctx: Context, kind: Kind, raw: String, en: Boolean): List<Act> {
    fun start(i: Intent) = runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    fun view(u: String) = start(Intent(Intent.ACTION_VIEW, Uri.parse(u)))
    val copy = Act(l(en, "Salin", "Copy")) { copyText(ctx, raw) }
    val share = Act(l(en, "Bagikan", "Share")) { shareText(ctx, raw) }
    val body = raw.substringAfter(":")
    return when (kind) {
        Kind.URL -> listOf(Act(l(en, "Buka di Browser", "Open in Browser")) { view(raw.trim()) }, copy, share)
        Kind.PASSKEY -> listOf(Act(l(en, "Gunakan Passkey", "Use Passkey")) {
            val uri = Uri.parse(raw.trim()).normalizeScheme()
            if (start(Intent(Intent.ACTION_VIEW, uri)).isFailure) {
                android.widget.Toast.makeText(ctx, l(en, "Tidak ada aplikasi Passkey/FIDO2 di perangkat ini", "No Passkey/FIDO2 handler on this device"), android.widget.Toast.LENGTH_LONG).show()
            }
        }, copy, share)
        Kind.QRIS -> listOf(Act(l(en, "Salin Kode QRIS", "Copy QRIS Code")) {
            copyText(ctx, raw)
            android.widget.Toast.makeText(ctx, l(en, "Kode QRIS disalin", "QRIS code copied"), android.widget.Toast.LENGTH_SHORT).show()
        }, share)
        Kind.TEXT -> listOf(copy, share, Act(l(en, "Cari di web", "Search web")) { view("https://www.google.com/search?q=" + Uri.encode(raw)) })
        Kind.WIFI -> {
            val (ssid, _, pass) = parseWifi(raw)
            listOf(Act(l(en, "Sambungkan ke WiFi", "Connect to WiFi")) {
                if (Build.VERSION.SDK_INT >= 30) {
                    val s = android.net.wifi.WifiNetworkSuggestion.Builder().setSsid(ssid).apply { if (pass.isNotEmpty()) setWpa2Passphrase(pass) }.build()
                    start(Intent(Settings.ACTION_WIFI_ADD_NETWORKS).putParcelableArrayListExtra(Settings.EXTRA_WIFI_NETWORK_LIST, arrayListOf(s)))
                } else { copyText(ctx, pass); start(Intent(Settings.ACTION_WIFI_SETTINGS)) }
            }, Act(l(en, "Salin Kata Sandi", "Copy Password")) { copyText(ctx, pass) })
        }
        Kind.CONTACT -> listOf(Act(l(en, "Simpan ke Kontak", "Save to Contacts")) {
            val name = Regex("(?:FN:|N:)([^\\n;]+)").find(raw)?.groupValues?.get(1) ?: ""
            val tel = Regex("TEL[^:]*:([^\\n]+)").find(raw)?.groupValues?.get(1)?.trim() ?: ""
            val mail = Regex("EMAIL[^:]*:([^\\n]+)").find(raw)?.groupValues?.get(1)?.trim() ?: ""
            start(Intent(Intent.ACTION_INSERT, android.provider.ContactsContract.Contacts.CONTENT_URI)
                .putExtra(android.provider.ContactsContract.Intents.Insert.NAME, name)
                .putExtra(android.provider.ContactsContract.Intents.Insert.PHONE, tel)
                .putExtra(android.provider.ContactsContract.Intents.Insert.EMAIL, mail))
        }, copy)
        Kind.EMAIL -> listOf(Act(l(en, "Buat Email Baru", "Compose Email")) { view(if (raw.startsWith("mailto:", true)) raw else "mailto:$raw") }, Act(l(en, "Salin Alamat", "Copy Address")) { copyText(ctx, body.removePrefix("mailto:")) })
        Kind.PHONE -> listOf(Act(l(en, "Panggil", "Call")) { start(Intent(Intent.ACTION_DIAL, Uri.parse(raw))) }, copy)
        Kind.SMS -> listOf(Act(l(en, "Buka Pesan Baru", "New Message")) { view(raw.replaceFirst(Regex("^smsto:", RegexOption.IGNORE_CASE), "sms:")) }, Act(l(en, "Salin Nomor", "Copy Number")) { copyText(ctx, body.substringBefore(":")) })
        Kind.GEO -> listOf(Act(l(en, "Buka di Peta", "Open in Maps")) { view(raw) }, Act(l(en, "Salin Koordinat", "Copy Coordinates")) { copyText(ctx, body.substringBefore("?")) })
        Kind.EVENT -> listOf(Act(l(en, "Tambah ke Kalender", "Add to Calendar")) {
            val t = Regex("SUMMARY:([^\\n]+)").find(raw)?.groupValues?.get(1)?.trim() ?: ""
            start(Intent(Intent.ACTION_INSERT, android.provider.CalendarContract.Events.CONTENT_URI).putExtra(android.provider.CalendarContract.Events.TITLE, t))
        }, share)
        Kind.PRODUCT -> listOf(Act(l(en, "Cari Produk di Web", "Search Product")) { view("https://www.google.com/search?q=" + Uri.encode(raw)) }, Act(l(en, "Salin Kode", "Copy Code")) { copyText(ctx, raw) })
    }
}

fun cacheShare(ctx: Context, name: String, write: (OutputStream) -> Unit): Uri {
    val f = File(ctx.cacheDir, "share").apply { mkdirs() }.let { File(it, name) }; f.outputStream().use(write)
    return FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
}

fun saveBitmapToGallery(ctx: Context, bmp: Bitmap, en: Boolean, prefix: String = "mqr_scan", showToast: Boolean = true): Boolean = runCatching {
    val cv = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "${prefix}_${System.currentTimeMillis()}.png")
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/mQR")
    }
    val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) ?: return@runCatching false
    ctx.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } ?: return@runCatching false
    if (showToast) android.widget.Toast.makeText(ctx, l(en, "Gambar tersimpan di galeri", "Image saved to gallery"), android.widget.Toast.LENGTH_SHORT).show()
    true
}.getOrDefault(false)

data class PaymentApp(
    val pkg: String,
    val label: String,
    val icon: Drawable?,
    val supportsImageShare: Boolean,
    val isBank: Boolean = false,
    val shareActivity: String? = null
)

private data class KnownPaymentApp(val pkg: String, val fallback: String, val isBank: Boolean)

private val knownPaymentPackages = listOf(
    // Dompet Digital
    KnownPaymentApp("com.gojek.gopay", "GoPay", false),
    KnownPaymentApp("com.gojek.app", "Gojek", false),
    KnownPaymentApp("id.dana", "DANA", false),
    KnownPaymentApp("com.shopeepay.id", "ShopeePay", false),
    KnownPaymentApp("com.shopee.id", "Shopee", false),
    KnownPaymentApp("ovo.id", "OVO", false),
    KnownPaymentApp("ovo.id.wallet", "OVO", false),
    KnownPaymentApp("com.telkom.mwallet", "LinkAja", false),
    KnownPaymentApp("id.flip", "Flip", false),
    // Bank (Jago paling atas)
    KnownPaymentApp("com.jago.digitalBanking", "Jago", true),
    KnownPaymentApp("id.co.bankbkemobile.digitalbank", "SeaBank", true),
    KnownPaymentApp("com.bca", "BCA mobile", true),
    KnownPaymentApp("com.bca.mybca", "myBCA", true),
    KnownPaymentApp("com.bca.mybca.omni.android", "myBCA", true),
    KnownPaymentApp("com.bcadigital.blu", "blu", true),
    KnownPaymentApp("com.bca.blu", "blu", true),
    KnownPaymentApp("id.bmri.livin", "Livin' by Mandiri", true),
    KnownPaymentApp("id.co.bankmandiri.livin", "Livin' by Mandiri", true),
    KnownPaymentApp("id.co.bri.brimo", "BRImo", true),
    KnownPaymentApp("com.bri.mobilebrimo", "BRImo", true),
    KnownPaymentApp("id.bni.wondr", "wondr by BNI", true),
    KnownPaymentApp("src.com.bni", "BNI Mobile", true),
    KnownPaymentApp("co.id.bankbsi.superapp", "BYOND by BSI", true),
    KnownPaymentApp("id.co.cimbniaga.mobile.android", "OCTO Mobile", true),
    KnownPaymentApp("com.btpn.dc", "Jenius", true)
)

fun installedPaymentApps(ctx: Context): List<PaymentApp> {
    val pm = ctx.packageManager
    val sendProbe = Intent(Intent.ACTION_SEND).setType("image/png")
    val sendActivities = runCatching { pm.queryIntentActivities(sendProbe, PackageManager.MATCH_DEFAULT_ONLY) }
        .getOrDefault(emptyList())
        .groupBy { it.activityInfo.packageName }

    val seen = mutableSetOf<String>()
    val result = mutableListOf<PaymentApp>()
    for ((pkg, fallback, isBank) in knownPaymentPackages) {
        if (!seen.add(pkg)) continue
        val appInfo = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: continue
        val launchable = pm.getLaunchIntentForPackage(pkg) != null
        val handlers = sendActivities[pkg].orEmpty()
        if (!launchable && handlers.isEmpty()) continue
        val label = runCatching { pm.getApplicationLabel(appInfo).toString() }.getOrNull()?.takeIf { it.isNotBlank() } ?: fallback
        val icon = runCatching { pm.getApplicationIcon(appInfo) }.getOrNull()
        val singleAct = if (handlers.size == 1) handlers[0].activityInfo.name else null
        result += PaymentApp(pkg, label, icon, handlers.isNotEmpty(), isBank, singleAct)
    }
    return result
}

fun buildQrisBitmap(raw: String): Bitmap? = runCatching {
    renderQr(qrMatrix(raw, ErrorCorrectionLevel.M), 768, android.graphics.Color.BLACK, null)
}.getOrNull()

fun openQrisChooser(ctx: Context, raw: String, en: Boolean) {
    val bmp = buildQrisBitmap(raw) ?: return
    runCatching {
        val uri = cacheShare(ctx, "qris_pay.png") { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(send, l(en, "Buka QRIS dengan", "Open QRIS with")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

fun openQrisWithApp(ctx: Context, raw: String, app: PaymentApp, en: Boolean) {
    val bmp = buildQrisBitmap(raw)
    if (app.supportsImageShare && bmp != null) {
        val sent = runCatching {
            val uri = cacheShare(ctx, "qris_pay.png") { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION).apply {
                    if (app.shareActivity != null) component = ComponentName(app.pkg, app.shareActivity) else setPackage(app.pkg)
                }.let { ctx.startActivity(it) }
        }.isSuccess
        if (sent) return
    }
    val saved = bmp?.let { saveBitmapToGallery(ctx, it, en, "qris_pay", showToast = false) } == true
    val msg = if (saved) l(en, "QRIS disimpan ke Galeri. Pilih Scan dari Galeri di ${app.label}", "QRIS saved to Gallery. Pick Scan from Gallery in ${app.label}")
    else l(en, "Membuka ${app.label}", "Opening ${app.label}")
    android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_LONG).show()
    runCatching {
        ctx.packageManager.getLaunchIntentForPackage(app.pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let { ctx.startActivity(it) }
    }
}

fun csvOf(items: List<ScanItem>): String {
    val f = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
    return "waktu,format,tipe,isi\n" + items.joinToString("\n") { "${f.format(it.time)},${it.format},${it.kind},\"${it.content.replace("\"", "\"\"")}\"" }
}

// ---------- Pembuat QR ----------
fun qrMatrix(content: String, ec: ErrorCorrectionLevel): BitMatrix =
    QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.ERROR_CORRECTION to ec, EncodeHintType.MARGIN to 2))

fun renderQr(m: BitMatrix, px: Int, fg: Int, logo: Bitmap?): Bitmap {
    val n = m.width; val sc = maxOf(1, px / n); val s = n * sc
    val pix = IntArray(s * s) { if (m[it % s / sc, it / s / sc]) fg else android.graphics.Color.WHITE }
    val b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888).apply { setPixels(pix, 0, s, 0, 0, s, s) }
    if (logo != null) {
        val c = android.graphics.Canvas(b); val w = s * 0.22f; val o = (s - w) / 2f; val pad = s * 0.015f
        c.drawRoundRect(RectF(o - pad, o - pad, o + w + pad, o + w + pad), w / 5, w / 5, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE })
        c.drawBitmap(logo, null, RectF(o, o, o + w, o + w), Paint(Paint.FILTER_BITMAP_FLAG))
    }
    return b
}

fun qrSvg(m: BitMatrix, fg: Int, logo: Bitmap?): String {
    val n = m.width
    val sb = StringBuilder("<svg xmlns=\"http://www.w3.org/2000/svg\" xmlns:xlink=\"http://www.w3.org/1999/xlink\" viewBox=\"0 0 $n $n\" shape-rendering=\"crispEdges\"><rect width=\"$n\" height=\"$n\" fill=\"#fff\"/><path fill=\"#${"%06X".format(fg and 0xFFFFFF)}\" d=\"")
    for (y in 0 until n) for (x in 0 until n) if (m[x, y]) sb.append("M$x,${y}h1v1h-1z")
    sb.append("\"/>")
    logo?.let { val w = n * 0.22; val o = (n - w) / 2; val bo = ByteArrayOutputStream(); it.compress(Bitmap.CompressFormat.PNG, 100, bo)
        sb.append("<rect x=\"${o - .5}\" y=\"${o - .5}\" width=\"${w + 1}\" height=\"${w + 1}\" rx=\"${w / 6}\" fill=\"#fff\"/><image x=\"$o\" y=\"$o\" width=\"$w\" height=\"$w\" xlink:href=\"data:image/png;base64,${Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP)}\"/>") }
    return sb.append("</svg>").toString()
}

// ---------- Pintasan Panel Cepat ----------
class ScanTileService : TileService() {
    override fun onStartListening() { qsTile?.apply { state = Tile.STATE_INACTIVE; updateTile() } }
    override fun onClick() {
        val i = Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_SCAN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        else @Suppress("DEPRECATION") startActivityAndCollapse(i)
    }
}

// ---------- Room ----------
@Entity data class ScanItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val time: Long, val format: String,
    val kind: String, val content: String, val fav: Boolean = false, val created: Boolean = false)

@Dao interface ScanDao {
    @Query("SELECT * FROM ScanItem WHERE created = :created ORDER BY time DESC") fun all(created: Boolean = false): Flow<List<ScanItem>>
    @Insert suspend fun add(i: ScanItem)
    @Delete suspend fun del(i: ScanItem)
    @Delete suspend fun delMany(i: List<ScanItem>)
    @Update suspend fun upd(i: ScanItem)
    @Query("DELETE FROM ScanItem WHERE created = :created") suspend fun clear(created: Boolean = false)
    @Query("DELETE FROM ScanItem WHERE time < :before AND fav = 0 AND created = 0") suspend fun purge(before: Long)
}

@Database(entities = [ScanItem::class], version = 1, exportSchema = false)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): ScanDao
    companion object {
        @Volatile private var i: AppDb? = null
        fun get(c: Context) = i ?: synchronized(this) { i ?: Room.databaseBuilder(c.applicationContext, AppDb::class.java, "mqr.db").build().also { i = it } }
    }
}
