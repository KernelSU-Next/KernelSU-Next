package com.rifsxd.ksunext.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// A placeholder sketch of the home screen drawn with the active colors
@Composable
internal fun HomePreview(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val frame = RoundedCornerShape(28.dp)

    Column(
        modifier = modifier
            .size(width = 190.dp, height = 370.dp)
            .clip(frame)
            .background(colors.background)
            .border(3.dp, colors.outlineVariant, frame)
            .padding(12.dp)
    ) {
        // Top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp, end = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
        ) {
            repeat(2) { Dot(8.dp, colors.onSurfaceVariant) }
        }
        Row(
            modifier = Modifier.padding(start = 4.dp, top = 10.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Dot(16.dp, colors.onBackground)
            Bar(90.dp, colors.onBackground, 12.dp)
        }

        // Status card with the two counters underneath
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Block(
                color = colors.primaryContainer,
                shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 5.dp, bottomEnd = 5.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Dot(26.dp, colors.onPrimaryContainer)
                    Bar(64.dp, colors.onPrimaryContainer, 10.dp)
                }
                Bar(56.dp, colors.secondaryContainer, 12.dp)
                Bar(96.dp, colors.onPrimaryContainer.copy(alpha = 0.5f), 6.dp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                CounterBlock(
                    shape = RoundedCornerShape(topStart = 5.dp, bottomStart = 16.dp, topEnd = 5.dp, bottomEnd = 5.dp),
                    modifier = Modifier.weight(1f)
                )
                CounterBlock(
                    shape = RoundedCornerShape(topStart = 5.dp, bottomStart = 5.dp, topEnd = 5.dp, bottomEnd = 16.dp),
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Info card
        Block(
            color = colors.surfaceContainerHigh,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.padding(top = 8.dp)
        ) {
            listOf(80.dp, 60.dp, 96.dp, 72.dp).forEach { width ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Dot(12.dp, colors.primary)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Bar(48.dp, colors.onSurfaceVariant.copy(alpha = 0.5f), 5.dp)
                        Bar(width, colors.onSurface, 6.dp)
                    }
                }
            }
        }

        Spacer(Modifier.weight(1f))

        // Floating bottom bar with Home selected
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surfaceContainer, CircleShape)
                .padding(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(2.2f)
                    .height(28.dp)
                    .background(colors.secondaryContainer, CircleShape),
                horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Dot(10.dp, colors.onSecondaryContainer)
                Bar(24.dp, colors.onSecondaryContainer, 6.dp)
            }
            repeat(3) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Dot(10.dp, colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun Bar(width: Dp, color: Color, height: Dp) {
    Box(Modifier.size(width, height).background(color, CircleShape))
}

@Composable
private fun Dot(size: Dp, color: Color) {
    Bar(size, color, size)
}

@Composable
private fun Block(
    color: Color,
    shape: Shape,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(color, shape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content
    )
}

@Composable
private fun CounterBlock(shape: Shape, modifier: Modifier = Modifier) {
    val content = MaterialTheme.colorScheme.onSecondaryContainer
    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.secondaryContainer, shape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Dot(14.dp, content)
            Bar(16.dp, content, 12.dp)
        }
        Bar(48.dp, content.copy(alpha = 0.5f), 5.dp)
    }
}
