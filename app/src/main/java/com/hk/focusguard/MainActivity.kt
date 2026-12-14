package com.hk.focusguard

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

data class AppRow(
    val pkg: String,
    val label: String,
    val icon: Drawable?,
    val usedMs: Long,
    val limitMin: Int?,
    val pendingMin: Int?,
)

private class Loaded(val total: Long, val week: LongArray, val rows: List<AppRow>, val reels: Map<String, Int>)

class MainActivity : Activity() {
    private val exec = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())
    private val rows = ArrayList<AppRow>()
    private val rowAdapter = RowAdapter()
    private lateinit var totalText: TextView
    private lateinit var chart: WeekChartView
    private lateinit var permBox: LinearLayout
    private lateinit var reelsCount: TextView
    private lateinit var reelsBreakdown: TextView
    private lateinit var notchValue: TextView

    // -1 = no limit, 0 = block completely, else minutes per day
    private val presets = intArrayOf(-1, 0, 15, 30, 45, 60, 90, 120, 180)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(8))
        }
        header.addView(tv("FocusGuard", 26f, Color.WHITE, bold = true))
        header.addView(tv("Screen time today", 14f, MUTED).apply { setPadding(0, dp(16), 0, 0) })
        totalText = tv("—", 40f, ACCENT, bold = true)
        header.addView(totalText)
        chart = WeekChartView(this)
        header.addView(chart, LinearLayout.LayoutParams(MATCH, dp(150)).apply { topMargin = dp(12) })
        header.addView(buildReelsCard())
        header.addView(buildNotchRow())
        permBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        header.addView(permBox)
        header.addView(tv("Tap an app to set a daily limit", 14f, MUTED).apply {
            setPadding(0, dp(20), 0, dp(4))
        })

        val list = ListView(this).apply {
            divider = null
            setBackgroundColor(BG)
            addHeaderView(header, null, false)
            adapter = rowAdapter
            setOnItemClickListener { parent, _, position, _ ->
                (parent.getItemAtPosition(position) as? AppRow)?.let { showLimitDialog(it) }
            }
        }
        setContentView(list)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onDestroy() {
        exec.shutdownNow()
        super.onDestroy()
    }

    private fun refresh() {
        val hasUsage = UsageRepo.hasPermission(this)
        val hasA11y = isAccessibilityOn()
        permBox.removeAllViews()
        if (!hasUsage) {
            permBox.addView(permCard(
                "Step 1 · Allow Usage Access",
                "Find FocusGuard in the list and switch it on. This lets the app measure your screen time.",
            ) { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) })
        }
        if (!hasA11y) {
            permBox.addView(permCard(
                "Step 2 · Turn on the blocker",
                "Accessibility → Installed apps → FocusGuard blocker → On. If it's greyed out: " +
                    "App info → ⋮ menu → Allow restricted settings, then try again.",
            ) { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
        }
        notchValue.text = notchModeName(LimitStore.overlayMode(this))
        if (!hasUsage) {
            totalText.text = "—"
            showReels(ReelStore.today(this))
            return
        }
        exec.execute {
            val data = load()
            ui.post {
                if (isFinishing || isDestroyed) return@post
                totalText.text = fmtDuration(data.total)
                chart.values = data.week
                rows.clear()
                rows.addAll(data.rows)
                rowAdapter.notifyDataSetChanged()
                showReels(data.reels)
            }
        }
    }

    private fun load(): Loaded {
        val excluded = UsageRepo.excludedPackages(this)
        val today = UsageRepo.today(this)
        val week = LongArray(7) { i ->
            val daysAgo = 6 - i
            if (daysAgo == 0) {
                UsageRepo.totalOf(today, excluded)
            } else {
                val day = UsageRepo.usage(this, UsageRepo.startOfDay(daysAgo), UsageRepo.startOfDay(daysAgo - 1))
                UsageRepo.totalOf(day, excluded)
            }
        }

        val pm = packageManager
        val launch = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val resolved = pm.queryIntentActivities(launch, 0)
        val pkgs = resolved.map { it.activityInfo.packageName }.toSet() - excluded

        val list = pkgs.map { p ->
            val info = try { pm.getApplicationInfo(p, 0) } catch (e: Exception) { null }
            AppRow(
                pkg = p,
                label = info?.let { pm.getApplicationLabel(it).toString() } ?: p,
                icon = info?.let { pm.getApplicationIcon(it) },
                usedMs = today[p] ?: 0L,
                limitMin = LimitStore.get(this, p),
                pendingMin = LimitStore.pending(this, p),
            )
        }.sortedWith(
            compareByDescending<AppRow> { it.limitMin != null }
                .thenByDescending { it.usedMs }
                .thenBy { it.label.lowercase() }
        )
        return Loaded(week[6], week, list, ReelStore.today(this))
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(14))
        background = GradientDrawable().apply {
            setColor(CARD)
            cornerRadius = dp(14).toFloat()
        }
        layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) }
    }

    private fun buildReelsCard(): View {
        val c = card()
        c.addView(tv("Reels & Shorts swiped today", 13f, MUTED))
        reelsCount = tv("0", 30f, Color.WHITE, bold = true)
        c.addView(reelsCount)
        reelsBreakdown = tv("Open Instagram Reels or YouTube Shorts to start counting", 13f, MUTED)
        c.addView(reelsBreakdown)
        return c
    }

    private fun showReels(reels: Map<String, Int>) {
        reelsCount.text = reels.values.sum().toString()
        reelsBreakdown.text = if (reels.isEmpty()) "Open Instagram Reels or YouTube Shorts to start counting"
        else reels.entries.sortedByDescending { it.value }
            .joinToString(" · ") { "${ReelStore.APPS[it.key] ?: it.key} ${it.value}" }
    }

    private fun notchModeName(mode: Int): String = when (mode) {
        0 -> "Off"
        2 -> "Always"
        else -> "In reels apps"
    }

    private fun buildNotchRow(): View {
        val c = card()
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(tv("Counter near camera notch", 15f, Color.WHITE, bold = true))
        col.addView(tv("Shows ▶ reels count and time around the camera", 12f, MUTED))
        row.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
        notchValue = tv("", 14f, ACCENT, bold = true)
        row.addView(notchValue)
        c.addView(row)
        c.setOnClickListener {
            val names = arrayOf("Off", "In reels apps", "Always")
            AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Counter near camera notch")
                .setSingleChoiceItems(names, LimitStore.overlayMode(this)) { d, which ->
                    LimitStore.setOverlayMode(this, which)
                    notchValue.text = notchModeName(which)
                    BlockerService.instance?.updateOverlay(refreshTime = true)
                    d.dismiss()
                }
                .show()
        }
        return c
    }

    private fun isAccessibilityOn(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.split(':').any { it.startsWith("$packageName/") && it.endsWith("BlockerService") }
    }

    private fun permCard(title: String, body: String, onClick: () -> Unit): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                setColor(CARD)
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), ACCENT)
            }
            setOnClickListener { onClick() }
        }
        card.addView(tv(title, 16f, Color.WHITE, bold = true))
        card.addView(tv(body, 13f, MUTED).apply { setPadding(0, dp(4), 0, 0) })
        card.addView(tv("Open settings →", 14f, ACCENT, bold = true).apply { setPadding(0, dp(8), 0, 0) })
        card.layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) }
        return card
    }

    private fun showLimitDialog(row: AppRow) {
        val labels = presets.map {
            when (it) {
                -1 -> "No limit"
                0 -> "Block completely"
                else -> "${fmtLimit(it)} per day"
            }
        }.toTypedArray()
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(row.label)
            .setItems(labels) { _, which ->
                val v = presets[which]
                val now = LimitStore.set(this, row.pkg, if (v < 0) null else v)
                val msg = if (now) "Limit saved"
                else "Hard mode: loosening a limit only takes effect tomorrow"
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                refresh()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private inner class RowAdapter : BaseAdapter() {
        override fun getCount(): Int = rows.size
        override fun getItem(position: Int): Any = rows[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val holder: Holder
            val view: View
            if (convertView == null) {
                holder = Holder()
                view = holder.build()
                view.tag = holder
            } else {
                view = convertView
                holder = convertView.tag as Holder
            }
            holder.bind(rows[position])
            return view
        }
    }

    private inner class Holder {
        lateinit var icon: ImageView
        lateinit var name: TextView
        lateinit var sub: TextView
        lateinit var bar: ProgressBar

        fun build(): View {
            val ctx = this@MainActivity
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(20), dp(10), dp(20), dp(10))
            }
            icon = ImageView(ctx)
            row.addView(icon, LinearLayout.LayoutParams(dp(40), dp(40)))
            val col = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), 0, 0, 0)
            }
            name = tv("", 16f, Color.WHITE)
            sub = tv("", 13f, MUTED)
            bar = ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000 }
            col.addView(name)
            col.addView(sub)
            col.addView(bar, LinearLayout.LayoutParams(MATCH, dp(6)).apply { topMargin = dp(6) })
            row.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
            return row
        }

        fun bind(r: AppRow) {
            icon.setImageDrawable(r.icon)
            name.text = r.label
            val lim = r.limitMin
            val over = lim != null && r.usedMs >= lim * 60_000L

            val parts = mutableListOf("${fmtDuration(r.usedMs)} today")
            if (lim != null) parts.add(if (lim == 0) "always blocked" else "limit ${fmtLimit(lim)}")
            val pend = r.pendingMin
            if (pend != null) parts.add(if (pend < 0) "no limit from tomorrow" else "${fmtLimit(pend)} from tomorrow")
            sub.text = parts.joinToString(" · ")
            sub.setTextColor(if (over) RED else MUTED)

            if (lim != null && lim > 0) {
                bar.visibility = View.VISIBLE
                val frac = r.usedMs.toDouble() / (lim * 60_000.0)
                bar.progress = (frac * 1000).toInt().coerceIn(0, 1000)
                bar.progressTintList = ColorStateList.valueOf(if (over) RED else ACCENT)
            } else {
                bar.visibility = View.GONE
            }
        }
    }
}
