package com.worktools.emptylog

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** Three small flags; tap one to switch the whole app to that language. */
@Composable
fun LanguageFlags(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (l in Lang.values()) {
            val selected = I18n.lang == l
            val shape = RoundedCornerShape(4.dp)
            Box(
                Modifier
                    .shadow(if (selected) 6.dp else 2.dp, shape)
                    .clip(shape)
                    .border(if (selected) 2.5.dp else 1.dp, if (selected) HazardYellow else Color.Black.copy(alpha = 0.5f), shape)
                    .clickable { I18n.set(ctx, l); Reminders.createChannels(ctx.applicationContext) }
                    .alpha(if (selected) 1f else 0.6f),
            ) {
                Flag(l, Modifier.size(width = 36.dp, height = 24.dp).padding(if (selected) 2.5.dp else 1.dp))
            }
        }
    }
}

@Composable
fun Flag(lang: Lang, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        when (lang) {
            Lang.EN -> drawUk()
            Lang.PL -> {
                drawRect(Color.White, size = Size(size.width, size.height / 2))
                drawRect(Color(0xFFDC143C), Offset(0f, size.height / 2), Size(size.width, size.height / 2))
            }
            Lang.NL -> {
                val h = size.height / 3
                drawRect(Color(0xFFAE1C28), size = Size(size.width, h))
                drawRect(Color.White, Offset(0f, h), Size(size.width, h))
                drawRect(Color(0xFF21468B), Offset(0f, 2 * h), Size(size.width, size.height - 2 * h))
            }
        }
    }
}

/** Simplified Union Jack: blue field, white + red diagonals, white + red cross. */
private fun DrawScope.drawUk() {
    val blue = Color(0xFF012169)
    val red = Color(0xFFC8102E)
    val w = size.width
    val h = size.height
    drawRect(blue)
    clipRect {
        drawLine(Color.White, Offset(0f, 0f), Offset(w, h), strokeWidth = h * 0.2f)
        drawLine(Color.White, Offset(w, 0f), Offset(0f, h), strokeWidth = h * 0.2f)
        drawLine(red, Offset(0f, 0f), Offset(w, h), strokeWidth = h * 0.07f)
        drawLine(red, Offset(w, 0f), Offset(0f, h), strokeWidth = h * 0.07f)
    }
    drawRect(Color.White, Offset(w / 2 - h * 0.17f, 0f), Size(h * 0.34f, h))
    drawRect(Color.White, Offset(0f, h / 2 - h * 0.17f), Size(w, h * 0.34f))
    drawRect(red, Offset(w / 2 - h * 0.1f, 0f), Size(h * 0.2f, h))
    drawRect(red, Offset(0f, h / 2 - h * 0.1f), Size(w, h * 0.2f))
}
