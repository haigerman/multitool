package me.winterkind.multitool

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.winterkind.multitool.clock.formatTime
import me.winterkind.multitool.clock.rememberTickingTime
import me.winterkind.multitool.ui.LText
import me.winterkind.multitool.ui.Lcars
import me.winterkind.multitool.ui.LcarsBlock
import me.winterkind.multitool.ui.LcarsElbow
import java.time.LocalDate

/** The LCARS chrome: top elbow with title and clock, sidebar menu, bottom elbow. */
@Composable
fun LcarsFrame(
    section: Section,
    onSelect: (Section) -> Unit,
    offsetMs: Long,
    synced: Boolean,
    /** Frame colour; changes with a smooth transition (e.g. band colour in the WiFi detail view). */
    accent: Color = Lcars.Orange,
    /** Code shown in the top elbow, defaults to the section's. */
    code: String = section.code,
    content: @Composable () -> Unit,
) {
    val frameColor by animateColorAsState(accent, tween(700), label = "frame")
    Column(
        Modifier
            .fillMaxSize()
            .background(Lcars.Black)
            .safeDrawingPadding()
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Header(code, offsetMs, synced, frameColor)
        Spacer(Modifier.height(Lcars.Gap))
        Row(Modifier.weight(1f)) {
            Sidebar(section, onSelect, frameColor)
            Spacer(Modifier.width(14.dp))
            Box(Modifier.weight(1f).padding(top = 6.dp)) { content() }
        }
        Spacer(Modifier.height(Lcars.Gap))
        Footer(frameColor)
    }
}

@Composable
private fun Header(code: String, offsetMs: Long, synced: Boolean, color: Color) {
    val now = rememberTickingTime(offsetMs)
    Box(Modifier.fillMaxWidth().height(96.dp)) {
        LcarsElbow(
            Modifier.fillMaxSize(),
            color = color,
            top = true,
            segments = listOf(0.55f to Lcars.Tan, 0.62f to Lcars.Lilac),
        )
        // Title sits in a black cut-out on the right end of the bar.
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .offset(y = (-6).dp)
                .background(Lcars.Black)
                .padding(start = 10.dp)
        ) {
            LText("Intrepid Multitool", size = 26.sp, color = color, weight = FontWeight.Bold, maxLines = 1)
        }
        LText(
            "LCARS $code",
            size = 14.sp,
            color = Lcars.Black,
            weight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 4.dp),
        )
        Column(
            Modifier.align(Alignment.BottomEnd),
            horizontalAlignment = Alignment.End,
        ) {
            LText(
                if (synced) "PTB-synchron" else "Gerätezeit",
                size = 12.sp,
                color = if (synced) Lcars.Green else Lcars.Periwinkle,
            )
            LText(formatTime(now), size = 34.sp, color = Lcars.Tan, weight = FontWeight.Bold)
        }
    }
}

@Composable
private fun Sidebar(selected: Section, onSelect: (Section) -> Unit, accent: Color) {
    val colors = listOf(Lcars.Peach, Lcars.Lilac, Lcars.Periwinkle, Lcars.Sky, Lcars.Gold, Lcars.Mars, Lcars.Pink, Lcars.Orange)
    // Blocks share the available height (34–64 dp each), so all sections fit on small phones too.
    BoxWithConstraints(Modifier.fillMaxHeight()) {
        val n = Section.entries.size
        val gap = Lcars.Gap
        val reserved = 40.dp + 40.dp + gap * (n + 1)
        var blockH = (maxHeight - reserved) / n
        val showNumberBlock = blockH >= 40.dp
        if (!showNumberBlock) blockH = (maxHeight - 40.dp - gap * n) / n
        blockH = blockH.coerceIn(34.dp, 64.dp)
        Column(Modifier.fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(gap)) {
            Section.entries.forEachIndexed { i, s ->
                LcarsBlock(
                    label = s.title,
                    color = colors[i % colors.size],
                    selected = s == selected,
                    height = blockH,
                    onClick = { onSelect(s) },
                )
            }
            // Decorative filler blocks with "random" LCARS numbers.
            if (showNumberBlock) LcarsBlock("47-${LocalDate.now().dayOfYear}", Lcars.Violet, height = 40.dp)
            LcarsBlock("NCC-74656", accent, Modifier.weight(1f), height = 40.dp)
        }
    }
}

@Composable
private fun Footer(color: Color) {
    Box(Modifier.fillMaxWidth().height(44.dp)) {
        LcarsElbow(
            Modifier.fillMaxSize(),
            color = color,
            top = false,
            barHeight = 14.dp,
            innerRadius = 14.dp,
            segments = listOf(0.4f to Lcars.Periwinkle, 0.48f to Lcars.Peach),
        )
        LText(
            "Sternenflotte",
            size = 12.sp,
            color = Lcars.Black,
            weight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.TopStart).padding(start = 8.dp, top = 4.dp),
        )
    }
}
