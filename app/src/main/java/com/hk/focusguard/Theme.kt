package com.hk.focusguard

import android.graphics.drawable.Drawable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap

object Fg {
    val Bg = Color(0xFF0B0D12)
    val Surface = Color(0xFF151922)
    val Surface2 = Color(0xFF212734)
    val Stroke = Color(0xFF242A36)
    val Mint = Color(0xFF6EE7B7)
    val Violet = Color(0xFFA78BFA)
    val Coral = Color(0xFFFB7185)
    val Amber = Color(0xFFFBBF24)
    val Text = Color(0xFFF3F4F6)
    val Muted = Color(0xFF8B93A3)
    val OnMint = Color(0xFF052E1F)

    val accentBrush: Brush get() = Brush.linearGradient(listOf(Mint, Violet))
    val dangerBrush: Brush get() = Brush.linearGradient(listOf(Coral, Amber))
}

@Composable
fun FocusTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Fg.Mint,
            onPrimary = Fg.OnMint,
            secondary = Fg.Violet,
            background = Fg.Bg,
            onBackground = Fg.Text,
            surface = Fg.Surface,
            onSurface = Fg.Text,
            surfaceVariant = Fg.Surface2,
            onSurfaceVariant = Fg.Muted,
        ),
        content = content,
    )
}

/** Rounded dark card used across the app. */
@Composable
fun FgCard(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(20.dp),
    borderColor: Color = Fg.Stroke,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Fg.Surface)
            .border(1.dp, borderColor, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(padding),
        content = content,
    )
}

fun iconBitmap(d: Drawable): ImageBitmap = d.toBitmap(128, 128).asImageBitmap()

fun shortHours(ms: Long): String {
    val m = ms / 60_000L
    return if (m < 60) "${m}m" else String.format(java.util.Locale.US, "%.1fh", m / 60.0)
}
