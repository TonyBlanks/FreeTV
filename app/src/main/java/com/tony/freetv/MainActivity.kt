package com.tony.freetv

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.*
import org.json.JSONArray
import java.net.URL
import kotlin.concurrent.thread

// Optional: raw GitHub link to your channels.json, so you can edit channels without rebuilding.
const val REMOTE_LIST = ""

data class Channel(val name: String, val country: String, val url: String)

class MainActivity : Activity() {
    private var all = listOf<Channel>()
    private var shown = listOf<Channel>()
    private lateinit var list: ListView
    private lateinit var search: EditText
    private val prefs by lazy { getSharedPreferences("favs", MODE_PRIVATE) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        search = EditText(this).apply { hint = "Search channel or country"; isSingleLine = true }
        list = ListView(this)
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 32, 48, 32)
            addView(TextView(context).apply { text = "Free TV  •  Hold OK to favourite"; textSize = 22f })
            addView(search)
            addView(list)
        })
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) = render()
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        list.setOnItemClickListener { _, _, i, _ -> open(shown[i]) }
        list.setOnItemLongClickListener { _, _, i, _ ->
            val key = shown[i].name
            prefs.edit().putBoolean(key, !prefs.getBoolean(key, false)).apply()
            render()
            true
        }
        all = parse(assets.open("channels.json").bufferedReader().use { it.readText() })
        render()
        list.requestFocus()
        if (REMOTE_LIST.isNotEmpty()) thread {
            runCatching { parse(URL(REMOTE_LIST).readText()) }
                .onSuccess { runOnUiThread { all = it; render() } }
        }
    }

    private fun parse(json: String): List<Channel> {
        val a = JSONArray(json)
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Channel(o.getString("name"), o.getString("country"), o.optString("url"))
        }
    }

    private fun render() {
        val q = search.text.toString().trim()
        shown = all.filter { it.name.contains(q, true) || it.country.contains(q, true) }
            .sortedByDescending { prefs.getBoolean(it.name, false) }
        list.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, shown.map {
            val star = if (prefs.getBoolean(it.name, false)) "★ " else ""
            val note = if (it.url.isEmpty()) "  (search YouTube)" else ""
            "$star${it.name}  —  ${it.country}$note"
        })
    }

    private fun open(c: Channel) {
        val isStream = c.url.contains(".m3u8")
        val intent = if (isStream) {
            Intent(this, PlayerActivity::class.java).putExtra("url", c.url)
        } else {
            val link = c.url.ifEmpty {
                "https://www.youtube.com/results?search_query=" + Uri.encode("${c.name} ${c.country} live")
            }
            Intent(Intent.ACTION_VIEW, Uri.parse(link))
        }
        runCatching { startActivity(intent) }
            .onFailure { Toast.makeText(this, "Install YouTube or a browser", Toast.LENGTH_LONG).show() }
    }
}
