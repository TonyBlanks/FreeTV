package com.tony.freetv

import android.app.Activity
import java.util.Locale
import android.view.KeyEvent
import android.os.Process
import android.os.Looper
import android.os.Handler
import android.view.ViewGroup
import androidx.media3.ui.PlayerView
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.common.MediaItem
import android.app.ActivityOptions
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

// Public playlists from the iptv-org project, loaded when a tab is first opened.
private const val BASE = "https://iptv-org.github.io/iptv/"
private const val MINE = "https://raw.githubusercontent.com/TonyBlanks/FreeTV/main/my-channels.m3u"
private fun countries(codes: String) = codes.split(" ").map {
    Locale("", it).displayCountry to "${BASE}countries/$it.m3u"
}
val TABS: Map<String, List<Pair<String, String>>> = linkedMapOf(
    "Ghana" to countries("gh"),
    "West Africa" to countries("ng ci sn tg bj bf ml ne gm gn sl lr cv gw mr"),
    "Africa" to countries("dz ao bw bi cm cf td km cg cd dj eg gq er sz et ga ke ls ly mg mw mu ma mz na rw st sc so za ss sd tz tn ug zm zw"),
) + listOf("News", "Sports", "Movies", "Music", "Kids", "Documentary", "Entertainment", "Comedy", "Animation", "Family", "Cooking", "Lifestyle", "Culture", "Education", "Business", "Classic", "Outdoor").associateWith {
    listOf("World" to "${BASE}categories/${it.lowercase()}.m3u")
} + mapOf("My Channels" to listOf("Mine" to MINE))

data class Channel(val name: String, val country: String, val url: String, val logo: String) {
    fun save() = listOf(name, country, url, logo).joinToString("\t")
    companion object {
        fun read(s: String) = s.split("\t").let { Channel(it[0], it[1], it[2], it[3]) }
    }
}

object Store {
    var playlist = listOf<Channel>()
    val dead = mutableSetOf<String>()
}

class MainActivity : Activity() {
    private val loaded = mutableMapOf<String, MutableList<Channel>>()
    private val pending = mutableMapOf<String, Int>()
    private var typed = ""
    private val jump = Runnable {
        val i = (typed.toIntOrNull() ?: 0) - 1
        if (i in shown.indices) { list.requestFocus(); list.setSelection(i) }
        typed = ""
    }
    private var shown = listOf<Channel>()
    private var group = "Ghana"
    private var current: Channel? = null
    private var player: ExoPlayer? = null
    private lateinit var status: TextView
    private lateinit var search: EditText
    private lateinit var list: ListView
    private lateinit var preview: PlayerView
    private lateinit var logo: ImageView
    private lateinit var heading: TextView
    private lateinit var info: TextView
    private val checks = Executors.newFixedThreadPool(16)
    private val images = Executors.newSingleThreadExecutor()
    private val prefs by lazy { getSharedPreferences("favs", MODE_PRIVATE) }
    private val tune = Runnable { playPreview() }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun box(color: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(10).toFloat() }
    private fun label(t: String, size: Float, color: Int = Color.WHITE) = TextView(this).apply {
        text = t; textSize = size; setTextColor(color)
    }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(i: Int) = shown[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val row = old as? TextView ?: label("", 18f).apply {
                setPadding(dp(14), dp(12), dp(14), dp(12))
                isSingleLine = true; ellipsize = TextUtils.TruncateAt.END
            }
            val c = shown[i]
            row.text = "${i + 1}   ${if (favourites().any { it.url == c.url }) "★ " else ""}${c.name}"
            return row
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val gold = Color.parseColor("#FCD116")
        status = label("Loading channels...", 13f, Color.LTGRAY)
        search = EditText(this).apply {
            hint = "Search"; isSingleLine = true
            setTextColor(Color.WHITE); setHintTextColor(Color.GRAY)
        }
        list = ListView(this).apply { selector = box(Color.parseColor("#66FCD116")) }
        list.adapter = adapter
        val chips = LinearLayout(this)
        (listOf("Favourites") + TABS.keys).forEach { name ->
            val chip = label(name, 15f).apply {
                setPadding(dp(16), dp(7), dp(16), dp(7))
                isFocusable = true; isClickable = true
                background = box(Color.parseColor("#172A3A"))
                setOnFocusChangeListener { v, on ->
                    v.background = box(Color.parseColor(if (on) "#3D6B8C" else "#172A3A"))
                }
                setOnClickListener { group = name; load(name); render() }
            }
            chips.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) })
        }
        chips.addView(label("Sleep: Off", 15f, Color.LTGRAY).apply {
            setPadding(dp(16), dp(7), dp(16), dp(7))
            isFocusable = true; isClickable = true
            background = box(Color.parseColor("#172A3A"))
            setOnFocusChangeListener { v, on -> v.background = box(Color.parseColor(if (on) "#3D6B8C" else "#172A3A")) }
            var minutes = 0
            val timer = Handler(Looper.getMainLooper())
            val off = Runnable { finishAndRemoveTask(); Process.killProcess(Process.myPid()) }
            setOnClickListener {
                minutes = (minutes + 30) % 120
                timer.removeCallbacks(off)
                if (minutes > 0) timer.postDelayed(off, minutes * 60_000L)
                text = if (minutes > 0) "Sleep: $minutes min" else "Sleep: Off"
            }
        })
        preview = PlayerView(this).apply {
            useController = false; isFocusable = false
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
        }
        logo = ImageView(this)
        heading = label("", 26f).apply { typeface = Typeface.DEFAULT_BOLD }
        info = label("", 15f, Color.LTGRAY)
        val side = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(search); addView(status)
            addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        val screen = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, 0, 0)
            addView(preview, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(heading); addView(info)
            addView(logo, LinearLayout.LayoutParams(dp(120), dp(50)))
        }
        val body = LinearLayout(this).apply {
            addView(side, LinearLayout.LayoutParams(0, -1, 2f))
            addView(screen, LinearLayout.LayoutParams(0, -1, 3f))
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(32), dp(20), dp(32), dp(20))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#0B1D2A"), Color.parseColor("#05080C")))
            addView(label("BaaBa TV", 26f, gold).apply { typeface = Typeface.DEFAULT_BOLD })
            addView(HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false; addView(chips)
                setPadding(0, dp(8), 0, dp(8))
            })
            addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        })
        list.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, i: Int, id: Long) { if (list.hasFocus()) choose(shown[i]) }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        list.setOnFocusChangeListener { _, on -> if (on) shown.getOrNull(list.selectedItemPosition)?.let { choose(it) } }
        list.setOnItemClickListener { _, _, i, _ -> fullScreen(i) }
        list.setOnItemLongClickListener { _, _, i, _ ->
            val c = shown[i]
            val kept = favourites().filter { it.url != c.url }
            val new = if (kept.size == favourites().size) kept + c else kept
            prefs.edit().putStringSet("list", new.map { it.save() }.toSet()).apply()
            render()
            true
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) = render()
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        prefs.getString("last", null)?.let { choose(Channel.read(it)) }
        load(group)
    }

    private fun favourites() = prefs.getStringSet("list", emptySet())!!.map { Channel.read(it) }.sortedBy { it.name }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val digit = event.keyCode - KeyEvent.KEYCODE_0
        if (digit !in 0..9 || search.hasFocus()) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN) {
            typed += digit
            status.text = "Channel $typed"
            list.removeCallbacks(jump)
            list.postDelayed(jump, 1500)
        }
        return true
    }

    private fun render() {
        val selected = shown.getOrNull(list.selectedItemPosition)?.url
        val top = list.selectedView?.top ?: 0
        val q = search.text.toString().trim()
        val source = if (group == "Favourites") favourites() else loaded[group].orEmpty()
        shown = source.filter { it.url !in Store.dead }.filter { it.name.contains(q, true) || it.country.contains(q, true) }
            .sortedWith(compareBy({ it.country }, { it.name }))
        val left = pending[group] ?: 0
        status.text = "${shown.size} channels" + if (left > 0) "  •  scanning $left" else ""
        adapter.notifyDataSetChanged()
        val i = shown.indexOfFirst { it.url == selected }
        if (i >= 0) list.setSelectionFromTop(i, top)
    }

    private fun choose(c: Channel) {
        if (current?.url == c.url) return
        current = c
        heading.text = c.name
        info.text = "${c.country}  •  OK = full screen  •  Hold OK = favourite"
        logo.setImageDrawable(null)
        if (c.logo.isNotEmpty()) images.execute {
            runCatching {
                val link = URL(c.logo).openConnection().apply { connectTimeout = 4000; readTimeout = 4000 }
                BitmapFactory.decodeStream(link.getInputStream())
            }.getOrNull()?.let { bmp -> runOnUiThread { if (current?.url == c.url) logo.setImageBitmap(bmp) } }
        }
        preview.removeCallbacks(tune)
        if (!on(this, "preview")) { player?.stop(); info.text = "${c.country}  •  OK = watch" }
        else preview.postDelayed(tune, 600)
    }

    private fun playPreview() {
        if (!on(this, "preview")) return
        val c = current ?: return
        player?.run { setMediaItem(MediaItem.fromUri(c.url)); prepare(); play() }
    }

    private fun fullScreen(i: Int) {
        Store.playlist = shown
        val zoom = ActivityOptions.makeScaleUpAnimation(preview, 0, 0, preview.width, preview.height)
        startActivity(Intent(this, PlayerActivity::class.java).putExtra("index", i), zoom.toBundle())
    }

    override fun onResume() {
        super.onResume()
        player = ExoPlayer.Builder(this).build().also {
            preview.player = it
            limit(this, it)
            it.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) { info.text = "This channel is not working now" }
            })
        }
        playPreview()
    }

    override fun onPause() {
        preview.removeCallbacks(tune)
        player?.release()
        player = null
        super.onPause()
    }

    // Downloads the tab's lists and keeps the streams that answer. Your own list is shown as is.
    private fun load(tab: String) {
        val sources = TABS[tab] ?: return
        if (tab in loaded) return
        val good = mutableListOf<Channel>()
        loaded[tab] = good
        status.text = "Loading..."
        thread {
            val found = sources.flatMap { (country, link) ->
                runCatching { parse(country, URL(link).readText()) }.getOrDefault(emptyList())
            }.distinctBy { it.url }
            runOnUiThread {
                if (tab == "My Channels") { good.addAll(found); render(); return@runOnUiThread }
                if (found.isEmpty()) loaded.remove(tab)
                pending[tab] = found.size
                render()
                found.forEach { c ->
                    checks.execute {
                        val ok = answers(c.url)
                        runOnUiThread {
                            val left = pending.getValue(tab) - 1
                            pending[tab] = left
                            if (ok) good.add(c)
                            if (group == tab && (left % 10 == 0 || ok && good.size < 10)) {
                                render()
                                if (ok && good.size == 1 && current == null) list.requestFocus()
                            }
                        }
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
