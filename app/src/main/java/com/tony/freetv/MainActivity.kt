package com.tony.freetv

import android.app.Activity
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.*
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.concurrent.thread

// Public playlists from the iptv-org project.
val SOURCES = listOf(
    "Ghana" to "gh", "Nigeria" to "ng", "Côte d'Ivoire" to "ci", "Senegal" to "sn", "Togo" to "tg",
    "Benin" to "bj", "Burkina Faso" to "bf", "Cameroon" to "cm", "Gambia" to "gm", "Kenya" to "ke",
    "Uganda" to "ug", "Tanzania" to "tz", "South Africa" to "za"
).map { it.first to "https://iptv-org.github.io/iptv/countries/${it.second}.m3u" }

data class Channel(val name: String, val country: String, val url: String, val logo: String)

object Store { var playlist = listOf<Channel>() }

class MainActivity : Activity() {
    private val working = mutableListOf<Channel>()
    private val rows = linkedMapOf<String, LinearLayout>()
    private val sections = mutableMapOf<String, LinearLayout>()
    private val cards = mutableMapOf<String, View>()
    private lateinit var status: TextView
    private lateinit var search: EditText
    private val checks = Executors.newFixedThreadPool(8)
    private val images = Executors.newFixedThreadPool(3)
    private var left = 0
    private val prefs by lazy { getSharedPreferences("favs", MODE_PRIVATE) }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun box(color: Int, border: Int = Color.TRANSPARENT) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(12).toFloat(); setStroke(dp(3), border)
    }
    private fun label(t: String, size: Float, color: Int = Color.WHITE) = TextView(this).apply {
        text = t; textSize = size; setTextColor(color)
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(40), dp(24), dp(40), dp(40))
            clipChildren = false
        }
        page.addView(label("FREE TV", 34f, Color.parseColor("#FCD116")).apply { typeface = Typeface.DEFAULT_BOLD })
        status = label("Loading channels...", 15f, Color.LTGRAY)
        page.addView(status)
        search = EditText(this).apply {
            hint = "Search channels"; isSingleLine = true
            setTextColor(Color.WHITE); setHintTextColor(Color.GRAY)
        }
        page.addView(search, LinearLayout.LayoutParams(dp(320), -2))
        (listOf("Favourites") + SOURCES.map { it.first }).forEach { title ->
            val row = LinearLayout(this).apply { clipChildren = false; setPadding(dp(8), dp(10), dp(8), dp(10)) }
            val section = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; visibility = View.GONE; clipChildren = false
                addView(label(title, 20f).apply { typeface = Typeface.DEFAULT_BOLD; setPadding(dp(8), dp(14), 0, 0) })
                addView(HorizontalScrollView(context).apply {
                    isHorizontalScrollBarEnabled = false; clipChildren = false; addView(row)
                })
            }
            rows[title] = row
            sections[title] = section
            page.addView(section)
        }
        setContentView(ScrollView(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#0B1D2A"), Color.parseColor("#05080C")))
            isVerticalScrollBarEnabled = false
            addView(page)
        })
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) = filter()
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        scan()
    }

    private fun card(c: Channel): View {
        val logo = ImageView(this)
        val name = label(c.name, 14f).apply {
            isSingleLine = true; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(8))
            background = box(Color.parseColor("#172A3A"))
            isFocusable = true; isClickable = true
            layoutParams = LinearLayout.LayoutParams(dp(170), dp(120)).apply { rightMargin = dp(18) }
            addView(logo, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(name, LinearLayout.LayoutParams(-1, -2))
        }
        card.setOnFocusChangeListener { v, on ->
            v.animate().scaleX(if (on) 1.12f else 1f).scaleY(if (on) 1.12f else 1f).setDuration(160).start()
            v.background = if (on) box(Color.parseColor("#22445C"), Color.parseColor("#FCD116"))
                else box(Color.parseColor("#172A3A"))
        }
        card.setOnClickListener {
            Store.playlist = working.sortedBy { w -> SOURCES.indexOfFirst { it.first == w.country } }
            startActivity(Intent(this, PlayerActivity::class.java)
                .putExtra("index", Store.playlist.indexOfFirst { it.url == c.url }))
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        }
        card.setOnLongClickListener {
            prefs.edit().putBoolean(c.url, !prefs.getBoolean(c.url, false)).apply()
            favourites()
            cards[c.url]?.requestFocus()
            true
        }
        if (c.logo.isNotEmpty()) images.execute {
            runCatching {
                val link = URL(c.logo).openConnection().apply { connectTimeout = 6000; readTimeout = 6000 }
                val bytes = link.getInputStream().readBytes()
                val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
                val small = BitmapFactory.Options().apply { inSampleSize = maxOf(1, size.outWidth / 300) }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, small)
            }.getOrNull()?.let { bmp -> runOnUiThread { logo.setImageBitmap(bmp) } }
        }
        return card
    }

    private fun favourites() {
        rows.getValue("Favourites").removeAllViews()
        working.filter { prefs.getBoolean(it.url, false) }.forEach { rows.getValue("Favourites").addView(card(it)) }
        filter()
    }

    private fun filter() {
        val q = search.text.toString().trim()
        rows.forEach { (title, row) ->
            var any = false
            for (i in 0 until row.childCount) {
                val view = row.getChildAt(i)
                val text = ((view as LinearLayout).getChildAt(1) as TextView).text
                val match = text.contains(q, true) || title.contains(q, true)
                view.visibility = if (match) View.VISIBLE else View.GONE
                any = any || match
            }
            sections.getValue(title).visibility = if (any) View.VISIBLE else View.GONE
        }
    }

    private fun scan() = thread {
        val found = SOURCES.flatMap { (country, link) ->
            runCatching { parse(country, URL(link).readText()) }.getOrDefault(emptyList())
        }.distinctBy { it.url }
        runOnUiThread {
            left = found.size
            if (found.isEmpty()) status.text = "No channels. Check the internet and reopen the app."
            found.forEach { c ->
                checks.execute {
                    val ok = answers(c.url)
                    runOnUiThread {
                        left--
                        if (ok) {
                            working.add(c)
                            val view = card(c)
                            cards[c.url] = view
                            rows.getValue(c.country).addView(view)
                            if (prefs.getBoolean(c.url, false)) favourites() else filter()
                            if (working.size == 1) view.post { view.requestFocus() }
                        }
                        status.text = "${working.size} channels  •  Hold OK to favourite" +
                            if (left > 0) "  •  scanning $left" else ""
                    }
                }
            }
        }
    }

    private fun parse(country: String, text: String): List<Channel> {
        var name = ""
        var logo = ""
        return text.lines().mapNotNull { raw ->
            val line = raw.trim()
            if (line.startsWith("#EXTINF")) {
                name = line.substringAfterLast(",")
                logo = line.substringAfter("tvg-logo=\"", "").substringBefore("\"")
                null
            } else if (line.startsWith("http") && line.contains(".m3u8")) Channel(name, country, line, logo)
            else null
        }
    }

    private fun answers(link: String) = runCatching {
        val c = URL(link).openConnection() as HttpURLConnection
        c.connectTimeout = 6000
        c.readTimeout = 6000
        val ok = c.responseCode == 200
        c.disconnect()
        ok
    }.getOrDefault(false)

}
