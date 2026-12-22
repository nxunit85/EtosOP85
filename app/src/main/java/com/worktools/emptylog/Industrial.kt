package com.worktools.emptylog

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

// ---------------------------------------------------------------- Colours
// Taken from the warehouse background: blue racks, orange beams, yellow bollards.

internal val EtosBlue = Color(0xFF1E4FA3)
internal val RackOrange = Color(0xFFE8641E)
internal val StopRed = Color(0xFFD84315)
internal val OkGreen = Color(0xFF2E7D32)
internal val Ink = Color(0xFF111111)
internal val Muted = Color(0xFF5F6368)
internal val Panel = Color.White.copy(alpha = 0.92f)
internal val Gunmetal = Color(0xFF141414)   // black steel plate
internal val HazardYellow = Color(0xFFFFC400)
internal val Steel = Color(0xFFD3D8DE)
private val HazardBlack = Color(0xFF1A1A1A)

internal val EtosColors = lightColorScheme(
    primary = EtosBlue,
    onPrimary = Color.White,
    secondary = RackOrange,
    onSecondary = Color.White,
    onSurface = Ink,
    onBackground = Ink,
)

/** Black Ops One (SIL Open Font License, see licenses/), a military stencil face. */
internal val Stencil = FontFamily(Font(R.font.black_ops_one))

/** Rating colours: 90%+ green, 75–90% orange, below 75% red. Above 100% is drawn as a rainbow. */
internal fun ratingColor(pct: Double): Color = when {
    pct >= 90.0 -> OkGreen
    pct >= 75.0 -> RackOrange
    else -> StopRed
}

// ---------------------------------------------------------------- Rating text

private val RainbowColors = listOf(
    Color(0xFFE53935), Color(0xFFFF9800), Color(0xFFFDD835), Color(0xFF43A047),
    Color(0xFF1E88E5), Color(0xFF8E24AA), Color(0xFFE53935),
)

/** Shows a rating: normal rating colours up to 100%, an animated rainbow above 100%. */
@OptIn(ExperimentalTextApi::class)
@Composable
internal fun RatingText(
    text: String,
    pct: Double,
    fontSize: TextUnit,
    fontWeight: FontWeight = FontWeight.Bold,
    fontFamily: FontFamily? = null,
) {
    if (pct > 100.0) {
        val transition = rememberInfiniteTransition(label = "rainbow")
        val shift by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(2500, easing = LinearEasing)),
            label = "rainbowShift",
        )
        val band = with(LocalDensity.current) { 220.dp.toPx() }
        val x = shift * band
        val brush = Brush.linearGradient(
            colors = RainbowColors,
            start = Offset(x, 0f),
            end = Offset(x + band, band * 0.25f),
            tileMode = TileMode.Repeated,
        )
        Text(
            text,
            style = TextStyle(
                brush = brush,
                fontSize = fontSize,
                fontWeight = fontWeight,
                fontFamily = fontFamily,
                shadow = Shadow(Color.Black.copy(alpha = 0.25f), Offset(0f, 2f), 3f),
            ),
        )
    } else {
        Text(text, color = ratingColor(pct), fontSize = fontSize, fontWeight = fontWeight, fontFamily = fontFamily)
    }
}

// ---------------------------------------------------------------- Industrial buttons

/** Stencil label for industrial buttons. */
@Composable
internal fun IndustrialLabel(text: String, fontSize: TextUnit = 16.sp, shadowColor: Color = Color.Black) {
    val label = text.uppercase()
    val measurer = rememberTextMeasurer()
    val style = TextStyle(
        fontFamily = Stencil,
        fontSize = fontSize,
        letterSpacing = 1.sp,
        shadow = Shadow(shadowColor.copy(alpha = 0.45f), Offset(0f, 2f), 2f),
    )
    // Longer words (Polish, Dutch) shrink a little instead of being cut off.
    BoxWithConstraints(contentAlignment = Alignment.Center) {
        var size = fontSize
        if (constraints.hasBoundedWidth) {
            val w = measurer.measure(label, style, maxLines = 1, softWrap = false).size.width
            if (w > constraints.maxWidth) size = fontSize * (constraints.maxWidth.toFloat() / w).coerceAtLeast(0.55f)
        }
        Text(
            label,
            style = style.copy(fontSize = size),
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * A chunky metal plate button: bevelled face, dark edge underneath that the face
 * sinks into when pressed, corner rivets, and optional yellow/black hazard border.
 */
@Composable
internal fun IndustrialButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    base: Color = Gunmetal,
    contentColor: Color = HazardYellow,
    hazard: Boolean = false,
    rivets: Boolean = true,
    corner: Dp = 10.dp,
    depth: Dp = 5.dp,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current
    val depthPx = with(LocalDensity.current) { depth.toPx() }
    val pressPx = if (pressed) depthPx * 0.8f else 0f

    Box(
        modifier
            .clickable(interactionSource = interaction, indication = null, role = Role.Button) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .drawBehind { drawPlate(base, hazard, rivets, corner.toPx(), depthPx, pressPx) },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .padding(bottom = depth)
                .offset { IntOffset(0, pressPx.roundToInt()) }
                .padding(horizontal = if (hazard) 18.dp else 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            CompositionLocalProvider(LocalContentColor provides contentColor) { content() }
        }
    }
}

private fun DrawScope.drawPlate(
    base: Color,
    hazard: Boolean,
    rivets: Boolean,
    radius: Float,
    depth: Float,
    press: Float,
) {
    val w = size.width
    val faceH = size.height - depth
    val cr = CornerRadius(radius, radius)

    // The dark steel edge underneath (visible as the button's "thickness").
    drawRoundRect(lerp(base, Color.Black, 0.55f), topLeft = Offset(0f, depth), size = Size(w, faceH), cornerRadius = cr)

    val top = press
    var inset = 0f
    if (hazard) {
        val face = Path().apply { addRoundRect(RoundRect(0f, top, w, top + faceH, cr)) }
        clipPath(face) {
            drawRect(HazardYellow, topLeft = Offset(0f, top), size = Size(w, faceH))
            val stripe = 9.dp.toPx()
            var x = -faceH
            while (x < w + faceH) {
                val p = Path().apply {
                    moveTo(x, top)
                    lineTo(x + stripe, top)
                    lineTo(x + stripe - faceH, top + faceH)
                    lineTo(x - faceH, top + faceH)
                    close()
                }
                drawPath(p, HazardBlack)
                x += stripe * 2
            }
        }
        inset = 7.dp.toPx()
    }

    // The metal face with a top-lit gradient.
    val l = inset
    val t = top + inset
    val r = w - inset
    val b = top + faceH - inset
    val innerR = (radius - inset * 0.5f).coerceAtLeast(3f)
    drawRoundRect(
        brush = Brush.verticalGradient(
            listOf(lerp(base, Color.White, 0.22f), base, lerp(base, Color.Black, 0.2f)),
            startY = t,
            endY = b,
        ),
        topLeft = Offset(l, t),
        size = Size(r - l, b - t),
        cornerRadius = CornerRadius(innerR, innerR),
    )
    // Subtle brushed-metal lines.
    var y = t + 4.dp.toPx()
    while (y < b - 2.dp.toPx()) {
        drawLine(Color.White.copy(alpha = 0.05f), Offset(l + innerR, y), Offset(r - innerR, y), strokeWidth = 1f)
        y += 3.dp.toPx()
    }
    // Top highlight and dark outlines.
    drawLine(Color.White.copy(alpha = 0.4f), Offset(l + innerR, t + 1.5f), Offset(r - innerR, t + 1.5f), strokeWidth = 1.5f)
    if (hazard) {
        drawRoundRect(
            Color.Black.copy(alpha = 0.5f),
            topLeft = Offset(l, t),
            size = Size(r - l, b - t),
            cornerRadius = CornerRadius(innerR, innerR),
            style = Stroke(1.5f),
        )
    }
    drawRoundRect(
        Color.Black.copy(alpha = 0.55f),
        topLeft = Offset(0f, top),
        size = Size(w, faceH),
        cornerRadius = cr,
        style = Stroke(1.5f),
    )

    if (rivets) {
        val m = 6.dp.toPx()
        val rv = 2.6.dp.toPx()
        listOf(Offset(l + m, t + m), Offset(r - m, t + m), Offset(l + m, b - m), Offset(r - m, b - m)).forEach { c ->
            drawCircle(lerp(base, Color.Black, 0.45f), rv, c)
            drawCircle(Color.White.copy(alpha = 0.45f), rv * 0.45f, c + Offset(-rv * 0.3f, -rv * 0.3f))
        }
    }
}
