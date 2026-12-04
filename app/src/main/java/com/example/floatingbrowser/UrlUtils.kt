package com.example.floatingbrowser

import android.net.Uri

object UrlUtils {
    const val HOME_URL = "https://www.google.com"
    private const val SEARCH_URL = "https://www.google.com/search?q="

    /** Turns whatever the user typed into a loadable URL (address or search query). */
    fun resolve(input: String): String {
        val t = input.trim()
        if (t.isEmpty()) return HOME_URL
        val lower = t.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://")) return t
        val looksLikeAddress = !t.contains(' ') &&
            (t.contains('.') || lower.startsWith("localhost"))
        return if (looksLikeAddress) "https://$t" else SEARCH_URL + Uri.encode(t)
    }

    /** Used to detect duplicate bookmarks (ignores scheme, "www.", fragment and trailing slash). */
    fun normalize(url: String): String {
        var u = url.trim().lowercase().substringBefore('#')
        u = u.removePrefix("https://").removePrefix("http://").removePrefix("www.")
        return u.trimEnd('/')
    }

    fun host(url: String): String = Uri.parse(url).host?.removePrefix("www.") ?: url
}
