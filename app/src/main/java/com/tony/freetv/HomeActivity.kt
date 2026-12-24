package com.tony.freetv

import android.app.Activity
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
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
    private val sections = mutableMapOf<String, View>()
    private val items = mutableMapOf<String, MutableList<Channel>>()
    private val loaders = mutableMapOf<String, TextView>()
    private val checks = Executors.newFixedThreadPool(16)
    private val images = Executors.newFixedThreadPool(3)
    private val categories = listOf("Movies", "Sports", "News", "Kids", "Music", "Documentary", "Entertainment",
        "Comedy", "Animation", "Family", "Cooking", "Lifestyle", "Culture", "Education", "Business", "Classic", "Outdoor")
    private val icons = listOf("🎬", "⚽", "📰", "🧸", "🎵", "🌍", "✨", "😂", "🐼", "👪", "🍲", "🌿", "🎭", "🎓", "💼", "📼", "🏕")
    private val prefs by lazy { getSharedPreferences("favs", MODE_PRIVATE) }
    private val palette = listOf("#FF4081" to "#4A148C", "#00B0FF" to "#1A237E", "#FF9100" to "#B71C1C",
        "#00C853" to "#004D40", "#AA00FF" to "#1A0B5E", "#FF5252" to "#880E4F")
    private lateinit var first: View
    private lateinit var hero: LinearLayout
    private lateinit var heroName: TextView
    private lateinit var heroInfo: TextView
    private lateinit var heroLogo: ImageView

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun label(t: String, size: Float, color: Int = Color.WHITE) = TextView(this).apply { text = t; textSize = size; setTextColor(color) }
    private fun shade(colors: Pair<String, String>, radius: Int) = GradientDrawable(GradientDrawable.Orientation.TL_BR,
        intArrayOf(Color.parseColor(colors.first), Color.parseColor(colors.second))).apply { cornerRadius = dp(radius).toFloat() }
    private fun colors(key: String) = palette[Math.floorMod(key.hashCode(), palette.size)]

    private fun focusable(v: View, rest: GradientDrawable, lit: GradientDrawable, onFocus: () -> Unit = {}) = v.apply {
        isFocusable = true; isClickable = true; background = rest
        lit.setStroke(dp(3), Color.WHITE)
        setOnFocusChangeListener { _, has ->
            background = if (has) lit else rest
            elevation = if (has) dp(18).toFloat() else 0f
            animate().scaleX(if (has) 1.1f else 1f).scaleY(if (has) 1.1f else 1f).setDuration(180).start()
            if (has) onFocus()
        }
    }

    private fun feature(name: String, info: String, key: String, logo: ImageView?) {
        hero.background = shade(colors(key).first to "#00000000", 24)
        hero.alpha = 0.4f
        hero.animate().alpha(1f).setDuration(350).start()
        heroName.text = name
        heroInfo.text = info
        heroLogo.setImageDrawable(logo?.drawable?.constantState?.newDrawable())
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val rail = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; clipChildren = false
            setPadding(dp(16), dp(28), dp(16), dp(20)); setBackgroundColor(Color.parseColor("#66000000"))
            addView(label("BaaBa", 28f, Color.parseColor("#FFD54F")).apply { typeface = Typeface.DEFAULT_BOLD })
            addView(label("T V", 14f, Color.parseColor("#FF4081")).apply { setPadding(0, 0, 0, dp(18)) })
        }
        fun menu(name: String, action: () -> Unit): View {
            val item = label(name, 16f).apply { setPadding(dp(14), dp(11), dp(14), dp(11)) }
            focusable(item, shade("#00000000" to "#00000000", 30), shade("#FF4081" to "#7C4DFF", 30))
            item.setOnClickListener { action() }
            rail.addView(item, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
            return item
        }
        first = menu("▶  Resume") { resumeLast() }
        menu("📺  Live TV") { startActivity(Intent(this, MainActivity::class.java)) }
        menu("🎲  Surprise me") {
            val all = items.values.flatten()
            if (all.isEmpty()) resumeLast() else play(all.shuffled(), 0)
        }
        menu("⚽  Matchday") { pinned("Sports") }
        menu("📰  News") { pinned("News") }
        menu("⚙  Settings") { openSettings() }
        rail.addView(TextClock(this).apply { textSize = 20f; setTextColor(Color.LTGRAY); setPadding(dp(14), dp(20), 0, 0) })

        heroName = label("", 38f).apply { typeface = Typeface.DEFAULT_BOLD; isSingleLine = true }
        heroInfo = label("", 16f, Color.parseColor("#E0E0E0"))
        heroLogo = ImageView(this)
        hero = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(28), dp(16), dp(28), dp(16))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; addView(heroName); addView(heroInfo)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(heroLogo, LinearLayout.LayoutParams(dp(200), dp(110)))
        }
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(24), dp(60)); clipChildren = false
        }
        (listOf("Continue watching", "Favourites", "Most watched") + categories).forEach { name ->
            val row = LinearLayout(this).apply { setPadding(dp(14), dp(12), dp(14), dp(12)); clipChildren = false }
            val icon = categories.indexOf(name).let { if (it < 0) "★" else icons[it] }
            val section = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; clipChildren = false
                addView(label("$icon  $name", 20f, Color.parseColor("#FFD54F")).apply { setPadding(dp(14), dp(10), 0, 0) })
                addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; clipChildren = false; addView(row) })
            }
            rows[name] = row
            sections[name] = section
            page.addView(section)
            section.alpha = 0f; section.translationY = dp(40).toFloat()
            section.animate().alpha(1f).translationY(0f).setStartDelay(minOf(rows.size, 8) * 90L).setDuration(400).start()
            if (name in categories && !on(this, "rows")) {
                val loader = label("$icon\nLoad $name", 16f).apply { gravity = Gravity.CENTER }
                focusable(loader, shade(colors(name), 20), shade(colors(name), 20)) {
                    feature(name, "Press OK to find live $name channels", name, null)
                }
                loader.setOnClickListener {
                    loader.text = "Searching…"; loader.isClickable = false; load(name)
                    loader.postDelayed({ if (name in loaders) { loader.text = "Nothing yet. Try again"; loader.isClickable = true } }, 30000)
                }
                loaders[name] = loader
                row.addView(loader, LinearLayout.LayoutParams(dp(180), dp(110)))
            }
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(hero, LinearLayout.LayoutParams(-1, dp(170)).apply { setMargins(dp(20), dp(20), dp(24), dp(6)) })
            addView(ScrollView(context).apply { isVerticalScrollBarEnabled = false; addView(page) }, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        val screen = FrameLayout(this).apply {
            background = shade("#1A0B3B" to "#05060A", 0)
            addView(LinearLayout(context).apply {
                clipChildren = false
                addView(rail, LinearLayout.LayoutParams(dp(180), -1))
                addView(content, LinearLayout.LayoutParams(0, -1, 1f))
            })
        }
        setContentView(screen)
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        feature(if (hour < 12) "Good morning" else if (hour < 17) "Good afternoon" else "Good evening",
            "What would you like to watch?", "welcome", null)
        if (state == null) {
            val splash = label("BaaBa TV", 64f).apply { gravity = Gravity.CENTER; background = shade("#4A148C" to "#05060A", 0) }
            screen.addView(splash)
            splash.animate().alpha(0f).setStartDelay(900).setDuration(600).withEndAction { screen.removeView(splash) }.start()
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

    private var backAt = 0L

    override fun onBackPressed() {
        if (System.currentTimeMillis() - backAt < 2500) super.onBackPressed()
        else {
            backAt = System.currentTimeMillis()
            Toast.makeText(this, "Press Back again to exit", Toast.LENGTH_SHORT).show()
        }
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
        sections.getValue(name).visibility = if (items.getValue(name).isEmpty()) View.GONE else View.VISIBLE
    }

    private fun add(name: String, c: Channel) {
        val list = items.getOrPut(name) { mutableListOf() }
        list.add(c)
        val logo = ImageView(this)
        val initials = label(c.name.take(2).uppercase(), 26f, Color.parseColor("#B39DDB")).apply {
            typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(8), dp(10), dp(8))
            addView(label("● LIVE", 10f, Color.parseColor("#FF5252")))
            addView(FrameLayout(context).apply { addView(initials, -1, -1); addView(logo, -1, -1) }, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(label("${flag(c.country)} ${c.name}", 14f).apply { isSingleLine = true; gravity = Gravity.CENTER })
        }
        focusable(card, shade("#2A2150" to "#14122B", 20), shade(colors(c.name), 20)) {
            feature(c.name, "${flag(c.country)}  $name  •  OK to watch  •  Hold OK to save", c.name, logo)
        }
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
        val row = rows.getValue(name)
        row.addView(card, LinearLayout.LayoutParams(dp(180), dp(110)).apply { rightMargin = dp(18) })
        loaders.remove(name)?.let {
            val focused = it.hasFocus()
            row.removeView(it)
            if (focused) card.requestFocus()
        }
        if (c.logo.isNotEmpty()) images.execute {
            runCatching {
                val link = URL(c.logo).openConnection().apply { connectTimeout = 4000; readTimeout = 4000 }
                BitmapFactory.decodeStream(link.getInputStream(), null, BitmapFactory.Options().apply { inSampleSize = 2 })
            }.getOrNull()?.let { runOnUiThread { logo.setImageBitmap(it); initials.visibility = View.GONE } }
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
