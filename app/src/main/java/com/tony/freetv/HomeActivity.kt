package com.tony.freetv

import android.app.Activity
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.concurrent.thread

val QUALITIES = listOf("Low (360p)", "Medium (480p)", "High (720p)", "Best")

fun settings(c: android.content.Context) = c.getSharedPreferences("favs", android.content.Context.MODE_PRIVATE)
fun on(c: android.content.Context, key: String) = settings(c).getBoolean(key, false)

// Caps the picture where a station offers more than one quality.
fun limit(c: android.content.Context, p: androidx.media3.common.Player) {
    val q = settings(c).getInt("quality", 1)
    if (q == 3) return
    p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
        .setMaxVideoSize(listOf(640, 854, 1280)[q], listOf(360, 480, 720)[q])
        .setMaxVideoBitrate(listOf(700_000, 1_200_000, 3_000_000)[q]).build()
}

fun flag(country: String): String {
    val code = Locale.getISOCountries().firstOrNull { Locale("", it).displayCountry == country } ?: return "🌍"
    return code.map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")
}

class HomeActivity : Activity() {
    private val rows = mutableMapOf<String, LinearLayout>()
    private val items = mutableMapOf<String, MutableList<Channel>>()
    private val checks = Executors.newFixedThreadPool(16)
    private val images = Executors.newFixedThreadPool(3)
    private val categories = listOf("Movies", "Sports", "News", "Kids", "Music", "Documentary",
        "Entertainment", "Comedy", "Animation", "Family", "Cooking", "Lifestyle", "Culture", "Education", "Business", "Classic", "Outdoor")
    private val prefs by lazy { getSharedPreferences("favs", MODE_PRIVATE) }
    private lateinit var first: View

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun box(color: String) = GradientDrawable().apply { setColor(Color.parseColor(color)); cornerRadius = dp(12).toFloat() }
    private fun label(t: String, size: Float) = TextView(this).apply { text = t; textSize = size; setTextColor(Color.WHITE) }
    private fun focusable(v: View) = v.apply {
        isFocusable = true; isClickable = true; background = box("#172A3A")
        setOnFocusChangeListener { _, on ->
            background = box(if (on) "#3D6B8C" else "#172A3A")
            animate().scaleX(if (on) 1.1f else 1f).scaleY(if (on) 1.1f else 1f).setDuration(150).start()
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(40), dp(24), dp(40), dp(40)); clipChildren = false
        }
        page.addView(LinearLayout(this).apply {
            addView(label("BaaBa TV", 32f).apply { setTextColor(Color.parseColor("#FCD116")) }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(TextClock(context).apply { textSize = 22f; setTextColor(Color.WHITE) })
        })
        val buttons = LinearLayout(this).apply { setPadding(dp(8), dp(12), 0, dp(8)); clipChildren = false }
        fun button(name: String, action: () -> Unit) = focusable(label(name, 18f)).also {
            it.setPadding(dp(22), dp(10), dp(22), dp(10))
            it.setOnClickListener { action() }
            buttons.addView(it, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(16) })
        }
        first = button("▶ Resume") { resumeLast() }
        button("⚽ Matchday") { pinned("Sports") }
        button("📰 News") { pinned("News") }
        button("☰ All channels") { startActivity(Intent(this, MainActivity::class.java)) }
        button("⚙ Settings") { openSettings() }
        page.addView(HorizontalScrollView(this).apply { clipChildren = false; addView(buttons) })
        (listOf("Continue watching", "Favourites", "Most watched") + categories).forEach { name ->
            val row = LinearLayout(this).apply { setPadding(dp(8), dp(8), dp(8), dp(8)); clipChildren = false }
            rows[name] = row
            val title = label(name, 19f).apply { setPadding(dp(8), dp(14), 0, 0) }
            page.addView(title)
            if (name in categories && !on(this, "rows")) {
                val more = focusable(label("Load $name", 15f).apply { setPadding(dp(18), dp(8), dp(18), dp(8)) })
                more.setOnClickListener { more.visibility = View.GONE; load(name) }
                page.addView(more, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(8); topMargin = dp(6) })
            }
            page.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; clipChildren = false; addView(row) })
        }
        val screen = FrameLayout(this).apply {
            background = box("#08131C")
            addView(ScrollView(context).apply { addView(page) })
        }
        setContentView(screen)
        if (state == null) {
            val splash = label("BaaBa TV", 60f).apply { gravity = Gravity.CENTER; setBackgroundColor(Color.parseColor("#0B1D2A")) }
            screen.addView(splash)
            splash.animate().alpha(0f).setStartDelay(900).setDuration(500).withEndAction { screen.removeView(splash) }.start()
            if (on(this, "autostart")) resumeLast()
        }
        if (on(this, "rows")) categories.forEach { load(it) }
    }

    private fun openSettings() {
        val keys = listOf("preview", "autostart", "rows")
        val names = listOf("Play previews", "Start on last channel", "Load all rows at start")
        val quality = prefs.getInt("quality", 1)
        val items = listOf("Video quality: ${QUALITIES[quality]}") +
            keys.indices.map { "${names[it]}: ${if (on(this, keys[it])) "On (uses more data)" else "Off"}" }
        android.app.AlertDialog.Builder(this)
            .setTitle("Settings")
            .setItems(items.toTypedArray()) { _, i ->
                if (i == 0) prefs.edit().putInt("quality", (quality + 1) % QUALITIES.size).apply()
                else prefs.edit().putBoolean(keys[i - 1], !on(this, keys[i - 1])).apply()
                openSettings()
            }
            .setNegativeButton("Done", null)
            .show()
    }

    override fun onResume() {
        super.onResume()
        val counts = getSharedPreferences("counts", MODE_PRIVATE).all
        fill("Continue watching", read(prefs.getString("recent", "")!!.split("\n")))
        fill("Favourites", read(prefs.getStringSet("list", emptySet())!!))
        fill("Most watched", read(counts.entries.sortedByDescending { it.value as Int }.take(12).map { it.key }))
        if (currentFocus == null) first.requestFocus()
    }

    private fun read(lines: Collection<String>) = lines.filter { it.isNotEmpty() }.map { Channel.read(it) }

    private fun play(list: List<Channel>, index: Int) {
        Store.playlist = list
        startActivity(Intent(this, PlayerActivity::class.java).putExtra("index", index))
    }

    private fun resumeLast() {
        val last = prefs.getString("last", null)?.let { Channel.read(it) } ?: return
        val favourites = read(prefs.getStringSet("list", emptySet())!!).filter { it.url != last.url }
        play(listOf(last) + favourites, 0)
    }

    private fun pinned(row: String) {
        val c = prefs.getString("pin_$row", null)?.let { Channel.read(it) }
        if (c != null) play(listOf(c), 0)
        else Toast.makeText(this, "Hold OK on a channel in the $row row to set this button", Toast.LENGTH_LONG).show()
    }

    private fun fill(name: String, list: List<Channel>) {
        rows.getValue(name).removeAllViews()
        items[name] = mutableListOf()
        list.filter { it.url !in Store.dead }.forEach { add(name, it) }
    }

    private fun add(name: String, c: Channel) {
        val list = items.getOrPut(name) { mutableListOf() }
        list.add(c)
        val logo = ImageView(this)
        val card = focusable(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(10), dp(10), dp(8))
            addView(logo, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(label("${flag(c.country)} ${c.name}", 14f).apply { isSingleLine = true; gravity = Gravity.CENTER })
        })
        card.setOnClickListener { play(list.toList(), list.indexOf(c)) }
        card.setOnLongClickListener {
            val key = if (name == "Sports" || name == "News") "pin_$name" else null
            if (key != null) prefs.edit().putString(key, c.save()).apply()
            else {
                val old = read(prefs.getStringSet("list", emptySet())!!)
                val kept = old.filter { it.url != c.url }
                val new = if (kept.size == old.size) kept + c else kept
                prefs.edit().putStringSet("list", new.map { it.save() }.toSet()).apply()
            }
            Toast.makeText(this, if (key != null) "Button set to ${c.name}" else "Favourites updated", Toast.LENGTH_SHORT).show()
            true
        }
        rows.getValue(name).addView(card, LinearLayout.LayoutParams(dp(180), dp(115)).apply { rightMargin = dp(18) })
        if (c.logo.isNotEmpty()) images.execute {
            runCatching {
                val link = URL(c.logo).openConnection().apply { connectTimeout = 4000; readTimeout = 4000 }
                BitmapFactory.decodeStream(link.getInputStream(), null, BitmapFactory.Options().apply { inSampleSize = 2 })
            }.getOrNull()?.let { runOnUiThread { logo.setImageBitmap(it) } }
        }
    }

    // Shows up to 20 responding channels per category.
    private fun load(category: String) = thread {
        val text = runCatching {
            URL("https://iptv-org.github.io/iptv/categories/${category.lowercase()}.m3u").readText()
        }.getOrDefault("")
        val found = Regex("#EXTINF(?:[^\n]*?tvg-logo=\"([^\"]*)\")?[^\n]*,([^\n]*)\n(http\\S+\\.m3u8\\S*)")
            .findAll(text.replace("\r", "")).take(40)
            .map { Channel(it.groupValues[2], "World", it.groupValues[3], it.groupValues[1]) }.toList()
        found.forEach { c ->
            checks.execute {
                val ok = runCatching {
                    val link = URL(c.url).openConnection() as HttpURLConnection
                    link.connectTimeout = 5000; link.readTimeout = 5000
                    link.responseCode == 200
                }.getOrDefault(false)
                if (ok) runOnUiThread { if ((items[category]?.size ?: 0) < 20) add(category, c) }
            }
        }
    }
}
