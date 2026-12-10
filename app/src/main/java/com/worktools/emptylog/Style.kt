package com.worktools.emptylog

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// ================================================================ Palette
// Every colour is sampled from the cel-shaded warehouse background, so the UI sits in the picture.

internal val Ink = Color(0xFF1E1530)          // the background's ink lines and darkest shadow
internal val DeepViolet = Color(0xFF2E1E4A)   // ceiling shadow
internal val MidViolet = Color(0xFF5C4E96)    // ceiling mid-tone
internal val Lavender = Color(0xFF9CA0D6)     // ceiling light
internal val PaleLavender = Color(0xFFDEE0F4) // floor / walls
internal val Paper = Color(0xFFFAFCFF)        // highlights
internal val RackBlue = Color(0xFF0043BF)     // rack uprights
internal val BeamRed = Color(0xFFF23200)      // rack beams
internal val Amber = Color(0xFFFF9E00)        // floor bollards
internal val Peach = Color(0xFFF3A674)        // lit boxes
internal val Muted = Color(0xFF514A62)
internal val OkGreen = Color(0xFF2E9E5B)      // only for ratings (90%+)

internal val EtosColors = lightColorScheme(
    primary = RackBlue,
    onPrimary = Color.White,
    secondary = Amber,
    onSecondary = Color.White,
    onSurface = Ink,
    onBackground = Ink,
)

// ================================================================ Fonts (SIL Open Font License, see licenses/)

/** Bangers: punchy comic/street lettering for buttons, numbers and titles. */
internal val Bangers = FontFamily(Font(R.font.bangers))

/** Sedgwick Ave Display: hand-sprayed graffiti tag lettering for screen titles. */
internal val Graffiti = FontFamily(Font(R.font.sedgwick_ave_display))

internal val CelTypography = Typography(
    titleLarge = TextStyle(fontFamily = Bangers, fontSize = 26.sp, letterSpacing = 0.5.sp),
    titleMedium = TextStyle(fontFamily = Bangers, fontSize = 21.sp, letterSpacing = 0.5.sp),
)

/** Rating colours: 90%+ green, 75–90% orange, below 75% red. Above 100% is drawn as a rainbow. */
internal fun ratingColor(pct: Double): Color = when {
    pct >= 90.0 -> OkGreen
    pct >= 75.0 -> Amber
    else -> BeamRed
}

// ================================================================ Cel text

/**
 * Comic/cel lettering: hard black drop shadow, thick black outline, flat fill (or a brush).
 */
@OptIn(ExperimentalTextApi::class)
@Composable
internal fun CelText(
    text: String,
    fontSize: TextUnit,
    color: Color = LocalContentColor.current,
    modifier: Modifier = Modifier,
    brush: Brush? = null,
    fontFamily: FontFamily = Bangers,
    outline: Dp = 2.dp,
    shadow: Dp = 3.dp,
    letterSpacing: TextUnit = 1.sp,
    textAlign: TextAlign = TextAlign.Center,
) {
    val strokePx = with(LocalDensity.current) { outline.toPx() } * 2f
    // Dark lettering gets a light "sticker" outline so it never turns into a blob.
    val edge = if (brush == null && color.luminance() < 0.3f) Paper else Ink
    val base = TextStyle(
        fontFamily = fontFamily,
        fontSize = fontSize,
        letterSpacing = letterSpacing,
        textAlign = textAlign,
    )
    val stroke = Stroke(width = strokePx, join = StrokeJoin.Round)
    Box(modifier.padding(horizontal = outline)) {
        if (shadow > 0.dp) {
            Box(Modifier.offset(x = shadow * 0.6f, y = shadow)) {
                if (strokePx > 0f) Text(text, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible, style = base.copy(color = Ink, drawStyle = stroke))
                Text(text, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible, style = base.copy(color = Ink.copy(alpha = if (edge == Paper) 0.35f else 1f)))
            }
        }
        if (strokePx > 0f) Text(text, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible, style = base.copy(color = edge, drawStyle = stroke))
        Text(
            text,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Visible,
            style = if (brush != null) base.copy(brush = brush) else base.copy(color = color),
        )
    }
}

/** Uppercase cel label used inside buttons (takes the button's content colour). */
@Composable
internal fun CelLabel(text: String, fontSize: TextUnit = 18.sp) {
    CelText(text.uppercase(), fontSize = fontSize, outline = 1.8.dp, shadow = 2.5.dp)
}

// ================================================================ Rating (rainbow above 100%)

private val RainbowColors = listOf(
    BeamRed, Amber, Color(0xFFFFD84A), OkGreen,
    RackBlue, MidViolet, BeamRed,
)

@Composable
internal fun RatingText(
    text: String,
    pct: Double,
    fontSize: TextUnit,
    @Suppress("UNUSED_PARAMETER") fontWeight: androidx.compose.ui.text.font.FontWeight? = null,
    @Suppress("UNUSED_PARAMETER") fontFamily: FontFamily? = null,
) {
    val rainbow: Brush? = if (pct > 100.0) {
        val transition = rememberInfiniteTransition(label = "rainbow")
        val shift by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(2200, easing = LinearEasing)),
            label = "rainbowShift",
        )
        val band = with(LocalDensity.current) { 200.dp.toPx() }
        val x = shift * band
        Brush.linearGradient(
            colors = RainbowColors,
            start = Offset(x, 0f),
            end = Offset(x + band, band * 0.25f),
            tileMode = TileMode.Repeated,
        )
    } else null

    if (fontSize.value < 24f) {
        // Small: a solid cel badge with white lettering — readable at any size.
        val fill = ratingColor(pct)
        Box(
            Modifier
                .padding(end = 3.dp, bottom = 3.dp)
                .drawBehind {
                    val r = CornerRadius(6.dp.toPx())
                    val s2 = 2.5.dp.toPx()
                    drawRoundRect(Ink, topLeft = Offset(s2, s2), size = size, cornerRadius = r)
                    if (rainbow != null) drawRoundRect(rainbow, size = size, cornerRadius = r)
                    else drawRoundRect(fill, size = size, cornerRadius = r)
                    drawRoundRect(Ink, size = size, cornerRadius = r, style = Stroke(2.dp.toPx()))
                }
                .padding(horizontal = 7.dp, vertical = 1.dp),
        ) {
            CelText(text, fontSize, color = Paper, outline = 1.2.dp, shadow = 0.dp, letterSpacing = 0.5.sp)
        }
    } else if (rainbow != null) {
        CelText(text, fontSize, brush = rainbow, outline = 2.5.dp, shadow = 4.dp)
    } else {
        CelText(text, fontSize, color = ratingColor(pct), outline = 2.5.dp, shadow = 4.dp)
    }
}

// ================================================================ Rolling digits

/** Big number whose digits roll like a slot machine when they change. Fixed digit width, so it never jitters. */
@OptIn(ExperimentalAnimationApi::class)
@Composable
internal fun RollingText(text: String, fontSize: TextUnit, color: Color) {
    val density = LocalDensity.current
    val digitW = with(density) { (fontSize.toPx() * 0.6f).toDp() }
    val sepW = with(density) { (fontSize.toPx() * 0.28f).toDp() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        text.forEachIndexed { i, ch ->
            key(text.length - i) {
                if (ch.isDigit()) {
                    AnimatedContent(
                        targetState = ch,
                        transitionSpec = {
                            (slideInVertically(spring(dampingRatio = 0.6f, stiffness = 500f)) { -it } + fadeIn())
                                .togetherWith(slideOutVertically(tween(180)) { it } + fadeOut(tween(180)))
                                .using(SizeTransform(clip = false))
                        },
                        label = "digit",
                    ) { c ->
                        Box(Modifier.width(digitW), contentAlignment = Alignment.Center) {
                            CelText(
                                c.toString(), fontSize, color = color, outline = 3.dp, shadow = 5.dp, letterSpacing = 0.sp,
                                modifier = Modifier.wrapContentWidth(unbounded = true),
                            )
                        }
                    }
                } else {
                    Box(Modifier.width(sepW), contentAlignment = Alignment.Center) {
                        CelText(
                            ch.toString(), fontSize, color = color, outline = 3.dp, shadow = 5.dp, letterSpacing = 0.sp,
                            modifier = Modifier.wrapContentWidth(unbounded = true),
                        )
                    }
                }
            }
        }
    }
}

// ================================================================ Motion helpers

/** Panels and cards spring in: slight drop, tilt and squash, then settle. */
internal fun Modifier.popIn(delayMillis: Int = 0): Modifier = composed {
    // Previews/screenshot tests render the settled state.
    if (LocalInspectionMode.current) return@composed this
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (delayMillis > 0) delay(delayMillis.toLong())
        p.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 380f))
    }
    graphicsLayer {
        val v = p.value
        alpha = v.coerceIn(0f, 1f)
        scaleX = 0.86f + 0.14f * v
        scaleY = 0.86f + 0.14f * v
        rotationZ = (1f - v) * -5f
        translationY = (1f - v) * 36.dp.toPx()
    }
}

/** Gentle idle bob/tilt for the big START button. */
internal fun Modifier.idleWobble(): Modifier = composed {
    val t = rememberInfiniteTransition(label = "wobble")
    val a by t.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing)),
        label = "wobblePhase",
    )
    graphicsLayer {
                val b = sin(a * 4f * PI.toFloat())
        scaleX = 1f + 0.02f * b
        scaleY = 1f + 0.02f * b
    }
}

// ================================================================ Buttons

/**
 * Cel-shaded sticker button: slanted plate, flat colour with a hard shadow band and a highlight
 * stripe, thick ink outline and a solid drop shadow. Squashes into its shadow when pressed and
 * springs back with a little overshoot. [loud] adds a halftone dot burst in [accent].
 */
@Composable
internal fun CelButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    base: Color = DeepViolet,
    contentColor: Color = PaleLavender,
    loud: Boolean = false,
    accent: Color = MidViolet,
    depth: Dp = 5.dp,
    slant: Dp = 9.dp,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current
    val press by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.4f, stiffness = 900f),
        label = "press",
    )
    val density = LocalDensity.current
    val depthPx = with(density) { depth.toPx() }
    val slantPx = with(density) { slant.toPx() }

    Box(
        modifier
            .graphicsLayer {
                scaleX = 1f + 0.035f * press
                scaleY = 1f - 0.05f * press
            }
            .clickable(interactionSource = interaction, indication = null, role = Role.Button) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .drawBehind { drawCelPlate(base, loud, accent, slantPx, depthPx, press) },
        contentAlignment = Alignment.Center,
    ) {
        val pc = press.coerceIn(0f, 1f)
        Box(
            Modifier
                .padding(end = depth * 0.7f, bottom = depth)
                .offset { IntOffset((depthPx * 0.7f * pc).roundToInt(), (depthPx * pc).roundToInt()) }
                .padding(horizontal = slant + 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            CompositionLocalProvider(LocalContentColor provides contentColor) { content() }
        }
    }
}

private fun DrawScope.drawCelPlate(
    base: Color,
    loud: Boolean,
    accent: Color,
    slant: Float,
    depth: Float,
    pressRaw: Float,
) {
    val press = pressRaw.coerceIn(0f, 1f)
    val sx = depth * 0.7f
    val sy = depth
    val w = size.width - sx
    val h = size.height - sy
    val sl = slant.coerceAtMost(w * 0.2f)

    fun plate(dx: Float, dy: Float) = Path().apply {
        moveTo(dx + sl, dy)
        lineTo(dx + w, dy)
        lineTo(dx + w - sl, dy + h)
        lineTo(dx, dy + h)
        close()
    }

    // Solid ink drop shadow.
    drawPath(plate(sx, sy), Ink)

    val ox = sx * press
    val oy = sy * press
    val face = plate(ox, oy)
    clipPath(face) {
        drawRect(base, topLeft = Offset(ox, oy), size = Size(w, h))
        // Cel shadow band: hard edge, no gradient.
        drawRect(lerp(base, Ink, 0.3f), topLeft = Offset(ox, oy + h * 0.64f), size = Size(w, h * 0.36f))
        // Highlight stripe + glint.
        drawRect(lerp(base, Color.White, 0.32f), topLeft = Offset(ox, oy + h * 0.1f), size = Size(w, h * 0.1f))
        val g = Path().apply {
            moveTo(ox + sl + 10.dp.toPx(), oy + h * 0.1f)
            lineTo(ox + sl + 22.dp.toPx(), oy + h * 0.1f)
            lineTo(ox + sl + 12.dp.toPx(), oy + h * 0.5f)
            lineTo(ox + sl + 4.dp.toPx(), oy + h * 0.5f)
            close()
        }
        drawPath(g, Color.White.copy(alpha = 0.55f))

        if (loud) {
            // Halftone dot burst growing towards the right edge.
            val step = 8.dp.toPx()
            val startX = ox + w * 0.45f
            var x = startX
            while (x < ox + w + step) {
                val t = ((x - startX) / (w * 0.55f)).coerceIn(0f, 1f)
                val r = step * 0.42f * t
                if (r > 0.6f) {
                    var y = oy + step * 0.5f + (if (((x - startX) / step).roundToInt() % 2 == 0) 0f else step * 0.5f)
                    while (y < oy + h) {
                        drawCircle(accent, r, Offset(x, y))
                        y += step
                    }
                }
                x += step
            }
        }
    }
    drawPath(face, Ink, style = Stroke(width = 3.5.dp.toPx(), join = StrokeJoin.Round))
}

// ================================================================ Panels

/** White sticker panel with a thick ink outline, solid offset shadow and a halftone corner. Springs in. */
@Composable
internal fun PanelCard(
    modifier: Modifier = Modifier,
    delayMillis: Int = 0,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .popIn(delayMillis)
            .drawBehind {
                val s = 5.dp.toPx()
                val r = CornerRadius(7.dp.toPx())
                drawRoundRect(Ink, topLeft = Offset(s * 0.8f, s * 1.1f), size = size, cornerRadius = r)
                drawRoundRect(Paper, size = size, cornerRadius = r)
                // halftone texture in the bottom-right corner
                val step = 7.dp.toPx()
                val reach = 90.dp.toPx()
                var x = size.width - step * 0.5f
                while (x > size.width - reach) {
                    var y = size.height - step * 0.5f
                    while (y > size.height - reach) {
                        val d = ((size.width - x) + (size.height - y)) / reach
                        val rad = step * 0.32f * (1f - d)
                        if (rad > 0.5f) drawCircle(Lavender.copy(alpha = 0.35f), rad, Offset(x, y))
                        y -= step
                    }
                    x -= step
                }
                drawRoundRect(Ink, size = size, cornerRadius = r, style = Stroke(3.5.dp.toPx()))
            },
    ) {
        CompositionLocalProvider(LocalContentColor provides Ink) { content() }
    }
}

/** Screen title: back button plus a slanted hot-pink banner with a graffiti tag. */
@Composable
internal fun ScreenHeader(title: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().popIn(), verticalAlignment = Alignment.CenterVertically) {
        CelButton(onClick = onBack, modifier = Modifier.width(84.dp).height(50.dp), slant = 7.dp, depth = 4.dp) {
            CelLabel("‹ Back", fontSize = 18.sp)
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .weight(1f)
                .height(54.dp)
                .drawBehind {
                    val sl = 12.dp.toPx()
                    val s = 4.dp.toPx()
                    fun banner(dx: Float, dy: Float) = Path().apply {
                        moveTo(dx + sl, dy)
                        lineTo(dx + size.width - s, dy)
                        lineTo(dx + size.width - s - sl, dy + size.height - s)
                        lineTo(dx, dy + size.height - s)
                        close()
                    }
                    drawPath(banner(s, s), Ink)
                    val b = banner(0f, 0f)
                    drawPath(b, MidViolet)
                    clipPath(b) {
                        drawRect(lerp(MidViolet, Ink, 0.3f), topLeft = Offset(0f, size.height * 0.62f))
                    }
                    drawPath(b, Ink, style = Stroke(3.dp.toPx(), join = StrokeJoin.Round))
                },
            contentAlignment = Alignment.Center,
        ) {
            CelText(
                title,
                fontSize = if (title.length > 14) 19.sp else 26.sp,
                color = Paper,
                fontFamily = Graffiti,
                outline = 2.dp,
                shadow = 3.dp,
                letterSpacing = 0.sp,
                modifier = Modifier.padding(start = 14.dp, end = 18.dp, bottom = 4.dp),
            )
        }
    }
}

// ================================================================ Paint-splat burst

private val SplatColors = listOf(Amber, RackBlue, BeamRed, MidViolet, Lavender, Peach)

/**
 * Full-screen paint splat with a sticker message (after START / STOP). Doesn't block touches.
 */
@Composable
internal fun BurstOverlay(title: String, subtitle: String?, color: Color, seed: Long, onDone: () -> Unit) {
    val inspect = LocalInspectionMode.current
    val p = remember(seed) { Animatable(if (inspect) 1f else 0f) }
    val fade = remember(seed) { Animatable(1f) }
    LaunchedEffect(seed) {
        if (inspect) return@LaunchedEffect
        p.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 260f))
        delay(650)
        fade.animateTo(0f, tween(260))
        onDone()
    }
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = fade.value }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val v = p.value
            val c = center
            val maxR = size.minDimension * 0.45f
            val outline = Stroke(3.dp.toPx())
            // flying droplets
            for (i in 0 until 12) {
                val ang = (i * 30f + (seed % 30).toFloat()) * (PI.toFloat() / 180f)
                val dist = maxR * (0.55f + 0.08f * (i % 4)) * v
                val r = (10 + (i * 7) % 18).dp.toPx() * v.coerceAtMost(1.1f)
                val pos = c + Offset(cos(ang) * dist, sin(ang) * dist)
                val col = SplatColors[(i + (seed % 6).toInt()) % SplatColors.size]
                drawCircle(Ink, r, pos + Offset(3.dp.toPx(), 4.dp.toPx()))
                drawCircle(col, r, pos)
                drawCircle(Ink, r, pos, style = outline)
            }
            // main splat: big blob with lumps
            val main = maxR * 0.42f * v
            if (main > 1f) {
                for (k in 0 until 8) {
                    val a = k * (PI.toFloat() / 4f) + 0.3f
                    val lump = c + Offset(cos(a) * main * 0.8f, sin(a) * main * 0.8f)
                    drawCircle(Ink, main * 0.42f, lump + Offset(4.dp.toPx(), 5.dp.toPx()))
                }
                drawCircle(Ink, main, c + Offset(4.dp.toPx(), 5.dp.toPx()))
                for (k in 0 until 8) {
                    val a = k * (PI.toFloat() / 4f) + 0.3f
                    val lump = c + Offset(cos(a) * main * 0.8f, sin(a) * main * 0.8f)
                    drawCircle(color, main * 0.42f, lump)
                }
                drawCircle(color, main, c)
            }
        }
        Column(
            Modifier.graphicsLayer {
                val v = p.value
                scaleX = v
                scaleY = v
                rotationZ = -6f + (1f - v) * -14f
            },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CelText(title, fontSize = 64.sp, color = Paper, outline = 3.dp, shadow = 6.dp)
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                CelText(subtitle, fontSize = 30.sp, color = Amber, outline = 2.5.dp, shadow = 4.dp)
            }
        }
    }
}
