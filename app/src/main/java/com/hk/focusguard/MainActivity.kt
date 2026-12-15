package com.hk.focusguard

import android.content.Context
import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class AppRow(
    val pkg: String,
    val label: String,
    val icon: ImageBitmap?,
    val usedMs: Long,
    val limitMin: Int?,
    val pendingMin: Int?,
)

data class DashData(
    val total: Long,
    val week: List<Long>,
    val avg: Long,
    val rows: List<AppRow>,
    val reels: Map<String, Int>,
    val reelIcons: Map<String, ImageBitmap>,
)

class MainActivity : ComponentActivity() {
    private var refreshKey by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        setContent { FocusTheme { Dashboard(refreshKey) } }
    }

    override fun onResume() {
        super.onResume()
        refreshKey++
    }
}

// ---------------------------------------------------------------- data

fun isAccessibilityOn(ctx: Context): Boolean {
    val enabled = Settings.Secure.getString(
        ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ) ?: return false
    return enabled.split(':').any { it.startsWith("${ctx.packageName}/") && it.endsWith("ReelsCounterService") }
}

fun loadDash(ctx: Context, hasUsage: Boolean): DashData {
    val excluded = UsageRepo.excludedPackages(ctx)
    val today = if (hasUsage) UsageRepo.today(ctx) else emptyMap()
    val week = (6 downTo 0).map { daysAgo ->
        when {
            !hasUsage -> 0L
            daysAgo == 0 -> UsageRepo.totalOf(today, excluded)
            else -> UsageRepo.totalOf(
                UsageRepo.usage(ctx, UsageRepo.startOfDay(daysAgo), UsageRepo.startOfDay(daysAgo - 1)),
                excluded,
            )
        }
    }
    val past = week.dropLast(1).filter { it > 0 }
    val avg = if (past.isEmpty()) 0L else past.sum() / past.size

    val pm = ctx.packageManager
    val launch = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    @Suppress("DEPRECATION")
    val resolved = pm.queryIntentActivities(launch, 0)
    val pkgs = resolved.map { it.activityInfo.packageName }.toSet() - excluded
    val rows = pkgs.map { p ->
        val info = try { pm.getApplicationInfo(p, 0) } catch (e: Exception) { null }
        AppRow(
            pkg = p,
            label = info?.let { pm.getApplicationLabel(it).toString() } ?: p,
            icon = info?.let { try { iconBitmap(pm.getApplicationIcon(it)) } catch (e: Exception) { null } },
            usedMs = today[p] ?: 0L,
            limitMin = LimitStore.get(ctx, p),
            pendingMin = LimitStore.pending(ctx, p),
        )
    }.sortedWith(compareByDescending<AppRow> { it.usedMs }.thenBy { it.label.lowercase() })

    val reels = ReelStore.today(ctx)
    val reelIcons = reels.keys.mapNotNull { p ->
        try { p to iconBitmap(pm.getApplicationIcon(p)) } catch (e: Exception) { null }
    }.toMap()
    return DashData(week.last(), week, avg, rows, reels, reelIcons)
}

// ---------------------------------------------------------------- screen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Dashboard(refreshKey: Int) {
    val ctx = LocalContext.current
    var data by remember { mutableStateOf<DashData?>(null) }
    var hasUsage by remember { mutableStateOf(true) }
    var hasA11y by remember { mutableStateOf(true) }
    var overlayMode by remember { mutableIntStateOf(1) }
    var sheetRow by remember { mutableStateOf<AppRow?>(null) }
    var reloadTick by remember { mutableIntStateOf(0) }
    var hasOverlay by remember { mutableStateOf(true) }
    var batteryOk by remember { mutableStateOf(true) }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    LaunchedEffect(refreshKey, reloadTick) {
        val u = UsageRepo.hasPermission(ctx)
        hasUsage = u
        hasA11y = isAccessibilityOn(ctx)
        hasOverlay = Settings.canDrawOverlays(ctx)
        batteryOk = (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .isIgnoringBatteryOptimizations(ctx.packageName)
        if (u) GuardService.start(ctx)
        overlayMode = LimitStore.overlayMode(ctx)
        data = withContext(Dispatchers.IO) { loadDash(ctx, u) }
    }

    val bars = WindowInsets.systemBars.asPaddingValues()
    Box(Modifier.fillMaxSize().background(Fg.Bg)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = bars.calculateTopPadding() + 16.dp,
                bottom = bars.calculateBottomPadding() + 28.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item { Header() }
            if (!hasUsage) {
                item {
                    PermissionCard(
                        step = "STEP 1",
                        title = "Allow Usage Access",
                        body = "Find FocusGuard in the list and switch it on so it can measure your screen time.",
                    ) { ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
                }
            }
            if (!hasOverlay) {
                item {
                    PermissionCard(
                        step = "STEP 2",
                        title = "Allow display over other apps",
                        body = "Lets FocusGuard show the Time's up screen on top of a blocked app.",
                    ) {
                        ctx.startActivity(
                            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                        )
                    }
                }
            }
            if (hasUsage && hasOverlay && !batteryOk) {
                item {
                    PermissionCard(
                        step = "RECOMMENDED",
                        title = "Keep the blocker running",
                        body = "Find FocusGuard and choose Don't optimise / Unrestricted, so your phone doesn't stop the blocker.",
                    ) { ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                }
            }

            val d = data
            if (d == null) {
                item {
                    Box(Modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Fg.Mint)
                    }
                }
            } else {
                item { HeroCard(d) }
                item { WeekCard(d.week, d.avg) }
                item {
                    ReelsCard(d, hasA11y) { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                }
                item {
                    NotchCard(overlayMode, d.reels.values.sum(), d.total, hasA11y) { m ->
                        LimitStore.setOverlayMode(ctx, m)
                        overlayMode = m
                        ReelsCounterService.instance?.updateOverlay(refreshTime = true)
                    }
                }

                val limited = d.rows.filter { it.limitMin != null || it.pendingMin != null }
                val others = d.rows.filter { it.limitMin == null && it.pendingMin == null }
                if (limited.isNotEmpty()) {
                    item { SectionTitle("Your limits", "${limited.size} apps") }
                    items(limited, key = { "l_" + it.pkg }) { r -> AppCard(r) { sheetRow = r } }
                }
                item { SectionTitle("All apps", "Tap to set a daily limit") }
                items(others, key = { "o_" + it.pkg }) { r -> AppCard(r) { sheetRow = r } }
            }
        }
    }

    val row = sheetRow
    if (row != null) {
        LimitSheet(
            row = row,
            onDismiss = { sheetRow = null },
            onPick = { minutes ->
                val now = LimitStore.set(ctx, row.pkg, minutes)
                val msg = if (now) "Limit saved" else "Hard mode: loosening starts tomorrow"
                Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                sheetRow = null
                reloadTick++
            },
        )
    }
}

@Composable
private fun Header() {
    val date = remember { SimpleDateFormat("EEEE, d MMM", Locale.getDefault()).format(Date()) }
    Column(Modifier.padding(bottom = 4.dp)) {
        Text(
            date.uppercase(Locale.getDefault()),
            color = Fg.Muted, fontSize = 12.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(2.dp))
        Text("FocusGuard", color = Fg.Text, fontSize = 32.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SectionTitle(title: String, hint: String) {
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp, start = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(title, color = Fg.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Text(hint, color = Fg.Muted, fontSize = 12.sp)
    }
}

@Composable
private fun PermissionCard(step: String, title: String, body: String, onClick: () -> Unit) {
    FgCard(borderColor = Fg.Amber.copy(alpha = 0.6f), onClick = onClick) {
        Text(step, color = Fg.Amber, fontSize = 11.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(title, color = Fg.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(body, color = Fg.Muted, fontSize = 13.sp, lineHeight = 18.sp)
        Spacer(Modifier.height(12.dp))
        Box(
            Modifier.clip(RoundedCornerShape(50)).background(Fg.Amber).padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text("Open settings", color = Color(0xFF3A2A00), fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
}

// ---------------------------------------------------------------- hero ring

@Composable
private fun HeroCard(d: DashData) {
    val goal = if (d.avg > 0) d.avg else 4 * 3_600_000L
    val target = (d.total.toFloat() / goal).coerceIn(0f, 1f)
    val progress by animateFloatAsState(target, tween(1000), label = "ring")
    val over = d.total > goal
    val limits = d.rows.count { it.limitMin != null }
    val overLimit = d.rows.count { r -> r.limitMin != null && r.usedMs >= r.limitMin * 60_000L }

    FgCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(148.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val sw = 14.dp.toPx()
                    val tl = Offset(sw / 2, sw / 2)
                    val sz = Size(size.width - sw, size.height - sw)
                    drawArc(Fg.Surface2, 0f, 360f, false, tl, sz, style = Stroke(sw))
                    drawArc(
                        brush = if (over) Fg.dangerBrush else Brush.sweepGradient(listOf(Fg.Mint, Fg.Violet, Fg.Mint)),
                        startAngle = -90f,
                        sweepAngle = 360f * progress,
                        useCenter = false,
                        topLeft = tl,
                        size = sz,
                        style = Stroke(sw, cap = StrokeCap.Round),
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(fmtDuration(d.total), color = Fg.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Text("today", color = Fg.Muted, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                if (d.avg > 0) {
                    val diff = ((d.total - d.avg) * 100 / d.avg).toInt()
                    val better = diff <= 0
                    Text(
                        (if (better) "▼ " else "▲ ") + "${kotlin.math.abs(diff)}%",
                        color = if (better) Fg.Mint else Fg.Coral, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "vs your ${fmtDuration(d.avg)} daily average",
                        color = Fg.Muted, fontSize = 12.sp, lineHeight = 16.sp,
                    )
                } else {
                    Text("Day one", color = Fg.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("Your average appears after a day of tracking", color = Fg.Muted, fontSize = 12.sp)
                }
                Spacer(Modifier.height(14.dp))
                StatPill("▶", "${d.reels.values.sum()} reels", Fg.Violet)
                Spacer(Modifier.height(8.dp))
                StatPill("●", if (overLimit > 0) "$overLimit of $limits limits hit" else "$limits limits set",
                    if (overLimit > 0) Fg.Coral else Fg.Mint)
            }
        }
    }
}

@Composable
private fun StatPill(dot: String, text: String, color: Color) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.12f))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(dot, color = color, fontSize = 10.sp)
        Spacer(Modifier.width(6.dp))
        Text(text, color = color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

// ---------------------------------------------------------------- week chart

@Composable
private fun WeekCard(week: List<Long>, avg: Long) {
    val max = (week.maxOrNull() ?: 0L).coerceAtLeast(60_000L)
    val fmt = remember { SimpleDateFormat("EEE", Locale.getDefault()) }
    FgCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("This week", color = Fg.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (avg > 0) Text("avg ${fmtDuration(avg)}", color = Fg.Muted, fontSize = 12.sp)
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth().height(160.dp), verticalAlignment = Alignment.Bottom) {
            week.forEachIndexed { i, v ->
                val isToday = i == week.lastIndex
                val target = (v.toFloat() / max).coerceIn(0.04f, 1f)
                val frac by animateFloatAsState(target, tween(700, delayMillis = i * 70), label = "bar$i")
                val label = remember(i) {
                    val c = Calendar.getInstance()
                    c.add(Calendar.DAY_OF_YEAR, i - week.lastIndex)
                    if (isToday) "Today" else fmt.format(c.time)
                }
                Column(
                    Modifier.weight(1f).fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    Text(
                        if (v > 0) shortHours(v) else "",
                        color = if (isToday) Fg.Text else Fg.Muted,
                        fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Box(
                        Modifier.width(24.dp).fillMaxHeight(frac * 0.72f)
                            .clip(RoundedCornerShape(8.dp))
                            .then(
                                if (isToday) Modifier.background(Brush.verticalGradient(listOf(Fg.Mint, Fg.Violet)))
                                else Modifier.background(Fg.Surface2)
                            )
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        label, color = if (isToday) Fg.Mint else Fg.Muted, fontSize = 11.sp,
                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- reels

@Composable
private fun ReelsCard(d: DashData, counterOn: Boolean, openSettings: () -> Unit) {
    val total = d.reels.values.sum()
    FgCard {
        Text("REELS & SHORTS TODAY", color = Fg.Muted, fontSize = 11.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text("$total", color = Fg.Violet, fontSize = 44.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(8.dp))
            Text(
                if (total == 1) "video swiped" else "videos swiped",
                color = Fg.Muted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 10.dp),
            )
        }
        if (d.reels.isEmpty()) {
            Text("Open Instagram Reels or YouTube Shorts and FocusGuard starts counting.",
                color = Fg.Muted, fontSize = 13.sp)
        } else {
            Spacer(Modifier.height(10.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                d.reels.entries.sortedByDescending { it.value }.forEach { (pkg, n) ->
                    Row(
                        Modifier.clip(RoundedCornerShape(50)).background(Fg.Surface2)
                            .padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val ic = d.reelIcons[pkg]
                        if (ic != null) {
                            Image(ic, null, Modifier.size(22.dp).clip(CircleShape))
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(ReelStore.APPS[pkg] ?: pkg, color = Fg.Text, fontSize = 13.sp)
                        Spacer(Modifier.width(6.dp))
                        Text("$n", color = Fg.Violet, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        if (counterOn) {
            Text("Detector: ${ReelsCounterService.detectorStatus}", color = Fg.Muted.copy(alpha = 0.7f), fontSize = 11.sp)
            Spacer(Modifier.height(10.dp))
            CounterSwitchRow(
                text = "Counter is ON · Google Pay & UPI apps won't pay while it's on",
                button = "Turn off",
                color = Fg.Amber,
                onClick = openSettings,
            )
        } else {
            CounterSwitchRow(
                text = "Counter is OFF · turn it on to count reels and show the notch pill. Turn it off again before paying with UPI.",
                button = "Turn on",
                color = Fg.Violet,
                onClick = openSettings,
            )
        }
    }
}

@Composable
private fun CounterSwitchRow(text: String, button: String, color: Color, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Fg.Bg).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = Fg.Muted, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier.clip(RoundedCornerShape(50)).background(color).clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            Text(button, color = Fg.Bg, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
}

// ---------------------------------------------------------------- notch setting

@Composable
private fun NotchCard(mode: Int, reels: Int, total: Long, counterOn: Boolean, onChange: (Int) -> Unit) {
    FgCard {
        Text("Counter near camera", color = Fg.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text(
            if (counterOn) "A small pill wraps around your front camera"
            else "Needs the reels counter to be on",
            color = if (counterOn) Fg.Muted else Fg.Amber, fontSize = 12.sp,
        )
        Spacer(Modifier.height(14.dp))
        // Preview of the pill
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Row(
                Modifier.clip(RoundedCornerShape(50)).background(Color.Black)
                    .border(1.dp, Fg.Stroke, RoundedCornerShape(50))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("▶ $reels", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.width(52.dp), textAlign = TextAlign.End)
                Spacer(Modifier.width(10.dp))
                Box(Modifier.size(14.dp).clip(CircleShape).background(Color(0xFF1E2430)))
                Spacer(Modifier.width(10.dp))
                Text(fmtDuration(total), color = Fg.Mint, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.width(52.dp))
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Fg.Surface2).padding(4.dp)
        ) {
            listOf("Off", "Reels apps", "Always").forEachIndexed { i, label ->
                val selected = i == mode
                val bg by animateColorAsState(if (selected) Fg.Mint else Color.Transparent, label = "seg$i")
                val fg by animateColorAsState(if (selected) Fg.OnMint else Fg.Muted, label = "segt$i")
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(50)).background(bg)
                        .clickable { onChange(i) }.padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, color = fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- app rows

@Composable
private fun AppCard(r: AppRow, onClick: () -> Unit) {
    val lim = r.limitMin
    val over = lim != null && r.usedMs >= lim * 60_000L
    FgCard(padding = PaddingValues(14.dp), borderColor = if (over) Fg.Coral.copy(alpha = 0.5f) else Fg.Stroke, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (r.icon != null) {
                Image(r.icon, null, Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)))
            } else {
                Box(Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(Fg.Surface2))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        r.label, color = Fg.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    Text(fmtDuration(r.usedMs), color = if (over) Fg.Coral else Fg.Text, fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold)
                }
                val sub = buildList {
                    when {
                        lim == null -> add("No limit")
                        lim == 0 -> add("Always blocked")
                        over -> add("Blocked until midnight")
                        else -> add("${fmtDuration(lim * 60_000L - r.usedMs)} left of ${fmtLimit(lim)}")
                    }
                    r.pendingMin?.let { add(if (it < 0) "no limit tomorrow" else "${fmtLimit(it)} from tomorrow") }
                }.joinToString(" · ")
                Text(sub, color = if (over) Fg.Coral else Fg.Muted, fontSize = 12.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                if (lim != null && lim > 0) {
                    val target = (r.usedMs.toFloat() / (lim * 60_000f)).coerceIn(0f, 1f)
                    val frac by animateFloatAsState(target, tween(800), label = "p")
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)).background(Fg.Surface2)) {
                        Box(
                            Modifier.fillMaxWidth(frac).fillMaxHeight().clip(RoundedCornerShape(50))
                                .background(if (over) Fg.dangerBrush else Fg.accentBrush)
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- limit sheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LimitSheet(row: AppRow, onDismiss: () -> Unit, onPick: (Int?) -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val options: List<Pair<Int?, String>> = listOf(
        null to "No limit", 0 to "Block", 15 to "15m",
        30 to "30m", 45 to "45m", 60 to "1h",
        90 to "1h 30m", 120 to "2h", 180 to "3h",
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        containerColor = Fg.Surface,
        contentColor = Fg.Text,
    ) {
        Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 36.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (row.icon != null) Image(row.icon, null, Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)))
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(row.label, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Fg.Text)
                    Text("${fmtDuration(row.usedMs)} used today", fontSize = 13.sp, color = Fg.Muted)
                }
            }
            Spacer(Modifier.height(22.dp))
            Text("DAILY LIMIT", color = Fg.Muted, fontSize = 11.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            options.chunked(3).forEach { line ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    line.forEach { (value, label) ->
                        val selected = value == row.limitMin
                        val danger = value == 0
                        Box(
                            Modifier.weight(1f).clip(RoundedCornerShape(16.dp))
                                .then(
                                    if (selected) Modifier.background(Fg.accentBrush)
                                    else Modifier.background(Fg.Surface2)
                                )
                                .clickable { onPick(value) }
                                .padding(vertical = 16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                label,
                                color = when {
                                    selected -> Fg.OnMint
                                    danger -> Fg.Coral
                                    else -> Fg.Text
                                },
                                fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Fg.Bg).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("🔒", fontSize = 18.sp)
                Spacer(Modifier.width(10.dp))
                Text(
                    "Hard mode: a stricter limit applies right away. A looser one only starts tomorrow.",
                    color = Fg.Muted, fontSize = 12.sp, lineHeight = 17.sp,
                )
            }
        }
    }
}
