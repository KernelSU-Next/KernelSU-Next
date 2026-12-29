package com.rifsxd.ksunext.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp

data class LabelItemStyle(
    val containerColor: Color,
    val contentColor: Color,
    val shape: Shape,
    val textStyle: TextStyle,
)

object LabelItemDefaults {
    val style: LabelItemStyle
        @Composable get() = LabelItemStyle(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            shape = CircleShape,
            textStyle = MaterialTheme.typography.labelMedium,
        )
}

@Composable
fun LabelItem(
    text: String,
    modifier: Modifier = Modifier,
    style: LabelItemStyle = LabelItemDefaults.style,
) {
    LabelItem(
        text = { Text(text = text, style = style.textStyle) },
        modifier = modifier,
        style = style,
    )
}

@Composable
fun LabelItem(
    text: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    icon: (@Composable () -> Unit)? = null,
    style: LabelItemStyle = LabelItemDefaults.style,
) {
    Surface(
        modifier = modifier,
        shape = style.shape,
        color = style.containerColor,
        contentColor = style.contentColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Box(Modifier.size(14.dp)) { icon() }
            }
            text()
        }
    }
}
