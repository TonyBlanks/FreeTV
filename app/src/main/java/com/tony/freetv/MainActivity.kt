package com.tony.freetv

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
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

data class Channel(val name: String, val country: String, val url: String)

class MainActivity : Activity() {
    private var shown = listOf<Channel>()
    private val working = mutableListOf<Channel>()
    private lateinit var list: ListView
    private lateinit var search: EditText
    private lateinit var status: TextView
    private val pool = Executors.newFixedThreadPool(8)
    private var left = 0
    private val prefs by lazy { getSharedPreferences("favs", MODE_PRIVATE) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        status = TextView(this).apply { textSize = 20f; text = "Loading channels..." }
        search = EditText(this).apply { hint = "Search channel or country"; isSingleLine = true }
        list = ListView(this)
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 32, 48, 32)
            addView(status); addView(search); addView(list)
        })
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) = render()
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        list.setOnItemClickListener { _, _, i, _ ->
            startActivity(Intent(this, PlayerActivity::class.java).putExtra("url", shown[i].url))
        }
        list.setOnItemLongClickListener { _, _, i, _ ->
            val key = shown[i].url
            prefs.edit().putBoolean(key, !prefs.getBoolean(key, false)).apply()
            render()
            true
        }
        scan()
    }

    // Downloads each country's list, then keeps only the streams that answer.
    private fun scan() = thread {
        val found = SOURCES.flatMap { (country, link) ->
            runCatching { parse(country, URL(link).readText()) }.getOrDefault(emptyList())
        }.distinctBy { it.url }
        runOnUiThread {
            left = found.size
            if (found.isEmpty()) status.text = "No channels. Check the internet and reopen the app."
            found.forEach { c ->
                pool.execute {
                    val ok = answers(c.url)
                    runOnUiThread {
                        left--
                        if (ok) working.add(c)
                        status.text = "${working.size} channels found" + if (left > 0) "  (scanning, $left left)" else ""
                        if (left % 10 == 0 || (ok && working.size < 8)) render()
                    }
                }
            }
        }
    }

    private fun parse(country: String, text: String): List<Channel> {
        var name = ""
        return text.lines().mapNotNull { raw ->
            val line = raw.trim()
            if (line.startsWith("#EXTINF")) { name = line.substringAfterLast(","); null }
            else if (line.startsWith("http") && line.contains(".m3u8")) Channel(name, country, line)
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

    private fun render() {
        val q = search.text.toString().trim()
        val order = SOURCES.map { it.first }
        val position = list.firstVisiblePosition
        shown = working.filter { it.name.contains(q, true) || it.country.contains(q, true) }
            .sortedWith(compareBy({ !prefs.getBoolean(it.url, false) }, { order.indexOf(it.country) }, { it.name }))
        list.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, shown.map {
            val star = if (prefs.getBoolean(it.url, false)) "★ " else ""
            "$star${it.name}  —  ${it.country}"
        })
        list.setSelection(position)
    }
}
