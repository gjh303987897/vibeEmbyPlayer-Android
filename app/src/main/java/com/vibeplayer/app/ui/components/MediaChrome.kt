package com.vibeplayer.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vibeplayer.app.model.ServiceType

/** Warm amber accent shared by QT's `MediaActionButton`, `WatchProgress`, ratings, and active dots. */
val MediaAccent = Color(0xFFFFAA45)
val MediaInk = Color(0xFF1A140B)

fun mediaFocusColor(darkTheme: Boolean): Color =
    if (darkTheme) MediaAccent else Color(0xFFAC5000)

/** Brand accent color matching QT `Main.qml::serviceAccentColor`. */
fun serviceBrandColor(serviceType: ServiceType): Color = when (serviceType) {
    ServiceType.EMBY -> Color(0xFF52B54B)
    ServiceType.JELLYFIN -> Color(0xFF9B6DFF)
    ServiceType.WEBDAV -> Color(0xFF2F8FFF)
    ServiceType.IPTV -> Color(0xFFFF7A3D)
    ServiceType.LINK -> Color(0xFF6081F0)
    ServiceType.NAVIDROME -> Color(0xFFFF526F)
}

fun navidromeAccentColor(darkTheme: Boolean): Color =
    if (darkTheme) Color(0xFFFF526F) else Color(0xFFDB2650)

/**
 * Translucent dark pill button floated over hero/detail artwork,
 * mirroring QT's `HeroToolbarButton` and server-return pill.
 */
@Composable
fun HeroToolbarPill(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentDescriptionText: String? = null,
    horizontalPadding: Dp = 14.dp,
    content: @Composable RowScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val shape = CircleShape
    Row(
        modifier = modifier
            .heightIn(min = 42.dp)
            .clip(shape)
            .background(Color(0x9C141417))
            .border(1.dp, Color(0x38FFFFFF), shape)
            .pressScale(interactionSource)
            .then(
                if (contentDescriptionText != null) {
                    Modifier.semantics { contentDescription = contentDescriptionText }
                } else {
                    Modifier
                }
            )
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick
            )
            .padding(horizontal = horizontalPadding, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        content = content
    )
}

/**
 * Warm amber rounded primary button matching QT's `MediaActionButton`.
 */
@Composable
fun MediaActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    enabled: Boolean = true
) {
    val interactionSource = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(shape)
            .background(if (enabled) MediaAccent else MediaAccent.copy(alpha = 0.55f))
            .pressScale(interactionSource)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick
            )
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = MediaInk,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            color = MediaInk,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Playback progress bar matching QT's `WatchProgress` (translucent track + warm amber fill).
 */
@Composable
fun WatchProgressBar(
    percentage: Double,
    modifier: Modifier = Modifier,
    height: Dp = 4.dp
) {
    val fraction = (percentage.coerceIn(0.0, 100.0) / 100.0).toFloat()
    if (fraction <= 0f) return
    val shape = RoundedCornerShape(height / 2)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(shape)
            .background(Color(0x70FFFFFF))
            .border(0.5.dp, Color(0x30000000), shape)
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(fraction)
                .clip(shape)
                .background(MediaAccent)
        )
    }
}

/**
 * Compact brand emblem for Emby (green rotated square with play triangle) and
 * Jellyfin (purple water-drop/prism), matching the QT floating server pill.
 */
@Composable
fun ServiceBrandGlyph(
    serviceType: ServiceType,
    modifier: Modifier = Modifier
) {
    val accent = serviceBrandColor(serviceType)
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h / 2f
        when (serviceType) {
            ServiceType.EMBY -> {
                val diamond = Path().apply {
                    moveTo(cx, h * 0.08f)
                    lineTo(w * 0.92f, cy)
                    lineTo(cx, h * 0.92f)
                    lineTo(w * 0.08f, cy)
                    close()
                }
                drawPath(
                    path = diamond,
                    color = accent,
                    style = Stroke(width = w * 0.11f)
                )
                val play = Path().apply {
                    moveTo(w * 0.42f, h * 0.34f)
                    lineTo(w * 0.67f, cy)
                    lineTo(w * 0.42f, h * 0.66f)
                    close()
                }
                drawPath(path = play, color = accent)
            }
            ServiceType.JELLYFIN -> {
                val outer = Path().apply {
                    moveTo(cx, h * 0.08f)
                    cubicTo(w * 0.88f, h * 0.44f, w * 0.94f, h * 0.88f, cx, h * 0.90f)
                    cubicTo(w * 0.06f, h * 0.88f, w * 0.12f, h * 0.44f, cx, h * 0.08f)
                    close()
                }
                drawPath(
                    path = outer,
                    brush = Brush.linearGradient(
                        colors = listOf(Color(0xFFAA5CC3), accent, Color(0xFF00A4DC)),
                        start = Offset(0f, 0f),
                        end = Offset(w, h)
                    ),
                    style = Stroke(width = w * 0.12f)
                )
                val inner = Path().apply {
                    moveTo(cx, h * 0.40f)
                    cubicTo(w * 0.68f, h * 0.58f, w * 0.70f, h * 0.78f, cx, h * 0.78f)
                    cubicTo(w * 0.30f, h * 0.78f, w * 0.32f, h * 0.58f, cx, h * 0.40f)
                    close()
                }
                drawPath(path = inner, color = accent)
            }
            else -> {
                drawCircle(color = accent, radius = w * 0.38f)
            }
        }
    }
}
