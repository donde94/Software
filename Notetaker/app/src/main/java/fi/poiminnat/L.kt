package fi.poiminnat

import android.content.Context
import java.util.Locale

/** Tiny two-language switch (English / Finnish). */
object L {
    var fi = false
        private set

    fun load(ctx: Context) {
        val p = ctx.getSharedPreferences("poiminnat", Context.MODE_PRIVATE)
        fi = p.getString("lang", if (Locale.getDefault().language == "fi") "fi" else "en") == "fi"
    }

    fun set(ctx: Context, finnish: Boolean) {
        fi = finnish
        ctx.getSharedPreferences("poiminnat", Context.MODE_PRIVATE).edit()
            .putString("lang", if (finnish) "fi" else "en").apply()
    }
}

fun t(fi: String, en: String) = if (L.fi) fi else en
