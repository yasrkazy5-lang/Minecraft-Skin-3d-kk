package com.kkmc.skin3d.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Minecraft-inspired pixel palette. */
object PixelColors {
    val Bg = Color(0xFF0E1B24)
    val BgDeep = Color(0xFF09141B)
    val Panel = Color(0xFF16303D)
    val PanelDark = Color(0xFF102430)
    val PanelLight = Color(0xFF1E4254)
    val Border = Color(0xFF2C6079)
    val BorderLight = Color(0xFF3E86A6)
    val Cyan = Color(0xFF16B8E8)
    val CyanDark = Color(0xFF0E8AB0)
    val CyanDeep = Color(0xFF0A5F7A)
    val Grass = Color(0xFF5FBE4A)
    val GrassDark = Color(0xFF2F8F3A)
    val Gold = Color(0xFFF2B233)
    val GoldDark = Color(0xFFB57A16)
    val Red = Color(0xFFE5484D)
    val RedDark = Color(0xFF9B2C31)
    val Text = Color(0xFFEAF6FB)
    val TextDim = Color(0xFF9DBBC9)
    val TextMuted = Color(0xFF6A8B9B)
    val Black = Color(0xFF06090C)
    val Dirt = Color(0xFF6B4A2F)
}

val PixelFont: FontFamily = FontFamily.Monospace

@Composable
fun PixelText(
    text: String,
    color: Color = PixelColors.Text,
    size: TextUnit = 14.sp,
    weight: FontWeight = FontWeight.Bold,
    align: TextAlign = TextAlign.Start,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    lineHeight: TextUnit = TextUnit.Unspecified,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = TextStyle(
            color = color,
            fontSize = size,
            fontWeight = weight,
            fontFamily = PixelFont,
            textAlign = align,
            lineHeight = lineHeight,
            letterSpacing = 0.2.sp,
        ),
        maxLines = maxLines,
    )
}

/** Chunky pixel panel with hard border and a "drop" shadow block. */
@Composable
fun PixelPanel(
    modifier: Modifier = Modifier,
    background: Color = PixelColors.Panel,
    border: Color = PixelColors.Border,
    padding: PaddingValues = PaddingValues(12.dp),
    content: @Composable () -> Unit,
) {
    Box(modifier = modifier) {
        // pixel drop shadow
        Box(
            Modifier
                .matchParentSize()
                .padding(start = 4.dp, top = 4.dp)
                .background(PixelColors.BgDeep, RoundedCornerShape(2.dp))
        )
        Box(
            Modifier
                .matchParentSize()
                .padding(end = 4.dp, bottom = 4.dp)
                .background(background, RoundedCornerShape(2.dp))
                .border(2.dp, border, RoundedCornerShape(2.dp))
                .padding(padding)
        ) {
            content()
        }
    }
}

/** Square pixel button with a 3D pressed look. */
@Composable
fun PixelButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = PixelColors.Cyan,
    textColor: Color = PixelColors.Black,
    enabled: Boolean = true,
    icon: String? = null,
    small: Boolean = false,
    selected: Boolean = false,
) {
    val bg = when {
        !enabled -> PixelColors.PanelLight
        selected -> PixelColors.Gold
        else -> color
    }
    val fg = when {
        !enabled -> PixelColors.TextMuted
        selected -> PixelColors.Black
        else -> textColor
    }
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .then(if (enabled) Modifier.clickable(interactionSource = interaction, indication = null, onClick = onClick) else Modifier)
            .padding(end = 3.dp, bottom = 3.dp)
            .background(PixelColors.BgDeep, RoundedCornerShape(2.dp))
            .padding(start = 3.dp, top = 3.dp)
            .background(bg, RoundedCornerShape(2.dp))
            .border(2.dp, if (selected) PixelColors.Gold else PixelColors.Black.copy(alpha = 0.55f), RoundedCornerShape(2.dp))
            .padding(horizontal = if (small) 8.dp else 12.dp, vertical = if (small) 5.dp else 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            if (icon != null) {
                PixelIcon(icon, size = if (small) 14.dp else 18.dp, tint = fg)
                Spacer(Modifier.width(6.dp))
            }
            PixelText(text, color = fg, size = if (small) 12.sp else 14.sp, align = TextAlign.Center, maxLines = 2)
        }
    }
}

/** Small square icon button. */
@Composable
fun PixelIconButton(
    icon: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = PixelColors.Text,
    background: Color = PixelColors.Panel,
    border: Color = PixelColors.Border,
    size: Dp = 40.dp,
    contentDescription: String? = null,
) {
    Box(
        modifier = modifier
            .size(size)
            .clickable(onClick = onClick)
            .background(background, RoundedCornerShape(2.dp))
            .border(2.dp, border, RoundedCornerShape(2.dp)),
        contentAlignment = Alignment.Center,
    ) {
        PixelIcon(icon, size = size * 0.55f, tint = tint)
    }
}

/** Selectable chip. */
@Composable
fun PixelChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = PixelColors.Cyan,
) {
    val bg = if (selected) accent else PixelColors.PanelDark
    val fg = if (selected) PixelColors.Black else PixelColors.TextDim
    Box(
        modifier = modifier
            .clickable(onClick = onClick)
            .background(bg, RoundedCornerShape(2.dp))
            .border(2.dp, if (selected) PixelColors.Black else PixelColors.Border, RoundedCornerShape(2.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        PixelText(text, color = fg, size = 12.sp, maxLines = 1)
    }
}

/** Checkerboard shown behind transparent previews to make transparency visible. */
@Composable
fun CheckerBackground(modifier: Modifier = Modifier, light: Color = Color(0xFF34566A), dark: Color = Color(0xFF254253), cell: Dp = 16.dp) {
    Canvas(modifier = modifier) {
        val c = cell.toPx()
        val cols = (size.width / c).toInt() + 1
        val rows = (size.height / c).toInt() + 1
        for (r in 0 until rows) for (col in 0 until cols) {
            drawRect(if ((r + col) % 2 == 0) light else dark, topLeft = Offset(col * c, r * c), size = Size(c, c))
        }
    }
}

/** Pixel icon from a 9x9 bitmap pattern. */
@Composable
fun PixelIcon(icon: String, size: Dp = 20.dp, tint: Color = PixelColors.Text, modifier: Modifier = Modifier) {
    val pattern = PixelIcons.patterns[icon] ?: PixelIcons.patterns["cube"]!!
    val mirror = LocalLayoutDirection.current == LayoutDirection.Rtl && PixelIcons.mirrorInRtl.contains(icon)
    Canvas(modifier = modifier.size(size)) {
        drawPixelPattern(pattern, tint, mirror)
    }
}

internal fun DrawScope.drawPixelPattern(pattern: List<String>, tint: Color, mirror: Boolean = false) {
    val n = pattern.size
    if (n == 0) return
    val cell = minOf(size.width, size.height) / n
    val ox = (size.width - cell * n) / 2f
    val oy = (size.height - cell * n) / 2f
    for (row in 0 until n) {
        val line = pattern[row]
        for (col in line.indices) {
            if (line[col] == '#') {
                val c = if (mirror) n - 1 - col else col
                drawRect(tint, topLeft = Offset(ox + c * cell, oy + row * cell), size = Size(cell + 0.3f, cell + 0.3f))
            }
        }
    }
}

object PixelIcons {
    val mirrorInRtl = setOf("back")
    val patterns: Map<String, List<String>> = mapOf(
        "logo" to listOf(
            "............",
            "............",
            "..###..###..",
            "..###..###..",
            "..###..###..",
            "..###..###..",
            "............",
            "......###...",
            "....#####..#",
            "..##########",
            ".#########..",
            "............",
        ),
        "home" to listOf(
            "....#....",
            "...###...",
            "..#####..",
            ".#######.",
            "#########",
            ".##...##.",
            ".##.#.##.",
            ".##.#.##.",
            ".##...##.",
        ),
        "skin" to listOf(
            ".##...##.",
            "#########",
            "#########",
            "..#####..",
            "..#####..",
            "..#####..",
            "..#####..",
            "..#####..",
            "..#####..",
        ),
        "cube" to listOf(
            "..######.",
            ".#.....#.",
            "#.....#.#",
            "#....#..#",
            "#...#...#",
            "#..#....#",
            "#.#.....#",
            "##.....#.",
            "########.",
        ),
        "live" to listOf(
            "...###...",
            ".........",
            ".#######.",
            "#...#...#",
            "#..###..#",
            "#.#...#.#",
            "#..#.#..#",
            "#...#...#",
            ".#######.",
        ),
        "image" to listOf(
            "#########",
            "#...#...#",
            "#..##...#",
            "#.###..##",
            "#.###.###",
            "##.######",
            "#########",
            ".........",
            ".........",
        ),
        "play" to listOf(
            ".........",
            ".##......",
            ".####....",
            ".######..",
            ".########",
            ".######..",
            ".####....",
            ".##......",
            ".........",
        ),
        "gallery" to listOf(
            ".#######.",
            ".#.....#.",
            ".#..##.#.",
            ".#..#..#.",
            ".#.##..#.",
            ".#.....#.",
            ".#######.",
            "..#....#.",
            "..######.",
        ),
        "gear" to listOf(
            "...#.#...",
            ".#.###.#.",
            "..#####..",
            "###...###",
            ".#.....#.",
            "###...###",
            "..#####..",
            ".#.###.#.",
            "...#.#...",
        ),
        "back" to listOf(
            ".........",
            "...#.....",
            "..##.....",
            ".###.....",
            "####.....",
            ".###.....",
            "..##.....",
            "...#.....",
            ".........",
        ),
        "flip" to listOf(
            "....#....",
            "...##....",
            "..#######",
            ".........",
            "#######..",
            "....##...",
            "....#....",
            ".........",
            ".........",
        ),
        "circle" to listOf(
            "..#####..",
            ".#.....#.",
            "#.......#",
            "#.......#",
            "#.......#",
            "#.......#",
            "#.......#",
            ".#.....#.",
            "..#####..",
        ),
        "rec" to listOf(
            "..#####..",
            ".##...##.",
            "##..#..##",
            "##.###.##",
            "##.###.##",
            "##.###.##",
            "##..#..##",
            ".##...##.",
            "..#####..",
        ),
        "stop" to listOf(
            ".........",
            ".#######.",
            ".#######.",
            ".#######.",
            ".#######.",
            ".#######.",
            ".#######.",
            ".#######.",
            ".........",
        ),
        "check" to listOf(
            ".........",
            ".......#.",
            "......##.",
            "#....##..",
            "##..##...",
            ".####....",
            "..##.....",
            ".........",
            ".........",
        ),
        "close" to listOf(
            "#.......#",
            ".#.....#.",
            "..#...#..",
            "...#.#...",
            "....#....",
            "...#.#...",
            "..#...#..",
            ".#.....#.",
            "#.......#",
        ),
        "trash" to listOf(
            "..#####..",
            ".........",
            ".#######.",
            ".#.#.#.#.",
            ".#.#.#.#.",
            ".#.#.#.#.",
            ".#.#.#.#.",
            ".#######.",
            ".........",
        ),
        "plus" to listOf(
            "....#....",
            "....#....",
            "....#....",
            "#########",
            "#########",
            "....#....",
            "....#....",
            "....#....",
            ".........",
        ),
        "save" to listOf(
            "....#....",
            "....#....",
            "....#....",
            "..#.#.#..",
            "..#####..",
            "...###...",
            "....#....",
            "#########",
            ".........",
        ),
        "eye" to listOf(
            ".........",
            "..#####..",
            ".#.....#.",
            "#...#...#",
            "#..###..#",
            "#...#...#",
            ".#.....#.",
            "..#####..",
            ".........",
        ),
        "lock" to listOf(
            "..#####..",
            ".#.....#.",
            ".#.....#.",
            "#########",
            "#########",
            "###...###",
            "###...###",
            "#########",
            "#########",
        ),
        "star" to listOf(
            "....#....",
            "....#....",
            "...###...",
            "#########",
            ".#######.",
            "..#####..",
            "..##.##..",
            ".##...##.",
            ".........",
        ),
        "grid" to listOf(
            "###.###..",
            "###.###..",
            "###.###..",
            ".........",
            "###.###..",
            "###.###..",
            "###.###..",
            ".........",
            ".........",
        ),
    )
}
