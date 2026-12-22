package com.littyl.listenfor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

/**
 * How something stands, said out loud when it changes. Deliberately unlike a choice: no outline, no
 * radio circle, only as wide as its words. Filled tint when it's good, neutral when it isn't yet.
 */
@Composable
internal fun StatusNote(good: Boolean, text: String, modifier: Modifier = Modifier) {
    Row(
        modifier
            .entrance()
            .background(if (good) p.accent.copy(alpha = .14f) else p.panel, RoundedCornerShape(24.dp))
            .padding(start = 10.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)
            .semantics(mergeDescendants = true) {
                liveRegion = LiveRegionMode.Polite
                stateDescription = if (good) "Ready" else "Not yet"
            },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(26.dp).background(if (good) p.accent else p.bg, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Glyph(if (good) R.drawable.ic_check else R.drawable.ic_clock, if (good) p.ink else p.muted, 16)
        }
        Label(text, 15, p.fg, true, Modifier.weight(1f, fill = false))
    }
}
