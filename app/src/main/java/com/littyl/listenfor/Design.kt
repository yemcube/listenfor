package com.littyl.listenfor

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*

fun hex(value: Int) = Color(0xFF000000.toInt() or value)

data class Paper(
    val dark: Boolean,
    val bg: Color,
    val fg: Color,
    val panel: Color,
    val muted: Color,
    val line: Color,
    val accent: Color,
    val ink: Color,
)

val Light =
    Paper(
        false,
        hex(0xF9FAFF),
        hex(0x10141C),
        hex(0xEDF1FA),
        hex(0x4B566B),
        hex(0x697992),
        hex(0x204BEB),
        Color.White,
    )
val Dark =
    Paper(
        true,
        hex(0x121722),
        hex(0xF3F6FF),
        hex(0x1C2534),
        hex(0xB9C5D9),
        hex(0x74839B),
        hex(0x89A6FF),
        hex(0x101A36),
    )
val PaperTheme = staticCompositionLocalOf { Light }
val p: Paper
    @Composable get() = PaperTheme.current
val largeType: Boolean
    @Composable get() = LocalDensity.current.fontScale >= 1.6f
/** True on short screens (landscape, split screen), where headlines and pictures give way. */
internal val compactHeight: Boolean
    @Composable get() = LocalConfiguration.current.screenHeightDp < 560

val Display = FontFamily(Font(R.font.instrument_serif))
val Sans = FontFamily(Font(R.font.dm_sans))
val corner = RoundedCornerShape(16.dp)

@Composable
fun Label(
    s: String,
    size: Int = 16,
    color: Color = p.fg,
    bold: Boolean = false,
    mod: Modifier = Modifier,
    serif: Boolean = false,
    center: Boolean = false,
) {
    val density = LocalDensity.current
    // The approved 200% specimen doubles each tier, including the display face.
    fun type(value: Float) = with(density) { (value * fontScale).dp.toSp() }
    Text(
        s,
        mod,
        color = color,
        style =
            TextStyle(
                fontFamily = if (serif) Display else Sans,
                fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
                fontSize = type(size.toFloat()),
                lineHeight = type(size * if (serif) 1.04f else 1.36f),
                platformStyle = PlatformTextStyle(includeFontPadding = false),
                lineHeightStyle =
                    LineHeightStyle(
                        LineHeightStyle.Alignment.Center,
                        LineHeightStyle.Trim.None,
                        LineHeightStyle.Mode.Fixed,
                    ),
                letterSpacing = (if (serif) -size * .026f else 0f).sp,
                textAlign = if (center) TextAlign.Center else TextAlign.Start,
            ),
    )
}

@Composable
fun Glyph(id: Int, tint: Color = p.fg, size: Int = 23, desc: String? = null) {
    Icon(painterResource(id), desc, Modifier.size(size.dp), tint)
}

@Composable
fun Title(
    s: String,
    subtitle: String = "",
    size: Int = 48,
    titleKey: String? = null,
    under: (@Composable () -> Unit)? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // As wide as the headline, so what sits under it matches the words.
        Column(if (under != null) Modifier.width(IntrinsicSize.Max) else Modifier) {
            Label(
                s,
                if (compactHeight) minOf(size, 32) else if (largeType && size > 48) 45 else size,
                serif = true,
                mod = Modifier.sharedTitle(titleKey).semantics { heading() },
            )
            under?.invoke()
        }
        if (subtitle.isNotEmpty()) Label(subtitle, color = p.muted)
    }
}

@Composable fun Line() = HorizontalDivider(color = p.line, thickness = 1.dp)

@Composable fun Gap(n: Int) = Spacer(Modifier.height(n.dp))

@Composable
fun Panel(content: @Composable ColumnScope.() -> Unit) =
    Column(
        Modifier.entrance().fillMaxWidth().background(p.panel, corner).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )

@Composable
fun Group(s: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Label(s, 14, p.accent, true)
        Box(Modifier.weight(1f)) { Line() }
    }
}

enum class ButtonKind {
    Primary,
    Secondary,
    Link,
}

@Composable
fun Action(
    s: String,
    icon: Int? = null,
    style: ButtonKind = ButtonKind.Primary,
    kind: Touch = Touch.Tap,
    full: Boolean = true,
    titleKey: String? = null,
    enabled: Boolean = true,
    click: () -> Unit,
) {
    val color =
        when (style) {
            ButtonKind.Primary -> p.ink
            ButtonKind.Secondary -> p.fg
            ButtonKind.Link -> p.accent
        }
    var m = if (full) Modifier.fillMaxWidth() else Modifier
    m = m.clip(corner)
    m =
        when (style) {
            ButtonKind.Primary -> m.background(p.accent)
            ButtonKind.Secondary -> m.background(p.panel).border(1.dp, p.line, corner)
            ButtonKind.Link -> m
        }
    Row(
        m.then(
                if (enabled) Modifier.touch(kind, click = click)
                else Modifier.semantics { disabled() }
            )
            .then(if (enabled) Modifier else Modifier.alpha(.55f))
            .heightIn(min = if (style == ButtonKind.Link) 48.dp else 56.dp)
            .padding(horizontal = if (full) 12.dp else 6.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Glyph(icon, color, if (style == ButtonKind.Link) 19 else 23)
        Label(
            s,
            if (style == ButtonKind.Link) 16 else 17,
            color,
            true,
            mod = Modifier.sharedTitle(titleKey),
            center = true,
        )
    }
}

@Composable
fun Note(icon: Int, s: String, centered: Boolean = false) {
    Row(
        if (centered) Modifier.fillMaxWidth() else Modifier,
        horizontalArrangement =
            Arrangement.spacedBy(
                8.dp,
                if (centered) Alignment.CenterHorizontally else Alignment.Start,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(icon, p.muted, 19)
        Label(s, 14, p.muted)
    }
}

@Composable
fun Back(s: String, click: () -> Unit, titleKey: String? = null) {
    Row(
        Modifier.heightIn(min = 48.dp).touch(click = click),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Glyph(R.drawable.ic_back, desc = "Back")
        Label(s, 14, p.muted, mod = Modifier.sharedTitle(titleKey))
    }
}

@Composable
fun Page(
    gap: Int = 24,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy((if (largeType) 16 else gap).dp),
                content = content,
            )
            if (footer != null)
                Column(
                    Modifier.entrance().fillMaxWidth().padding(top = gap.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    content = footer,
                )
        }
    }
}

fun soundIcon(name: String) =
    when (name) {
        "Knock" -> R.drawable.ic_knock
        "Doorbell" -> R.drawable.ic_bell
        else -> R.drawable.ic_timer
    }
