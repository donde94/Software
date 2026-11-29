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

    private val fmt = SimpleDateFormat("d.M.yy HH:mm", Locale("fi"))

    private val scan = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val t = r.data?.getStringExtra(ScanActivity.EXTRA_TEXT)
        if (r.resultCode == Activity.RESULT_OK && !t.isNullOrBlank()) {
            val cur = input.text.toString().trim()
            input.setText(if (cur.isEmpty()) t else "$cur\n$t")
            input.setSelection(input.text.length)
            focusInput()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
            text = "Lainaamo"; textSize = 20f; setTextColor(C.INK)
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        galleryBtn = button("★ Galleria") { galleryOnly = !galleryOnly; renderAll(scrollEnd = true) }
        top.addView(galleryBtn)
        top.addView(View(this), LinearLayout.LayoutParams(dp(6), 1))
        top.addView(button("#") { showTags() })
        root.addView(top)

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
            hint = "Kirjoita lause kirjasta…"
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
        composer.addView(input)
        val row = LinearLayout(this)
        row.addView(button("Kuva") { chooseImage() })
        row.addView(View(this), LinearLayout.LayoutParams(dp(8), 1))
        addBtn = button("Lisää", dark = true) { addNote() }
        row.addView(addBtn, LinearLayout.LayoutParams(0, -2, 1f))
        composer.addView(row)
        root.addView(composer)

        setContentView(root)
        addBtn.alpha = 0.4f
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
            .setTitle("Kuvasta tekstiksi")
            .setItems(arrayOf("Ota kuva kameralla", "Valitse valmis kuva galleriasta")) { _, which ->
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
        renderAll(scrollEnd = true)
        Toast.makeText(this, "Lisätty", Toast.LENGTH_SHORT).show()
    }

    private fun renderAll(scrollEnd: Boolean = false) {
        galleryBtn.setTextColor(if (galleryOnly) C.WHITE_ON else C.INK)
        galleryBtn.background = rounded(if (galleryOnly) C.GREEN else C.PAPER, if (galleryOnly) 0 else C.LINE, 10)
        val parts = mutableListOf<String>()
        if (galleryOnly) parts.add("Galleria")
        filt?.let { parts.add("#$it") }
        filterBar.visibility = if (parts.isEmpty()) View.GONE else View.VISIBLE
        filterBar.text = "Näytetään: " + parts.joinToString(" + ") + "   ✕ näytä kaikki"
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
                    galleryOnly -> "Galleria on tyhjä. Avaa muistiinpano napauttamalla ja paina vihreää Galleriaan-nappia."
                    notes.isEmpty() -> "Ei vielä muistiinpanoja.\nKirjoita lause alas ja paina Lisää.\n\nNapauta muistiinpanoa muokataksesi sitä.\nLisää aihe halutessasi #-merkillä, esim. #buddhalaisuus."
                    else -> "Ei osumia."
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
            list.addView(TextView(this).apply {
                text = sb; textSize = 16f; setTextColor(C.INK); typeface = Typeface.SERIF
                setLineSpacing(0f, 1.25f)
                setPadding(dp(2), dp(12), dp(2), dp(12))
                setOnClickListener { openNote(n) }
            })
            list.addView(View(this).apply { setBackgroundColor(C.LINE) }, LinearLayout.LayoutParams(-1, dp(1)))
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
            .setNegativeButton("Peruuta", null)
            .setPositiveButton("Tallenna") { _, _ ->
                val t = edit.text.toString().trim()
                if (t.isNotEmpty() && t != n.text) { n.text = t; store.saveNotes(notes); renderAll() }
            }
            .create()

        var armed = false
        lateinit var del: TextView
        del = button("Poista", fill = C.RED) {
            if (!armed) { armed = true; del.text = "Varmasti?"; return@button }
            notes.removeAll { it.id == n.id }; store.saveNotes(notes); renderAll(); dialog.dismiss()
            Toast.makeText(this, "Poistettu", Toast.LENGTH_SHORT).show()
        }
        row.addView(del, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(View(this), LinearLayout.LayoutParams(dp(8), 1))
        row.addView(button(if (n.fav) "Pois galleriasta" else "★ Galleriaan", fill = C.GREEN) {
            val t = edit.text.toString().trim()
            if (t.isNotEmpty()) n.text = t
            n.fav = !n.fav; store.saveNotes(notes); renderAll(); dialog.dismiss()
            Toast.makeText(this, if (n.fav) "Lisätty galleriaan" else "Poistettu galleriasta", Toast.LENGTH_SHORT).show()
        }, LinearLayout.LayoutParams(0, -2, 1f))
        dialog.show()
    }

    private fun showTags() {
        val counts = notes.flatMap { tagsOf(it) }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }
        if (counts.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("Tagit")
                .setMessage("Ei vielä tageja. Kirjoita muistiinpanoon #-merkillä alkava sana, esim. #islam, niin siitä tulee tagi automaattisesti.")
                .setPositiveButton("OK", null).show()
            return
        }
        val labels = arrayOf("Kaikki") + counts.map { "#${it.key}  (${it.value})" }
        AlertDialog.Builder(this)
            .setTitle("Selaa tagin mukaan")
            .setItems(labels) { _, i ->
                filt = if (i == 0) null else counts[i - 1].key
                renderAll(scrollEnd = true)
            }
            .show()
    }

    companion object {
        val TAG = Regex("#([\\p{L}\\p{N}_-]+)")
        fun tagsOf(n: Note): Set<String> =
            TAG.findAll(n.text).map { it.groupValues[1].lowercase() }.toSet()
    }
}
