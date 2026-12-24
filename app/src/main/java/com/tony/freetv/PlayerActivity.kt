package com.tony.freetv

import android.app.Activity
import android.widget.LinearLayout
import android.widget.HorizontalScrollView
import android.view.View
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

class PlayerActivity : Activity() {
    private var player: ExoPlayer? = null
    private lateinit var view: PlayerView
    private lateinit var banner: TextView
    private var index = 0
    private lateinit var strip: HorizontalScrollView
    private lateinit var chips: LinearLayout
    private val hide = Runnable { banner.animate().alpha(0f).setDuration(500).start() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        index = intent.getIntExtra("index", 0)
        view = PlayerView(this).apply {
            useController = false
            setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
        }
        banner = TextView(this).apply {
            textSize = 24f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#CC0B1D2A"))
            setPadding(48, 24, 48, 24)
        }
        chips = LinearLayout(this).apply { setPadding(24, 24, 24, 24) }
        strip = HorizontalScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#E60B1D2A"))
            visibility = View.GONE
            addView(chips)
        }
        setContentView(FrameLayout(this).apply {
            addView(view)
            addView(strip, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            addView(banner, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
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
                    show("Not working. Moving on...")
                    Store.playlist.getOrNull(index)?.let { c -> Store.dead.add(c.url) }
                    val next = (1 until Store.playlist.size).map { n -> (index + n) % Store.playlist.size }
                        .firstOrNull { i -> Store.playlist[i].url !in Store.dead }
                    if (next != null) { index = next; view.postDelayed({ if (player != null) play() }, 1500) }
                }
            })
        }
        play()
    }

    private fun play() {
        val c = Store.playlist.getOrNull(index) ?: return finish()
        show("${c.name}  •  ${c.country}")
        getSharedPreferences("favs", MODE_PRIVATE).edit().putString("last", c.save()).apply()
        val prefs = getSharedPreferences("favs", MODE_PRIVATE)
        val recent = listOf(c.save()) + prefs.getString("recent", "")!!.split("\n").filter { it.isNotEmpty() && it != c.save() }
        prefs.edit().putString("recent", recent.take(12).joinToString("\n")).apply()
        val counts = getSharedPreferences("counts", MODE_PRIVATE)
        counts.edit().putInt(c.save(), counts.getInt(c.save(), 0) + 1).apply()
        player?.run { setMediaItem(MediaItem.fromUri(c.url)); prepare(); play() }
    }

    private fun show(text: String) {
        banner.removeCallbacks(hide)
        banner.text = text
        banner.alpha = 1f
        banner.postDelayed(hide, 4000)
    }

    private fun openStrip() {
        chips.removeAllViews()
        val from = maxOf(0, index - 15)
        for (i in from until minOf(Store.playlist.size, index + 16)) {
            val c = Store.playlist[i]
            val chip = TextView(this).apply {
                text = "${flag(c.country)} ${c.name}"
                textSize = 18f
                setTextColor(Color.WHITE)
                setPadding(32, 24, 32, 24)
                isFocusable = true
                isClickable = true
                setOnFocusChangeListener { v, on -> v.setBackgroundColor(Color.parseColor(if (on) "#3D6B8C" else "#172A3A")) }
                setBackgroundColor(Color.parseColor("#172A3A"))
                setOnClickListener { index = i; play() }
            }
            chips.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = 16 })
        }
        strip.visibility = View.VISIBLE
        chips.getChildAt(index - from)?.let { v -> v.post { v.requestFocus() } }
    }

    override fun onBackPressed() {
        if (strip.visibility == View.VISIBLE) strip.visibility = View.GONE else super.onBackPressed()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (strip.visibility == View.VISIBLE) return super.dispatchKeyEvent(event)
        if (event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER) {
            if (event.action == KeyEvent.ACTION_UP) openStrip()
            return true
        }
        val step = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> 1
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> -1
            else -> return super.dispatchKeyEvent(event)
        }
        val size = Store.playlist.size
        if (event.action == KeyEvent.ACTION_DOWN && size > 0) {
            index = (index + step + size) % size
            play()
        }
        return true
    }

    override fun onStop() {
        player?.release()
        player = null
        super.onStop()
    }
}
