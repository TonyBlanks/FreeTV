package com.tony.freetv

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.*
import android.widget.*
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import java.net.URL
import java.util.concurrent.Executors

class PlayerActivity : Activity() {
    private var player: ExoPlayer? = null
    private var index = 0
    private var playing = -1
    private var previous = -1
    private lateinit var upNext: TextView
    private lateinit var view: PlayerView
    private lateinit var bar: LinearLayout
    private lateinit var panel: LinearLayout
    private lateinit var list: ListView
    private lateinit var logo: ImageView
    private lateinit var heading: TextView
    private lateinit var status: TextView
    private lateinit var pause: TextView
    private lateinit var star: TextView
    private val cache = mutableMapOf<String, Bitmap>()
    private val images = Executors.newFixedThreadPool(2)
    private val hide = Runnable { bar.animate().alpha(0f).translationY(80f).setDuration(350).withEndAction { bar.visibility = View.GONE }.start() }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun label(t: String, size: Float, color: Int = Color.WHITE) = TextView(this).apply { text = t; textSize = size; setTextColor(color) }
    private fun fill(color: String) = GradientDrawable().apply { setColor(Color.parseColor(color)); cornerRadius = dp(28).toFloat() }
    private fun fade(o: GradientDrawable.Orientation, vararg colors: String) =
        GradientDrawable(o, colors.map { Color.parseColor(it) }.toIntArray())

    private fun loadLogo(c: Channel, into: ImageView) {
        into.tag = c.logo
        into.setImageBitmap(cache[c.logo])
        if (c.logo.isEmpty() || c.logo in cache) return
        images.execute {
            val bmp = runCatching {
                val link = URL(c.logo).openConnection().apply { connectTimeout = 4000; readTimeout = 4000 }
                BitmapFactory.decodeStream(link.getInputStream(), null, BitmapFactory.Options().apply { inSampleSize = 2 })
            }.getOrNull() ?: return@execute
            runOnUiThread { cache[c.logo] = bmp; if (into.tag == c.logo) into.setImageBitmap(bmp) }
        }
    }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = Store.playlist.size
        override fun getItem(i: Int) = Store.playlist[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val row = old as? LinearLayout ?: LinearLayout(this@PlayerActivity).apply {
                setPadding(dp(14), dp(10), dp(14), dp(10)); gravity = Gravity.CENTER_VERTICAL
                addView(ImageView(context), LinearLayout.LayoutParams(dp(64), dp(40)))
                addView(label("", 18f).apply { isSingleLine = true; setPadding(dp(14), 0, 0, 0) })
            }
            val c = Store.playlist[i]
            loadLogo(c, row.getChildAt(0) as ImageView)
            (row.getChildAt(1) as TextView).apply {
                text = "${if (i == index) "▶ " else ""}${flag(c.country)} ${c.name}"
                setTextColor(if (i == index) Color.parseColor("#FFD54F") else Color.WHITE)
            }
            return row
        }
    }

    private fun button(t: String, action: () -> Unit) = label(t, 17f).apply {
        setPadding(dp(22), dp(10), dp(22), dp(10))
        isFocusable = true; isClickable = true; background = fill("#33FFFFFF")
        setOnFocusChangeListener { v, on ->
            v.background = if (on) fade(GradientDrawable.Orientation.LEFT_RIGHT, "#FF4081", "#7C4DFF").apply { cornerRadius = dp(28).toFloat() } else fill("#33FFFFFF")
            v.animate().scaleX(if (on) 1.12f else 1f).scaleY(if (on) 1.12f else 1f).setDuration(120).start()
        }
        setOnClickListener { action(); wake() }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        index = intent.getIntExtra("index", 0)
        view = PlayerView(this).apply {
            useController = false
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
        }
        logo = ImageView(this)
        upNext = label("", 15f, Color.parseColor("#B0BEC5"))
        heading = label("", 30f)
        status = label("", 14f, Color.parseColor("#FF5252"))
        pause = button("⏸ Pause") { toggle() }
        star = button("☆ Favourite") { favourite() }
        val buttons = LinearLayout(this).apply {
            clipChildren = false; setPadding(0, dp(14), 0, 0)
            listOf(button("⏮ Previous") { zap(-1) }, pause, button("Next ⏭") { zap(1) }, button("⟲ Last") { recall() }, button("☰ Channels") { openPanel() }, star)
                .forEach { addView(it, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(14) }) }
        }
        bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; clipChildren = false
            setPadding(dp(40), dp(50), dp(40), dp(28))
            background = fade(GradientDrawable.Orientation.BOTTOM_TOP, "#F2120A2E", "#B3120A2E", "#00000000")
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(logo, LinearLayout.LayoutParams(dp(90), dp(56)).apply { rightMargin = dp(16) })
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL; addView(status); addView(heading); addView(upNext)
                }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(TextClock(context).apply { textSize = 22f; setTextColor(Color.WHITE) })
            })
            addView(buttons)
        }
        list = ListView(this).apply { divider = null; selector = fill("#667C4DFF") }
        list.adapter = adapter
        list.setOnItemClickListener { _, _, i, _ -> index = i; play() }
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; visibility = View.GONE
            setPadding(dp(16), dp(20), dp(16), dp(20))
            background = fade(GradientDrawable.Orientation.LEFT_RIGHT, "#D91A1040", "#A6202860").apply { setStroke(dp(1), Color.parseColor("#55FFFFFF")) }
            addView(label("Channels", 24f, Color.parseColor("#FFD54F")).apply { setPadding(dp(14), 0, 0, dp(10)) })
            addView(list, LinearLayout.LayoutParams(-1, -1))
        }
        setContentView(FrameLayout(this).apply {
            addView(view)
            addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            addView(panel, FrameLayout.LayoutParams(dp(360), -1, Gravity.START))
        })
    }

    override fun onStart() {
        super.onStart()
        if (Store.playlist.isEmpty()) return finish()
        player = ExoPlayer.Builder(this).build().also {
            view.player = it
            limit(this, it)
            it.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    status.text = "Not working. Moving on..."
                    Store.playlist.getOrNull(index)?.let { c -> Store.dead.add(c.url) }
                    val next = (1 until Store.playlist.size).map { n -> (index + n) % Store.playlist.size }
                        .firstOrNull { i -> Store.playlist[i].url !in Store.dead }
                    if (next != null) view.postDelayed({ if (player != null) { index = next; play() } }, 1500)
                }
            })
        }
        play()
    }

    private fun play() {
        val c = Store.playlist.getOrNull(index) ?: return finish()
        if (playing >= 0 && playing != index) previous = playing
        playing = index
        upNext.text = "Channel ${index + 1} of ${Store.playlist.size}  •  Up next: ${Store.playlist[(index + 1) % Store.playlist.size].name}"
        heading.text = "${flag(c.country)} ${c.name}"
        status.text = "● LIVE"
        pause.text = "⏸ Pause"
        loadLogo(c, logo)
        star.text = if (c.save() in settings(this).getStringSet("list", emptySet())!!) "★ Favourite" else "☆ Favourite"
        adapter.notifyDataSetChanged()
        player?.run { setMediaItem(MediaItem.fromUri(c.url)); prepare(); play() }
        if (panel.visibility != View.VISIBLE) showBar()
        remember(c)
    }

    private fun remember(c: Channel) {
        val prefs = settings(this)
        val recent = listOf(c.save()) + prefs.getString("recent", "")!!.split("\n").filter { it.isNotEmpty() && it != c.save() }
        prefs.edit().putString("last", c.save()).putString("recent", recent.take(12).joinToString("\n")).apply()
        val counts = getSharedPreferences("counts", MODE_PRIVATE)
        counts.edit().putInt(c.save(), counts.getInt(c.save(), 0) + 1).apply()
    }

    private fun favourite() {
        val c = Store.playlist.getOrNull(index) ?: return
        val old = settings(this).getStringSet("list", emptySet())!!
        val add = c.save() !in old
        settings(this).edit().putStringSet("list", if (add) old + c.save() else old - c.save()).apply()
        star.text = if (add) "★ Favourite" else "☆ Favourite"
    }

    private fun toggle() {
        val p = player ?: return
        p.playWhenReady = !p.playWhenReady
        pause.text = if (p.playWhenReady) "⏸ Pause" else "▶ Play"
    }

    private fun zap(step: Int) {
        val size = Store.playlist.size
        if (size > 0) { index = (index + step + size) % size; play() }
    }

    private fun recall() {
        if (previous in Store.playlist.indices) { index = previous; play() }
    }

    private fun wake() {
        bar.removeCallbacks(hide)
        if (bar.visibility == View.VISIBLE) bar.postDelayed(hide, 6000)
    }

    private fun showBar() {
        bar.animate().cancel()
        bar.visibility = View.VISIBLE
        bar.alpha = 1f
        bar.translationY = 0f
        if (!bar.hasFocus()) pause.post { pause.requestFocus() }
        wake()
    }

    private fun openPanel() {
        bar.removeCallbacks(hide)
        bar.visibility = View.GONE
        panel.visibility = View.VISIBLE
        panel.translationX = -dp(360).toFloat()
        panel.animate().translationX(0f).setDuration(250).start()
        list.requestFocus()
        list.setSelectionFromTop(index, dp(160))
    }

    override fun onBackPressed() {
        when {
            panel.visibility == View.VISIBLE -> panel.visibility = View.GONE
            bar.visibility == View.VISIBLE -> { bar.removeCallbacks(hide); bar.visibility = View.GONE }
            else -> super.onBackPressed()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (code == KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
        val down = event.action == KeyEvent.ACTION_DOWN
        if (code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) { if (down) toggle(); return true }
        val open = panel.visibility == View.VISIBLE
        val step = when (code) {
            KeyEvent.KEYCODE_CHANNEL_UP -> 1
            KeyEvent.KEYCODE_CHANNEL_DOWN -> -1
            KeyEvent.KEYCODE_DPAD_UP -> if (open) 0 else 1
            KeyEvent.KEYCODE_DPAD_DOWN -> if (open) 0 else -1
            else -> 0
        }
        if (step != 0) { if (down) zap(step); return true }
        if (open) {
            if (code == KeyEvent.KEYCODE_DPAD_RIGHT) { panel.visibility = View.GONE; return true }
            return super.dispatchKeyEvent(event)
        }
        if (bar.visibility == View.VISIBLE) { wake(); return super.dispatchKeyEvent(event) }
        if (code == KeyEvent.KEYCODE_DPAD_LEFT) { if (down) openPanel(); return true }
        if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (!down) showBar()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onStop() {
        player?.release()
        player = null
        super.onStop()
    }
}
