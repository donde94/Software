package fi.poiminnat

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.SuperscriptSpan
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private lateinit var store: Store
    private var notes = mutableListOf<Note>()
    private var filt: String? = null
    private var galleryOnly = false

    private lateinit var input: EditText
    private lateinit var list: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var addBtn: TextView
    private lateinit var galleryBtn: TextView
    private lateinit var filterBar: TextView

    private val fmt = SimpleDateFormat("d.M.yy HH:mm", Locale.getDefault())

    private val scan = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val t = r.data?.getStringExtra(ScanActivity.EXTRA_TEXT)
        if (r.resultCode == Activity.RESULT_OK && !t.isNullOrBlank()) {
            val base = ScanSession.baseText ?: input.text.toString().trim().also { ScanSession.baseText = it }
            input.setText(if (base.isEmpty()) t else "$base\n$t")
            input.setSelection(input.text.length)
            focusInput()
        }
        updateDraftBar()
    }

    private lateinit var draftBar: LinearLayout

    private fun updateDraftBar() {
        draftBar.visibility = if (ScanSession.pages.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun cancelDraft() {
        val base = ScanSession.baseText
        input.setText(base ?: "")
        ScanSession.clear()
        updateDraftBar()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        L.load(this)
        store = Store(this)
        notes = store.notes()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(C.BG)
        }

        // Top bar
        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(8))
        }
        top.addView(TextView(this).apply {
            text = "Notetaker"; textSize = 20f; setTextColor(C.INK)
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        galleryBtn = button(t("★ Galleria", "★ Gallery")) { galleryOnly = !galleryOnly; renderAll(scrollEnd = true) }
        top.addView(galleryBtn)
        top.addView(View(this), LinearLayout.LayoutParams(dp(6), 1))
        top.addView(button("#") { showTags() })
        root.addView(top)
        root.addView(TextView(this).apply {
            text = if (L.fi) "🌐 Kieli · Language" else "🌐 Language"
            textSize = 13f; setTextColor(C.ACCENT); gravity = Gravity.END
            setPadding(dp(16), 0, dp(16), dp(6))
            setOnClickListener { chooseLanguage() }
        }, LinearLayout.LayoutParams(-1, -2))

        filterBar = TextView(this).apply {
            textSize = 13f; setTextColor(C.MARKER_INK)
            background = rounded(C.MARKER, 0, 8)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener { filt = null; galleryOnly = false; renderAll(scrollEnd = true) }
        }
        root.addView(filterBar, LinearLayout.LayoutParams(-1, -2).apply {
            leftMargin = dp(16); rightMargin = dp(16); bottomMargin = dp(4)
        })

        // Notes
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), dp(8))
        }
        scroll = ScrollView(this).apply { isFillViewport = true; addView(list) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        // Composer at the bottom
        val composer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(C.PAPER)
            setPadding(dp(12), dp(8), dp(12), dp(10))
        }
        composer.addView(View(this).apply { setBackgroundColor(C.LINE) }, LinearLayout.LayoutParams(-1, dp(1)))
        input = EditText(this).apply {
            hint = t("Kirjoita lause kirjasta…", "Write a line from a book…")
            textSize = 17f
            setTextColor(C.INK)
            setHintTextColor(C.MUTED)
            typeface = Typeface.SERIF
            background = null
            minLines = 2
            maxLines = 6
            gravity = Gravity.TOP
            addTextChangedListener(watch { addBtn.alpha = if (text.isBlank()) 0.4f else 1f })
        }
        draftBar = LinearLayout(this)
        draftBar.addView(button(t("↩ Takaisin kuvaan", "↩ Back to photo")) {
            scan.launch(Intent(this, ScanActivity::class.java).putExtra(ScanActivity.EXTRA_MODE, "resume"))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        draftBar.addView(View(this), LinearLayout.LayoutParams(dp(8), 1))
        draftBar.addView(button(t("✕ Peru", "✕ Cancel"), fill = C.RED) { cancelDraft() }, LinearLayout.LayoutParams(0, -2, 1f))
        composer.addView(draftBar, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        composer.addView(input)
        val row = LinearLayout(this)
        row.addView(button(t("Kuva", "Photo")) { chooseImage() })
        row.addView(View(this), LinearLayout.LayoutParams(dp(8), 1))
        addBtn = button(t("Lisää", "Add"), dark = true) { addNote() }
        row.addView(addBtn, LinearLayout.LayoutParams(0, -2, 1f))
        composer.addView(row)
        root.addView(composer)

        setContentView(root)
        addBtn.alpha = 0.4f
        updateDraftBar()
        renderAll(scrollEnd = true)
        focusInput()
    }

    private fun watch(f: () -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun afterTextChanged(s: Editable?) = f()
    }

    private fun focusInput() {
        input.requestFocus()
        input.post {
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
                .showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun chooseImage() {
        AlertDialog.Builder(this)
            .setTitle(t("Kuvasta tekstiksi", "Photo to text"))
            .setItems(arrayOf(t("Ota kuva kameralla", "Take a photo"), t("Valitse valmis kuva galleriasta", "Choose from gallery"))) { _, which ->
                ScanSession.clear()
                scan.launch(Intent(this, ScanActivity::class.java)
                    .putExtra(ScanActivity.EXTRA_MODE, if (which == 0) "camera" else "gallery"))
            }
            .show()
    }

    private fun addNote() {
        val t = input.text.toString().trim()
        if (t.isEmpty()) return
        notes.add(Note(System.currentTimeMillis(), t, System.currentTimeMillis()))
        store.saveNotes(notes)
        input.setText("")
        ScanSession.clear()
        updateDraftBar()
        renderAll(scrollEnd = true)
        Toast.makeText(this, t("Lisätty", "Added"), Toast.LENGTH_SHORT).show()
    }

    private fun renderAll(scrollEnd: Boolean = false) {
        galleryBtn.setTextColor(if (galleryOnly) C.WHITE_ON else C.INK)
        galleryBtn.background = rounded(if (galleryOnly) C.GREEN else C.PAPER, if (galleryOnly) 0 else C.LINE, 10)
        val parts = mutableListOf<String>()
        if (galleryOnly) parts.add(t("Galleria", "Gallery"))
        filt?.let { parts.add("#$it") }
        filterBar.visibility = if (parts.isEmpty()) View.GONE else View.VISIBLE
        filterBar.text = t("Näytetään: ", "Showing: ") + parts.joinToString(" + ") + t("   ✕ näytä kaikki", "   ✕ show all")
        renderList()
        if (scrollEnd) scroll.post { scroll.fullScroll(View.FOCUS_DOWN); input.requestFocus() }
    }

    private fun renderList() {
        list.removeAllViews()
        val shown = notes
            .filter { !galleryOnly || it.fav }
            .filter { filt == null || filt in tagsOf(it) }
            .sortedBy { it.ts }
        if (shown.isEmpty()) {
            list.addView(TextView(this).apply {
                text = when {
                    galleryOnly -> t("Galleria on tyhjä. Avaa muistiinpano napauttamalla ja paina vihreää Galleriaan-nappia.", "Gallery is empty. Tap a note and press the green Gallery button.")
                    notes.isEmpty() -> t("Ei vielä muistiinpanoja.\nKirjoita lause alas ja paina Lisää.\n\nNapauta muistiinpanoa muokataksesi sitä.\nLisää aihe halutessasi #-merkillä, esim. #buddhalaisuus.", "No notes yet.\nWrite a line below and tap Add.\n\nTap a note to edit it.\nAdd a topic with #, e.g. #buddhism.")
                    else -> t("Ei osumia.", "No matches.")
                }
                setTextColor(C.MUTED); gravity = Gravity.CENTER; setPadding(0, dp(32), 0, dp(32))
            }, LinearLayout.LayoutParams(-1, -1))
            return
        }
        shown.forEach { n ->
            val sb = SpannableStringBuilder()
            val stamp = (if (n.fav) "★ " else "") + fmt.format(Date(n.ts)) + "  "
            sb.append(stamp)
            sb.setSpan(SuperscriptSpan(), 0, stamp.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(RelativeSizeSpan(0.6f), 0, stamp.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(ForegroundColorSpan(if (n.fav) C.GREEN else C.MUTED), 0, stamp.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            val start = sb.length
            sb.append(n.text)
            TAG.findAll(n.text).forEach { m ->
                sb.setSpan(ForegroundColorSpan(C.ACCENT), start + m.range.first, start + m.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(C.PAPER, 0, 10)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                setOnClickListener { openNote(n) }
            }
            val body = TextView(this).apply {
                text = sb; textSize = 16f; setTextColor(C.INK); typeface = Typeface.SERIF
                setLineSpacing(0f, 1.25f)
                setOnClickListener { openNote(n) }
            }
            card.addView(body)
            if (n.text.length > 220) {
                body.maxLines = 4; body.ellipsize = android.text.TextUtils.TruncateAt.END
                card.addView(TextView(this).apply {
                    text = t("Laajenna", "Expand"); textSize = 12f; setTextColor(C.ACCENT)
                    setPadding(0, dp(6), dp(12), 0)
                    setOnClickListener {
                        val open = body.maxLines == 4
                        body.maxLines = if (open) Int.MAX_VALUE else 4
                        text = if (open) t("Supista", "Collapse") else t("Laajenna", "Expand")
                    }
                })
            }
            list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }
    }

    private fun openNote(n: Note) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }
        box.addView(TextView(this).apply {
            text = fmt.format(Date(n.ts)); textSize = 12f; setTextColor(C.MUTED)
        })
        val edit = EditText(this).apply {
            setText(n.text); textSize = 17f; typeface = Typeface.SERIF; setTextColor(C.INK)
            minLines = 3; gravity = Gravity.TOP
        }
        box.addView(edit)
        val row = LinearLayout(this).apply { setPadding(0, dp(12), 0, 0) }
        box.addView(row)

        val dialog = AlertDialog.Builder(this)
            .setView(ScrollView(this).apply { addView(box) })
            .setNegativeButton(t("Peruuta", "Cancel"), null)
            .setPositiveButton(t("Tallenna", "Save")) { _, _ ->
                val t = edit.text.toString().trim()
                if (t.isNotEmpty() && t != n.text) { n.text = t; store.saveNotes(notes); renderAll() }
            }
            .create()

        var armed = false
        lateinit var del: TextView
        del = button(t("Poista", "Delete"), fill = C.RED) {
            if (!armed) { armed = true; del.text = t("Varmasti?", "Sure?"); return@button }
            notes.removeAll { it.id == n.id }; store.saveNotes(notes); renderAll(); dialog.dismiss()
            Toast.makeText(this, t("Poistettu", "Deleted"), Toast.LENGTH_SHORT).show()
        }
        row.addView(del, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(View(this), LinearLayout.LayoutParams(dp(8), 1))
        row.addView(button(if (n.fav) t("Pois galleriasta", "Remove from gallery") else t("★ Galleriaan", "★ To gallery"), fill = C.GREEN) {
            val t = edit.text.toString().trim()
            if (t.isNotEmpty()) n.text = t
            n.fav = !n.fav; store.saveNotes(notes); renderAll(); dialog.dismiss()
            Toast.makeText(this, if (n.fav) t("Lisätty galleriaan", "Added to gallery") else t("Poistettu galleriasta", "Removed from gallery"), Toast.LENGTH_SHORT).show()
        }, LinearLayout.LayoutParams(0, -2, 1f))
        dialog.show()
    }

    private fun showTags() {
        val counts = notes.flatMap { tagsOf(it) }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }
        if (counts.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle(t("Tagit", "Tags"))
                .setMessage(t("Ei vielä tageja. Kirjoita muistiinpanoon #-merkillä alkava sana, esim. #islam, niin siitä tulee tagi automaattisesti.", "No tags yet. Write a word starting with # in a note, e.g. #islam, and it becomes a tag."))
                .setPositiveButton("OK", null).show()
            return
        }
        val labels = arrayOf(t("Kaikki", "All")) + counts.map { "#${it.key}  (${it.value})" }
        AlertDialog.Builder(this)
            .setTitle(t("Selaa tagin mukaan", "Browse by tag"))
            .setItems(labels) { _, i ->
                filt = if (i == 0) null else counts[i - 1].key
                renderAll(scrollEnd = true)
            }
            .show()
    }

    private fun chooseLanguage() {
        AlertDialog.Builder(this)
            .setTitle("Language")
            .setItems(arrayOf("English", "Suomi")) { _, which ->
                val fi = which == 1
                if (fi != L.fi) { L.set(this, fi); recreate() }
            }
            .show()
    }

    companion object {
        val TAG = Regex("#([\\p{L}\\p{N}_-]+)")
        fun tagsOf(n: Note): Set<String> =
            TAG.findAll(n.text).map { it.groupValues[1].lowercase() }.toSet()
    }
}
