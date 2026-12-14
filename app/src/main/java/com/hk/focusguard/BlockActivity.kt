package com.hk.focusguard

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** Full-screen "time's up" wall. No snooze: it only sends you home. */
class BlockActivity : ComponentActivity() {
    companion object {
        const val EXTRA_PKG = "pkg"
        const val EXTRA_USED = "used"
        const val EXTRA_LIMIT = "limit"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        val pkg = intent.getStringExtra(EXTRA_PKG) ?: ""
        val used = intent.getLongExtra(EXTRA_USED, 0L)
        val limit = intent.getIntExtra(EXTRA_LIMIT, 0)
        val name = appLabel(this, pkg)
        val icon = try { iconBitmap(packageManager.getApplicationIcon(pkg)) } catch (e: Exception) { null }

        onBackPressedDispatcher.addCallback(this) { goHome() }
        setContent {
            FocusTheme { BlockScreen(name, icon, used, limit) { goHome() } }
        }
    }

    private fun goHome() {
        startActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        finish()
    }
}

private fun msToMidnight(): Long = UsageRepo.startOfDay(-1) - System.currentTimeMillis()

@Composable
private fun BlockScreen(name: String, icon: ImageBitmap?, used: Long, limit: Int, onHome: () -> Unit) {
    var remaining by remember { mutableLongStateOf(msToMidnight()) }
    LaunchedEffect(Unit) {
        while (true) {
            remaining = msToMidnight()
            delay(30_000L)
        }
    }
    val pulse = rememberInfiniteTransition(label = "pulse")
    val glow by pulse.animateFloat(
        initialValue = 0.94f, targetValue = 1.06f,
        animationSpec = infiniteRepeatable(tween(1400), RepeatMode.Reverse), label = "glow",
    )
    val bars = WindowInsets.systemBars.asPaddingValues()

    Box(
        Modifier.fillMaxSize()
            .background(Brush.radialGradient(listOf(Color(0xFF3A1626), Fg.Bg), radius = 1400f))
            .padding(top = bars.calculateTopPadding(), bottom = bars.calculateBottomPadding())
            .padding(28.dp),
    ) {
        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(Modifier.size(170.dp).scale(glow), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val sw = 10.dp.toPx()
                    drawArc(
                        brush = Fg.dangerBrush, startAngle = 0f, sweepAngle = 360f, useCenter = false,
                        topLeft = Offset(sw / 2, sw / 2), size = Size(size.width - sw, size.height - sw),
                        style = Stroke(sw),
                    )
                }
                if (icon != null) {
                    Image(icon, null, Modifier.size(84.dp).clip(RoundedCornerShape(24.dp)))
                } else {
                    Text("⏳", fontSize = 56.sp)
                }
            }
            Spacer(Modifier.height(36.dp))
            Text("Time's up", color = Fg.Text, fontSize = 38.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Text(
                if (limit == 0) "$name is blocked for you."
                else "You've spent ${fmtDuration(used)} on $name today.\nYour daily limit is ${fmtLimit(limit)}.",
                color = Fg.Muted, fontSize = 16.sp, textAlign = TextAlign.Center, lineHeight = 23.sp,
            )
            Spacer(Modifier.height(28.dp))
            Column(
                Modifier.clip(RoundedCornerShape(20.dp)).background(Fg.Surface)
                    .padding(horizontal = 28.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("UNLOCKS IN", color = Fg.Muted, fontSize = 11.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
                Text(fmtDuration(remaining), color = Fg.Mint, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Fg.accentBrush)
                    .clickable(onClick = onHome).padding(vertical = 18.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("Back to home screen", color = Fg.OnMint, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(12.dp))
            Text("🔒 Hard mode · no snooze", color = Fg.Muted, fontSize = 12.sp)
        }
    }
}
