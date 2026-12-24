package com.tony.freetv

import android.app.Activity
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
        setContentView(FrameLayout(this).apply {
            addView(view)
            addView(banner, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        })
    }

    override fun onStart() {
        super.onStart()
        if (Store.playlist.isEmpty()) return finish()
        player = ExoPlayer.Builder(this).build().also {
            view.player = it
            it.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) = show("Not working. Press up or down.")
            })
        }
        play()
    }

    private fun play() {
        val c = Store.playlist.getOrNull(index) ?: return finish()
        show("${c.name}  •  ${c.country}")
        getSharedPreferences("favs", MODE_PRIVATE).edit().putString("last", c.save()).apply()
        player?.run { setMediaItem(MediaItem.fromUri(c.url)); prepare(); play() }
    }

    private fun show(text: String) {
        banner.removeCallbacks(hide)
        banner.text = text
        banner.alpha = 1f
        banner.postDelayed(hide, 4000)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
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
