package fi.poiminnat

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.ScaleGestureDetector
import android.graphics.drawable.GradientDrawable
import android.widget.FrameLayout
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File

/** One photographed page and the marker strokes drawn on it. */
class Page(var image: Bitmap) {
    var ink: Bitmap = Bitmap.createBitmap(image.width, image.height, Bitmap.Config.ARGB_8888)
    var hasInk = false

    private val undoStack = ArrayDeque<Any>()
    private val redoStack = ArrayDeque<Any>()
    private object Rot
    private class Img(val image: Bitmap, val ink: Bitmap)
    val canUndo get() = undoStack.isNotEmpty()
    val canRedo get() = redoStack.isNotEmpty()

    private fun snap(): Bitmap = ink.extractAlpha()
    private fun restore(a: Bitmap) {
        ink.eraseColor(Color.TRANSPARENT)
        Canvas(ink).drawBitmap(a, 0f, 0f, Paint().apply { color = Color.parseColor("#FFE600") })
        hasInk = inkBounds() != null
    }
    private fun push(stack: ArrayDeque<Any>, v: Any) { stack.addLast(v); if (stack.size > 15) stack.removeFirst() }

    /** Call before every change to the marker strokes. */
    fun record() { push(undoStack, snap()); redoStack.clear() }

    fun undo() {
        val x = undoStack.removeLastOrNull() ?: return
        when {
            x === Rot -> { turn(270f); push(redoStack, Rot) }
            x is Img -> { push(redoStack, Img(image, ink)); image = x.image; ink = x.ink; hasInk = inkBounds() != null }
            else -> { push(redoStack, snap()); restore(x as Bitmap) }
        }
    }

    fun redo() {
        val x = redoStack.removeLastOrNull() ?: return
        when {
            x === Rot -> { turn(90f); push(undoStack, Rot) }
            x is Img -> { push(undoStack, Img(image, ink)); image = x.image; ink = x.ink; hasInk = inkBounds() != null }
            else -> { push(undoStack, snap()); restore(x as Bitmap) }
        }
    }

    /** Straightens the four-cornered area (top-left, top-right, bottom-right, bottom-left) into a flat page. */
    fun warp(q: FloatArray) {
        fun len(a: Int, b: Int) = Math.hypot((q[a] - q[b]).toDouble(), (q[a + 1] - q[b + 1]).toDouble()).toFloat()
        val w = maxOf(len(0, 2), len(6, 4)).toInt().coerceIn(50, 4000)
        val h = maxOf(len(0, 6), len(2, 4)).toInt().coerceIn(50, 4000)
        val m = Matrix()
        if (!m.setPolyToPoly(q, 0, floatArrayOf(0f, 0f, w.toFloat(), 0f, w.toFloat(), h.toFloat(), 0f, h.toFloat()), 0, 4)) return
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(image, m, Paint().apply { isFilterBitmap = true; isAntiAlias = true })
        val outInk = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(outInk).drawBitmap(ink, m, Paint())
        push(undoStack, Img(image, ink)); redoStack.clear()
        image = out; ink = outInk; hasInk = inkBounds() != null
    }

    fun rotate90() { push(undoStack, Rot); redoStack.clear(); turn(90f) }

    private fun turn(deg: Float) {
        val m = Matrix().apply { postRotate(deg) }
        image = Bitmap.createBitmap(image, 0, 0, image.width, image.height, m, true)
        ink = Bitmap.createBitmap(ink, 0, 0, ink.width, ink.height, m, true).copy(Bitmap.Config.ARGB_8888, true)
    }

    /** Bounding box of all marker strokes, or null when nothing is drawn. */
    fun inkBounds(): Rect? {
        val w = ink.width; val h = ink.height
        val px = IntArray(w * h); ink.getPixels(px, 0, w, 0, 0, w, h)
        var l = w; var t = h; var r = -1; var b = -1
        for (y in 0 until h) { val row = y * w
            for (x in 0 until w) if (px[row + x] ushr 24 != 0) {
                if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > b) b = y
            }
        }
        return if (r < 0) null else Rect(l, t, r + 1, b + 1)
    }

    fun fillRect(r: RectF) {
        val p = Paint().apply { color = Color.parseColor("#FFE600"); style = Paint.Style.FILL }
        record(); Canvas(ink).drawRect(r, p); hasInk = true
    }

    fun clearInk() { record(); ink.eraseColor(Color.TRANSPARENT); hasInk = false }

    /** True when the marker covers at least 40 % of sample points inside the box. */
    fun covered(r: Rect): Boolean {
        var hit = 0; var total = 0
        for (i in 1..5) for (j in 1..3) {
            val x = (r.left + r.width() * i / 6).coerceIn(0, ink.width - 1)
            val y = (r.top + r.height() * j / 4).coerceIn(0, ink.height - 1)
            total++
            if (Color.alpha(ink.getPixel(x, y)) > 0) hit++
        }
        return hit * 10 >= total * 4
    }
}

/** Pages stay here until the note is added or cancelled, so you can go back to the photo. */
object ScanSession {
    val pages = mutableListOf<Page>()
    var cur = 0
    var baseText: String? = null
    fun clear() { pages.clear(); cur = 0; baseText = null }
}

class ScanActivity : ComponentActivity() {
    companion object {
        const val EXTRA_TEXT = "text"; const val EXTRA_MODE = "mode"
        val HYPHENS = setOf('-', '\u2010', '\u2011', '\u00AC', '\u00AD', '\u2013')
    }

    private val pages get() = ScanSession.pages
    private var cur: Int
        get() = ScanSession.cur
        set(v) { ScanSession.cur = v }

    private lateinit var marker: MarkerView
    private lateinit var status: TextView
    private lateinit var readBtn: TextView
    private lateinit var pageLabel: TextView
    private lateinit var pageTools: LinearLayout
    private lateinit var penBtn: TextView
    private var photoUri: Uri? = null

    private val takePicture = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) photoUri?.let { addPages(listOf(it)) }
    }
    private val pickImages = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) addPages(uris)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        L.load(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(C.BG)
            setPadding(dp(16), dp(12), dp(16), dp(16))
        }
        root.addView(TextView(this).apply {
            text = t("Lisää yksi tai useampi sivu. Zoomaa nipistämällä ja siirrä kuvaa sormella. Vino kuva? ◇ Suorista: vedä kulmat sivun kulmiin ja paina ✓. Paina ✏️-nappia ja vedä keltaisella tussilla haluamasi kohdan yli, tai valitse ▭ Alue ja säädä laatikko kulmista. Jos sivulla ei ole tussia, koko sivu luetaan. Sivujen tekstit yhdistetään yhdeksi muistiinpanoksi.", "Add one or more pages. Pinch to zoom, drag to move. Tilted photo? ◇ Straighten: drag the corners to the page corners and tap ✓. Tap ✏️ and highlight what you want in yellow, or use ▭ Area and drag its corners. Pages without highlight are read whole. All pages become one note.")
            textSize = 13f; setTextColor(C.MUTED)
        })

        val addRow = LinearLayout(this)
        addRow.addView(button("✕") { setResult(Activity.RESULT_CANCELED); finish() })
        addRow.addView(gap())
        addRow.addView(button(t("+ Kamera", "+ Camera")) { openCamera() }, weight())
        addRow.addView(gap())
        addRow.addView(button(t("+ Galleria", "+ Gallery")) { pickImages.launch("image/*") }, weight())
        root.addView(addRow, top(10))

        marker = MarkerView(this) { updateUi() }
        marker.onWarp = { updateUi() }
        val stage = FrameLayout(this)
        stage.addView(marker, FrameLayout.LayoutParams(-1, -1))
        penBtn = TextView(this).apply {
            text = "✏️"; textSize = 22f; gravity = Gravity.CENTER
            elevation = dp(4).toFloat()
            setOnClickListener { marker.pen = !marker.pen; updateUi() }
        }
        stage.addView(penBtn, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM or Gravity.END).apply {
            rightMargin = dp(12); bottomMargin = dp(12)
        })
        root.addView(stage, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(10) })

        pageTools = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val nav = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        nav.addView(button("◀") { if (cur > 0) { cur--; show() } })
        pageLabel = TextView(this).apply { textSize = 14f; setTextColor(C.INK); gravity = Gravity.CENTER }
        nav.addView(pageLabel, weight())
        nav.addView(button("▶") { if (cur < pages.size - 1) { cur++; show() } })
        pageTools.addView(nav, top(8))
        val shape = LinearLayout(this)
        shape.addView(button(t("▭ Alue", "▭ Area")) { marker.startRect() }, weight())
        shape.addView(gap())
        shape.addView(button(t("◇ Suorista", "◇ Straighten")) { marker.startQuad() }, weight())
        pageTools.addView(shape, top(8))
        val tools = LinearLayout(this)
        tools.addView(button("↶") { pages.getOrNull(cur)?.let { it.undo(); show() } })
        tools.addView(gap())
        tools.addView(button("↷") { pages.getOrNull(cur)?.let { it.redo(); show() } })
        tools.addView(gap())
        tools.addView(button("↻ 90°") { pages.getOrNull(cur)?.let { it.rotate90(); show() } }, weight())
        tools.addView(gap())
        tools.addView(button(t("Pyyhi", "Clear")) { pages.getOrNull(cur)?.let { it.clearInk(); show() } }, weight())
        tools.addView(gap())
        tools.addView(button(t("✕ Sivu", "✕ Page")) {
            if (pages.isNotEmpty()) { pages.removeAt(cur); cur = cur.coerceAtMost(pages.size - 1).coerceAtLeast(0); show() }
        }, weight())
        pageTools.addView(tools, top(8))
        root.addView(pageTools)

        status = TextView(this).apply { textSize = 13f; setTextColor(C.MUTED); setPadding(0, dp(6), 0, dp(6)) }
        root.addView(status)
        readBtn = button(t("Lue", "Read"), dark = true) { recognizeAll() }
        root.addView(readBtn, LinearLayout.LayoutParams(-1, -2))
        setContentView(root)
        show()
        if (savedInstanceState == null && intent.getStringExtra(EXTRA_MODE) != "resume") {
            if (intent.getStringExtra(EXTRA_MODE) == "gallery") pickImages.launch("image/*") else openCamera()
        }
    }

    private fun weight() = LinearLayout.LayoutParams(0, -2, 1f)
    private fun gap() = View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(8), 1) }
    private fun top(m: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(m) }

    private fun show() {
        marker.page = pages.getOrNull(cur)
        updateUi()
    }

    private fun updateUi() {
        val has = pages.isNotEmpty()
        pageTools.visibility = if (has) View.VISIBLE else View.GONE
        penBtn.visibility = if (has) View.VISIBLE else View.GONE
        penBtn.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (marker.pen) C.MARKER else C.PAPER)
            setStroke(dp(if (marker.pen) 0 else 1), C.LINE)
        }
        readBtn.visibility = if (has) View.VISIBLE else View.GONE
        pageLabel.text = if (has) t("Sivu ${cur + 1} / ${pages.size}", "Page ${cur + 1} / ${pages.size}") else ""
        readBtn.text = when {
            pages.size > 1 -> t("Lue ${pages.size} sivua yhdeksi muistiinpanoksi", "Read ${pages.size} pages into one note")
            pages.firstOrNull()?.hasInk == true -> t("Lue korostettu teksti", "Read highlighted text")
            else -> t("Lue koko kuva", "Read whole page")
        }
    }

    private fun openCamera() {
        val dir = File(cacheDir, "photos").apply { mkdirs() }
        val f = File(dir, "page_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(this, "fi.poiminnat.files", f)
        photoUri = uri
        try { takePicture.launch(uri) } catch (e: Exception) { status.text = t("Kameraa ei voitu avata. Valitse kuva galleriasta.", "Could not open the camera. Pick a photo from the gallery.") }
    }

    private fun addPages(uris: List<Uri>) {
        var failed = 0
        uris.forEach { uri ->
            try { pages.add(Page(decode(uri))) } catch (e: Exception) { failed++ }
        }
        if (pages.isNotEmpty()) cur = pages.size - 1
        status.text = if (failed > 0) t("$failed kuvaa ei voitu avata.", "Could not open $failed image(s).") else ""
        show()
    }

    private fun decode(uri: Uri): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2400) sample *= 2
        val bmp = contentResolver.openInputStream(uri)!!.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        }!!
        val rot = contentResolver.openInputStream(uri)!!.use {
            when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }
        if (rot == 0f) return bmp
        val m = Matrix().apply { postRotate(rot) }
        return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
    }

    private fun linesOf(page: Page, result: Text, img: Bitmap, ox: Int, oy: Int, f: Float): List<String> {
        val lines = mutableListOf<String>()
        // Lone hyphens are often read as their own block at the right edge of the page.
        val dashes = result.textBlocks.flatMap { it.lines }.flatMap { it.elements }
            .filter { e -> e.text.isNotEmpty() && e.text.all { it in HYPHENS } }
            .mapNotNull { it.boundingBox }
        result.textBlocks.forEach { b ->
            b.lines.forEach { l ->
                val els = l.elements
                if (els.all { e -> e.text.all { it in HYPHENS } }) return@forEach
                val kept = if (!page.hasInk) els else {
                    val out = mutableListOf<Text.Element>()
                    els.forEach { e ->
                        val box = e.boundingBox
                        val lone = e.text.all { it in HYPHENS }
                        // A hyphen right after a kept word belongs to it even if the marker missed it.
                        if (lone && out.isNotEmpty() && out.last() === els.getOrNull(els.indexOf(e) - 1)) out.add(e)
                        else if (box != null && page.covered(Rect((box.left / f).toInt() + ox, (box.top / f).toInt() + oy,
                                (box.right / f).toInt() + ox, (box.bottom / f).toInt() + oy))) out.add(e)
                    }
                    out
                }
                if (kept.isEmpty()) return@forEach
                var text = kept.joinToString(" ") { it.text }
                // The line text keeps a line-end hyphen even when no word element contains it.
                if (kept.last() === els.last() && text.last() !in HYPHENS && l.text.trimEnd().lastOrNull() in HYPHENS) text += "-"
                // The recognizer often drops a hyphen at the end of a line: look for it in the photo.
                val last = kept.last()
                if (last === els.last() && text.last() !in HYPHENS && text.last().isLetter()) {
                    last.boundingBox?.let { lb ->
                        val h = lb.height()
                        val near = dashes.any { d ->
                            d.centerY() in lb.top..lb.bottom && d.left >= lb.right - h / 2 && d.left <= lb.right + h * 2
                        }
                        if (near || hyphenAfter(img, lb)) text += "-"
                    }
                }
                lines.add(text)
            }
        }
        return lines
    }

    /**
     * True when the word ends in a hyphen in the photo. The recognizer often leaves a line-end hyphen
     * out of the text even when it is inside the word box, so look at the pixels: a hyphen is the
     * rightmost few columns of ink, thin and in the middle of the lowercase letters.
     */
    private fun hyphenAfter(img: Bitmap, box: Rect): Boolean {
        val h = box.height(); if (h < 8) return false
        fun lum(c: Int) = (Color.red(c) * 3 + Color.green(c) * 6 + Color.blue(c)) / 10
        val bx0 = box.left.coerceAtLeast(0); val bx1 = box.right.coerceAtMost(img.width)
        val top = (box.top - h / 4).coerceAtLeast(0); val bot = (box.bottom + h / 4).coerceAtMost(img.height)
        if (bx1 - bx0 < 4 || bot - top < 8) return false
        // Ink and paper brightness from the word itself.
        val samples = mutableListOf<Int>()
        val stepX = maxOf(1, (bx1 - bx0) / 40); val stepY = maxOf(1, h / 20)
        for (y in box.top.coerceAtLeast(0) until box.bottom.coerceAtMost(img.height) step stepY)
            for (x in bx0 until bx1 step stepX) samples.add(lum(img.getPixel(x, y)))
        if (samples.size < 20) return false
        samples.sort()
        val ink = samples[samples.size / 10]; val paper = samples[samples.size * 9 / 10]
        if (paper - ink < 30) return false
        val thr = (ink + paper) / 2
        val x0 = (box.left + box.width() / 2).coerceAtLeast(0)
        val x1 = (box.right + h * 4 / 5).coerceAtMost(img.width)
        val w = x1 - x0; val rows = bot - top
        val dark = Array(w) { BooleanArray(rows) }
        val prof = IntArray(rows)
        for (x in 0 until w) for (y in 0 until rows) {
            if (lum(img.getPixel(x0 + x, top + y)) < thr) { dark[x][y] = true; prof[y]++ }
        }
        // Lowercase letter band (x-height) from the row profile.
        val m = prof.maxOrNull() ?: return false
        if (m == 0) return false
        val xt = prof.indexOfFirst { it >= m * 0.4 }; val xb = prof.indexOfLast { it >= m * 0.4 }
        val xh = xb - xt + 1; if (xh < 4) return false
        var x = w - 1
        while (x >= 0 && dark[x].none { it }) x--
        var n = 0
        while (x >= 0) {
            val lo = dark[x].indexOfFirst { it }; if (lo < 0) break
            val hi = dark[x].indexOfLast { it }
            val cen = ((lo + hi) / 2f - xt) / xh
            if (hi - lo + 1 <= xh * 0.5f && cen in 0.15f..0.9f) { n++; x-- } else break
        }
        return n >= xh * 0.35f
    }

    private fun recognizeAll() {
        if (pages.isEmpty()) return
        readBtn.isEnabled = false
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val all = mutableListOf<String>()
        val snapshot = pages.toList()
        fun step(i: Int) {
            if (i >= snapshot.size) {
                status.text = t("Korjataan oikeinkirjoitusta…", "Fixing spelling…")
                Speller(this).fix(all) { text ->
                    readBtn.isEnabled = true
                    if (text.isBlank()) {
                        status.text = t("Tekstiä ei löytynyt. Vedä tussi tarkemmin sanojen päälle tai käännä kuva oikein päin.", "No text found. Highlight the words more precisely or rotate the photo upright.")
                    } else {
                        setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_TEXT, text))
                        finish()
                    }
                }
                return
            }
            status.text = t("Luetaan sivua ${i + 1} / ${snapshot.size}…", "Reading page ${i + 1} / ${snapshot.size}…")
            val p = snapshot[i]
            // Crop to the marked area and enlarge it: small text is read far more accurately.
            var img = p.image; var ox = 0; var oy = 0; var f = 1f
            val ib = if (p.hasInk) p.inkBounds() else null
            if (ib != null) {
                val m = maxOf(ib.width(), ib.height()) / 20 + 10
                val r = Rect((ib.left - m).coerceAtLeast(0), (ib.top - m).coerceAtLeast(0),
                    (ib.right + m).coerceAtMost(img.width), (ib.bottom + m).coerceAtMost(img.height))
                ox = r.left; oy = r.top
                f = (2000f / maxOf(r.width(), r.height())).coerceIn(1f, 3f)
                val crop = Bitmap.createBitmap(img, r.left, r.top, r.width(), r.height())
                img = if (f > 1f) Bitmap.createScaledBitmap(crop, (r.width() * f).toInt(), (r.height() * f).toInt(), true) else crop
            }
            recognizer.process(InputImage.fromBitmap(img, 0))
                .addOnSuccessListener { all.addAll(linesOf(p, it, img, ox, oy, f)); step(i + 1) }
                .addOnFailureListener {
                    readBtn.isEnabled = true
                    status.text = t("Sivun ${i + 1} lukeminen epäonnistui. Yritä uudelleen.", "Could not read page ${i + 1}. Try again.")
                }
        }
        step(0)
    }

    private fun joinLines(lines: List<String>): String {
        val sb = StringBuilder()
        lines.map { it.trim() }.filter { it.isNotEmpty() }.forEach { l ->
            if (sb.isEmpty()) sb.append(l)
            else if (sb.isNotEmpty() && sb.last() in HYPHENS && sb.length > 1 && sb[sb.length - 2].isLetter() && l.first().isLetter()) {
                sb.setLength(sb.length - 1); sb.append(l)
            }
            else sb.append(' ').append(l)
        }
        return sb.toString()
    }
}

class MarkerView(ctx: Context, private val onInk: () -> Unit) : View(ctx) {
    var page: Page? = null
        set(v) { field = v; zoom = 1f; panX = 0f; panY = 0f; rect = null; quad = null; invalidate() }

    /** Four corners in image coordinates while the straighten tool is active. */
    private var quad: FloatArray? = null
    private var quadDrag = -1
    var onWarp: () -> Unit = {}

    fun startQuad() {
        val p = page ?: return
        rect = null
        val w = p.image.width.toFloat(); val h = p.image.height.toFloat()
        val mx = w * 0.12f; val my = h * 0.12f
        quad = floatArrayOf(mx, my, w - mx, my, w - mx, h - my, mx, h - my)
        zoom = 1f; panX = 0f; panY = 0f
        invalidate()
    }

    /** When true one finger draws with the marker; otherwise one finger moves the image. */
    var pen = false

    private var zoom = 1f
    private var panX = 0f
    private var panY = 0f
    private val dst = RectF()
    private var scale = 1f
    private var lastX = 0f
    private var lastY = 0f
    private var multi = false
    private var strokeMoves = 0

    private var rect: RectF? = null
    private var drag = 0 // 0 none, 1-4 corners, 5 move
    private val okBtn = RectF()
    private val noBtn = RectF()
    private val d = resources.displayMetrics.density

    private val inkPaint = Paint().apply {
        color = Color.parseColor("#FFE600")
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; isAntiAlias = true
    }
    private val overlay = Paint().apply { alpha = 120; isFilterBitmap = true }
    private val imgPaint = Paint().apply { isFilterBitmap = true }
    private val boxFill = Paint().apply { color = Color.argb(60, 255, 230, 0) }
    private val boxEdge = Paint().apply { color = Color.parseColor("#1F2328"); style = Paint.Style.STROKE; strokeWidth = 2 * d; isAntiAlias = true }
    private val handle = Paint().apply { color = Color.WHITE; isAntiAlias = true }
    private val okPaint = Paint().apply { color = Color.parseColor("#2E7D32"); isAntiAlias = true }
    private val noPaint = Paint().apply { color = Color.parseColor("#C62828"); isAntiAlias = true }
    private val iconPaint = Paint().apply { color = Color.WHITE; textSize = 20 * d; textAlign = Paint.Align.CENTER; isAntiAlias = true; isFakeBoldText = true }

    private var focusX = 0f
    private var focusY = 0f
    private val scaler = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(g: ScaleGestureDetector): Boolean { focusX = g.focusX; focusY = g.focusY; return true }
        override fun onScale(g: ScaleGestureDetector): Boolean {
            val p = page ?: return false
            layoutImage(p.image)
            // Keep the image point under the fingers in place while zooming and moving.
            val ix = (focusX - dst.left) / scale; val iy = (focusY - dst.top) / scale
            zoom = (zoom * g.scaleFactor).coerceIn(1f, 8f)
            layoutImage(p.image)
            panX += g.focusX - (dst.left + ix * scale)
            panY += g.focusY - (dst.top + iy * scale)
            focusX = g.focusX; focusY = g.focusY
            invalidate()
            return true
        }
    })

    fun startRect() {
        val p = page ?: return
        quad = null
        layoutImage(p.image)
        val cx = (width / 2f - dst.left) / scale; val cy = (height / 2f - dst.top) / scale
        val hw = width / 3f / scale; val hh = height / 8f / scale
        rect = RectF(cx - hw, cy - hh, cx + hw, cy + hh).apply {
            intersect(0f, 0f, p.image.width.toFloat(), p.image.height.toFloat())
        }
        invalidate()
    }

    private fun layoutImage(b: Bitmap) {
        scale = minOf(width / b.width.toFloat(), height / b.height.toFloat()) * zoom
        val w = b.width * scale; val h = b.height * scale
        val maxX = maxOf(0f, (w - width) / 2); val maxY = maxOf(0f, (h - height) / 2)
        panX = panX.coerceIn(-maxX, maxX); panY = panY.coerceIn(-maxY, maxY)
        val left = (width - w) / 2 + panX; val top = (height - h) / 2 + panY
        dst.set(left, top, left + w, top + h)
    }

    private fun sx(x: Float) = dst.left + x * scale
    private fun sy(y: Float) = dst.top + y * scale

    override fun onDraw(c: Canvas) {
        val p = page ?: return
        layoutImage(p.image)
        c.drawBitmap(p.image, null, dst, imgPaint)
        c.drawBitmap(p.ink, null, dst, overlay)

        quad?.let { q ->
            val path = android.graphics.Path().apply {
                moveTo(sx(q[0]), sy(q[1])); lineTo(sx(q[2]), sy(q[3])); lineTo(sx(q[4]), sy(q[5])); lineTo(sx(q[6]), sy(q[7])); close()
            }
            c.drawPath(path, boxFill); c.drawPath(path, boxEdge)
            for (k in 0 until 4) {
                c.drawCircle(sx(q[k * 2]), sy(q[k * 2 + 1]), 11 * d, handle)
                c.drawCircle(sx(q[k * 2]), sy(q[k * 2 + 1]), 11 * d, boxEdge)
            }
            val bs = 44 * d
            val cx = width / 2f; val by = height - bs - 12 * d
            okBtn.set(cx + 6 * d, by, cx + 6 * d + bs, by + bs)
            noBtn.set(cx - 6 * d - bs, by, cx - 6 * d, by + bs)
            c.drawOval(okBtn, okPaint); c.drawOval(noBtn, noPaint)
            val ty = (iconPaint.descent() + iconPaint.ascent()) / 2
            c.drawText("✓", okBtn.centerX(), okBtn.centerY() - ty, iconPaint)
            c.drawText("✕", noBtn.centerX(), noBtn.centerY() - ty, iconPaint)
            return
        }
        val r = rect ?: return
        val sr = RectF(sx(r.left), sy(r.top), sx(r.right), sy(r.bottom))
        c.drawRect(sr, boxFill)
        c.drawRect(sr, boxEdge)
        val hr = 9 * d
        listOf(sr.left to sr.top, sr.right to sr.top, sr.left to sr.bottom, sr.right to sr.bottom).forEach { (x, y) ->
            c.drawCircle(x, y, hr, handle); c.drawCircle(x, y, hr, boxEdge)
        }
        val bs = 40 * d
        val by = if (sr.top - bs - 8 * d > 0) sr.top - bs - 8 * d else sr.top + 8 * d
        okBtn.set(sr.right - bs, by, sr.right, by + bs)
        noBtn.set(sr.right - 2 * bs - 8 * d, by, sr.right - bs - 8 * d, by + bs)
        c.drawOval(okBtn, okPaint); c.drawOval(noBtn, noPaint)
        val ty = (iconPaint.descent() + iconPaint.ascent()) / 2
        c.drawText("✓", okBtn.centerX(), okBtn.centerY() - ty, iconPaint)
        c.drawText("✕", noBtn.centerX(), noBtn.centerY() - ty, iconPaint)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val p = page ?: return false
        parent.requestDisallowInterceptTouchEvent(true)
        scaler.onTouchEvent(e)

        // Two fingers: pinch to zoom and move. A stroke that was just started is taken back.
        if (e.pointerCount >= 2) {
            if (!multi && pen && strokeMoves in 0..6 && p.canUndo) { p.undo(); onInk() }
            multi = true; strokeMoves = -1
            return true
        }
        if (multi) {
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) multi = false
            return true
        }
        layoutImage(p.image)
        val ix = (e.x - dst.left) / scale
        val iy = (e.y - dst.top) / scale

        val q = quad
        if (q != null) {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (okBtn.contains(e.x, e.y)) { p.warp(q); quad = null; zoom = 1f; panX = 0f; panY = 0f; onWarp(); invalidate(); return true }
                    if (noBtn.contains(e.x, e.y)) { quad = null; invalidate(); return true }
                    quadDrag = (0 until 4).minByOrNull { k ->
                        Math.hypot((e.x - sx(q[k * 2])).toDouble(), (e.y - sy(q[k * 2 + 1])).toDouble())
                    }?.takeIf { k -> Math.hypot((e.x - sx(q[k * 2])).toDouble(), (e.y - sy(q[k * 2 + 1])).toDouble()) < 40 * d } ?: -1
                    lastX = e.x; lastY = e.y
                }
                MotionEvent.ACTION_MOVE -> {
                    if (quadDrag >= 0) {
                        q[quadDrag * 2] = ix.coerceIn(0f, p.image.width.toFloat())
                        q[quadDrag * 2 + 1] = iy.coerceIn(0f, p.image.height.toFloat())
                    } else { panX += e.x - lastX; panY += e.y - lastY; lastX = e.x; lastY = e.y }
                    invalidate()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> quadDrag = -1
            }
            return true
        }

        val r = rect
        if (r != null) {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (okBtn.contains(e.x, e.y)) { p.fillRect(r); rect = null; onInk(); invalidate(); return true }
                    if (noBtn.contains(e.x, e.y)) { rect = null; invalidate(); return true }
                    val tol = 28 * d
                    fun near(x: Float, y: Float) = Math.hypot((e.x - sx(x)).toDouble(), (e.y - sy(y)).toDouble()) < tol
                    drag = when {
                        near(r.left, r.top) -> 1; near(r.right, r.top) -> 2
                        near(r.left, r.bottom) -> 3; near(r.right, r.bottom) -> 4
                        r.contains(ix, iy) -> 5; else -> 6
                    }
                    lastX = if (drag == 6) e.x else ix; lastY = if (drag == 6) e.y else iy
                }
                MotionEvent.ACTION_MOVE -> {
                    when (drag) {
                        1 -> { r.left = minOf(ix, r.right - 10); r.top = minOf(iy, r.bottom - 10) }
                        2 -> { r.right = maxOf(ix, r.left + 10); r.top = minOf(iy, r.bottom - 10) }
                        3 -> { r.left = minOf(ix, r.right - 10); r.bottom = maxOf(iy, r.top + 10) }
                        4 -> { r.right = maxOf(ix, r.left + 10); r.bottom = maxOf(iy, r.top + 10) }
                        5 -> r.offset(ix - lastX, iy - lastY)
                        6 -> { panX += e.x - lastX; panY += e.y - lastY }
                    }
                    if (drag == 6) { lastX = e.x; lastY = e.y } else { lastX = ix; lastY = iy }
                    invalidate()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> drag = 0
            }
            return true
        }

        if (!pen) {
            // One finger moves the image.
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { lastX = e.x; lastY = e.y }
                MotionEvent.ACTION_MOVE -> { panX += e.x - lastX; panY += e.y - lastY; lastX = e.x; lastY = e.y; invalidate() }
            }
            return true
        }

        // Pen: one finger draws with the marker.
        val ic = Canvas(p.ink)
        inkPaint.strokeWidth = maxOf(p.ink.width, p.ink.height) / 40f / zoom.coerceAtMost(3f)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { p.record(); strokeMoves = 0; lastX = ix; lastY = iy; ic.drawPoint(ix, iy, inkPaint) }
            MotionEvent.ACTION_MOVE -> { strokeMoves++; ic.drawLine(lastX, lastY, ix, iy, inkPaint); lastX = ix; lastY = iy }
        }
        if (!p.hasInk && e.actionMasked != MotionEvent.ACTION_UP) { p.hasInk = true; onInk() }
        invalidate()
        return true
    }
}
