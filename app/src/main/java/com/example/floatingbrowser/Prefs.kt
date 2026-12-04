package com.example.floatingbrowser

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

data class Bookmark(val url: String, val title: String, val favicon: String?)

/** All persistent state: settings, last session, window geometry and bookmarks. */
class Prefs(context: Context) {

    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("floating_browser", Context.MODE_PRIVATE)

    companion object {
        const val KEY_DESKTOP = "desktop_mode"
        private const val KEY_LAST_URL = "last_url"
        private const val KEY_WIN_X = "win_x"
        private const val KEY_WIN_Y = "win_y"
        private const val KEY_WIN_W = "win_w"
        private const val KEY_WIN_H = "win_h"
        private const val KEY_BOOKMARKS = "bookmarks"
    }

    var lastUrl: String?
        get() = sp.getString(KEY_LAST_URL, null)
        set(value) {
            sp.edit().putString(KEY_LAST_URL, value).apply()
        }

    var desktopMode: Boolean
        get() = sp.getBoolean(KEY_DESKTOP, false)
        set(value) {
            sp.edit().putBoolean(KEY_DESKTOP, value).apply()
        }

    val winX: Int get() = sp.getInt(KEY_WIN_X, -1)
    val winY: Int get() = sp.getInt(KEY_WIN_Y, -1)
    val winW: Int get() = sp.getInt(KEY_WIN_W, -1)
    val winH: Int get() = sp.getInt(KEY_WIN_H, -1)

    fun saveWindow(x: Int, y: Int, w: Int, h: Int) {
        sp.edit().putInt(KEY_WIN_X, x).putInt(KEY_WIN_Y, y)
            .putInt(KEY_WIN_W, w).putInt(KEY_WIN_H, h).apply()
    }

    fun registerListener(l: SharedPreferences.OnSharedPreferenceChangeListener) =
        sp.registerOnSharedPreferenceChangeListener(l)

    fun unregisterListener(l: SharedPreferences.OnSharedPreferenceChangeListener) =
        sp.unregisterOnSharedPreferenceChangeListener(l)

    // ---- Bookmarks (stored as a JSON array) ----

    @Synchronized
    fun bookmarks(): List<Bookmark> {
        val raw = sp.getString(KEY_BOOKMARKS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Bookmark(
                    o.getString("url"),
                    o.optString("title", ""),
                    if (o.has("icon")) o.getString("icon") else null
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun saveBookmarks(list: List<Bookmark>) {
        val arr = JSONArray()
        list.forEach { b ->
            val o = JSONObject()
            o.put("url", b.url)
            o.put("title", b.title)
            if (b.favicon != null) o.put("icon", b.favicon)
            arr.put(o)
        }
        sp.edit().putString(KEY_BOOKMARKS, arr.toString()).apply()
    }

    @Synchronized
    fun isBookmarked(url: String): Boolean {
        val n = UrlUtils.normalize(url)
        return bookmarks().any { UrlUtils.normalize(it.url) == n }
    }

    /** Returns false if the page was already bookmarked. */
    @Synchronized
    fun addBookmark(b: Bookmark): Boolean {
        val list = bookmarks().toMutableList()
        val n = UrlUtils.normalize(b.url)
        if (list.any { UrlUtils.normalize(it.url) == n }) return false
        list.add(0, b)
        saveBookmarks(list)
        return true
    }

    @Synchronized
    fun removeBookmark(url: String) {
        val n = UrlUtils.normalize(url)
        saveBookmarks(bookmarks().filter { UrlUtils.normalize(it.url) != n })
    }
}

object Icons {
    fun encode(bitmap: Bitmap?): String? {
        if (bitmap == null) return null
        return try {
            val scaled = Bitmap.createScaledBitmap(bitmap, 64, 64, true)
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } catch (e: Exception) {
            null
        }
    }

    fun decode(data: String?): Bitmap? {
        if (data == null) return null
        return try {
            val bytes = Base64.decode(data, Base64.NO_WRAP)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (e: Exception) {
            null
        }
    }
}
