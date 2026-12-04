package com.example.floatingbrowser

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

private val BG = 0xFF0E1013.toInt()
private val CARD = 0xFF181B21.toInt()
private val TXT = 0xFFE8EAED.toInt()
private val SUB = 0xFF8A93A0.toInt()
private val ACC = 0xFF5B8CFF.toInt()

/** The single Home screen: launch button, permission status, tile tip and bookmarks. */
class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var content: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)

        val scroll = ScrollView(this)
        scroll.setBackgroundColor(BG)
        content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(dp(20), dp(20), dp(20), dp(32))
        scroll.addView(content)
        setContentView(scroll)

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        content.removeAllViews()

        // ---- header
        val header = LinearLayout(this)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL

        val logo = ImageView(this)
        logo.setImageResource(R.drawable.ic_browser)
        logo.setColorFilter(Color.WHITE)
        logo.setPadding(dp(11), dp(11), dp(11), dp(11))
        val circle = GradientDrawable()
        circle.shape = GradientDrawable.OVAL
        circle.setColor(ACC)
        logo.background = circle
        header.addView(logo, LinearLayout.LayoutParams(dp(48), dp(48)))

        val titles = LinearLayout(this)
        titles.orientation = LinearLayout.VERTICAL
        titles.setPadding(dp(12), 0, 0, 0)
        titles.addView(text("Floating Browser", 22f, TXT, true))
        titles.addView(text("Browse on top of any game", 13f, SUB, false))
        header.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))

        val settingsBtn = pill("Settings", false)
        settingsBtn.setOnClickListener { showSettings() }
        header.addView(settingsBtn, LinearLayout.LayoutParams(-2, dp(36)))
        content.addView(header)

        // ---- overlay permission card
        if (!Settings.canDrawOverlays(this)) {
            val card = card()
            card.addView(text("Permission needed", 15f, TXT, true))
            val body = text(
                "Allow \"Display over other apps\" so the browser can float above your games.",
                13f, SUB, false
            )
            body.setPadding(0, dp(4), 0, dp(12))
            card.addView(body)
            val grant = pill("Grant permission", true)
            grant.setOnClickListener { requestOverlayPermission() }
            card.addView(grant, LinearLayout.LayoutParams(-2, dp(40)))
            content.addView(card, cardParams(20))
        }

        // ---- main launch button
        val launch = bigButton("Open floating browser")
        launch.setOnClickListener { launchBrowser(null) }
        content.addView(launch, cardParams(20))

        val last = prefs.lastUrl
        if (last != null) {
            val hint = text("Continues from ${UrlUtils.host(last)}", 12f, SUB, false)
            hint.gravity = Gravity.CENTER
            hint.setPadding(0, dp(8), 0, 0)
            content.addView(hint)
        }

        // ---- tile tip
        val tip = card()
        tip.addView(text("Open it from inside a game", 15f, TXT, true))
        val tipBody = text(
            "Swipe down to open Quick Settings, tap the pencil / Edit button, and drag the " +
                "\"Floating Browser\" tile into your active tiles. Tap it any time to open the browser.",
            13f, SUB, false
        )
        tipBody.setPadding(0, dp(4), 0, 0)
        tip.addView(tipBody)
        content.addView(tip, cardParams(16))

        // ---- bookmarks
        val marks = prefs.bookmarks()
        val bmHeader = text("Bookmarks", 17f, TXT, true)
        bmHeader.setPadding(0, dp(24), 0, dp(8))
        content.addView(bmHeader)

        if (marks.isEmpty()) {
            content.addView(
                text("No bookmarks yet. Tap the star in the floating browser to save a page here.", 13f, SUB, false)
            )
        } else {
            for (b in marks) content.addView(bookmarkRow(b), cardParams(8))
        }
    }

    private fun bookmarkRow(b: Bookmark): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(14), dp(10), dp(6), dp(10))
        row.background = RippleDrawable(
            ColorStateList.valueOf(0x22FFFFFF), roundedBg(CARD, 14), null
        )
        row.isClickable = true
        row.setOnClickListener { launchBrowser(b.url) }

        val icon = ImageView(this)
        val bmp = Icons.decode(b.favicon)
        if (bmp != null) {
            icon.setImageBitmap(bmp)
        } else {
            icon.setImageResource(R.drawable.ic_browser)
            icon.setColorFilter(SUB)
        }
        row.addView(icon, LinearLayout.LayoutParams(dp(28), dp(28)))

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(12), 0, dp(8), 0)
        val title = text(b.title.ifBlank { UrlUtils.host(b.url) }, 15f, TXT, false)
        title.maxLines = 1
        title.ellipsize = TextUtils.TruncateAt.END
        val sub = text(UrlUtils.host(b.url), 12f, SUB, false)
        sub.maxLines = 1
        sub.ellipsize = TextUtils.TruncateAt.END
        col.addView(title)
        col.addView(sub)
        row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))

        val del = ImageButton(this)
        del.setImageResource(R.drawable.ic_close)
        del.setColorFilter(SUB)
        del.contentDescription = "Delete bookmark"
        del.setPadding(dp(10), dp(10), dp(10), dp(10))
        del.setBackgroundColor(Color.TRANSPARENT)
        del.setOnClickListener {
            prefs.removeBookmark(b.url)
            Toast.makeText(this, "Bookmark removed", Toast.LENGTH_SHORT).show()
            render()
        }
        row.addView(del, LinearLayout.LayoutParams(dp(40), dp(40)))
        return row
    }

    // ---- actions

    private fun launchBrowser(url: String?) {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Grant the overlay permission first", Toast.LENGTH_SHORT).show()
            requestOverlayPermission()
            return
        }
        startForegroundService(FloatingBrowserService.showIntent(this, url))
        moveTaskToBack(true)
    }

    private fun requestOverlayPermission() {
        startActivity(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
        )
    }

    private fun showSettings() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(24), dp(12), dp(24), dp(4))

        val sw = Switch(this)
        sw.text = "Desktop mode"
        sw.textSize = 16f
        sw.setTextColor(TXT)
        sw.isChecked = prefs.desktopMode
        sw.setOnCheckedChangeListener { _, checked -> prefs.desktopMode = checked }
        box.addView(sw)

        val info = text(
            "Requests desktop versions of websites. Applies right away if the browser is open.",
            12f, SUB, false
        )
        info.setPadding(0, dp(6), 0, 0)
        box.addView(info)

        AlertDialog.Builder(this)
            .setTitle("Settings")
            .setView(box)
            .setPositiveButton("Done", null)
            .show()
    }

    // ---- small view helpers

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    private fun roundedBg(color: Int, radiusDp: Int): GradientDrawable {
        val d = GradientDrawable()
        d.shape = GradientDrawable.RECTANGLE
        d.cornerRadius = dp(radiusDp).toFloat()
        d.setColor(color)
        return d
    }

    private fun text(s: String, size: Float, color: Int, bold: Boolean): TextView {
        val t = TextView(this)
        t.text = s
        t.textSize = size
        t.setTextColor(color)
        if (bold) t.setTypeface(t.typeface, android.graphics.Typeface.BOLD)
        return t
    }

    private fun card(): LinearLayout {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.setPadding(dp(16), dp(14), dp(16), dp(14))
        c.background = roundedBg(CARD, 14)
        return c
    }

    private fun cardParams(topDp: Int): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.topMargin = dp(topDp)
        return lp
    }

    private fun pill(label: String, filled: Boolean): TextView {
        val t = text(label, 13f, if (filled) Color.WHITE else TXT, true)
        t.gravity = Gravity.CENTER
        t.setPadding(dp(16), 0, dp(16), 0)
        t.background = RippleDrawable(
            ColorStateList.valueOf(0x33FFFFFF),
            roundedBg(if (filled) ACC else CARD, 20), null
        )
        t.isClickable = true
        return t
    }

    private fun bigButton(label: String): TextView {
        val t = text(label, 17f, Color.WHITE, true)
        t.gravity = Gravity.CENTER
        t.minHeight = dp(56)
        t.background = RippleDrawable(
            ColorStateList.valueOf(0x33FFFFFF), roundedBg(ACC, 28), null
        )
        t.isClickable = true
        return t
    }
}
