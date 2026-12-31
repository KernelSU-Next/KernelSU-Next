package com.rifsxd.ksunext.ui.component

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemColors
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp

@Composable
fun switchItemColors(
    checked: Boolean,
    enabled: Boolean = true,
    uncheckedContainerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
): ListItemColors =
    ListItemDefaults.colors(
        containerColor = if (checked && enabled) MaterialTheme.colorScheme.secondaryContainer
        else uncheckedContainerColor,
        headlineColor = if (checked && enabled) MaterialTheme.colorScheme.onSecondaryContainer
        else MaterialTheme.colorScheme.onSurface,
        supportingColor = if (checked && enabled) MaterialTheme.colorScheme.onSecondaryContainer
        else MaterialTheme.colorScheme.onSurfaceVariant,
        leadingIconColor = if (checked && enabled) MaterialTheme.colorScheme.onSecondaryContainer
        else MaterialTheme.colorScheme.primary,
    )

@Composable
fun CenteredListItem(
    modifier: Modifier = Modifier,
    overlineContent: (@Composable () -> Unit)? = null,
    headlineContent: @Composable () -> Unit,
    supportingContent: (@Composable () -> Unit)? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    colors: ListItemColors = ListItemDefaults.colors(),
    shape: Shape = RectangleShape,
) {
    Surface(
        modifier = modifier,
        shape = shape,
        color = colors.containerColor,
        contentColor = colors.contentColor
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = if (supportingContent == null) 56.dp else 72.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leadingContent != null) {
                CompositionLocalProvider(LocalContentColor provides colors.leadingContentColor) {
                    leadingContent()
                }
                Spacer(Modifier.width(16.dp))
            }

            Column(modifier = Modifier.weight(1f)) {
                overlineContent?.let {
                    CompositionLocalProvider(LocalContentColor provides colors.overlineContentColor) {
                        it()
                    }
                }
                headlineContent()
                supportingContent?.let {
                    CompositionLocalProvider(LocalContentColor provides colors.supportingContentColor) {
                        it()
                    }
                }
            }

            if (trailingContent != null) {
                Spacer(Modifier.width(16.dp))
                CompositionLocalProvider(LocalContentColor provides colors.trailingContentColor) {
                    Box(contentAlignment = Alignment.Center) {
                        trailingContent()
                    }
                }
            }
        }
    }
}

@Composable
fun SwitchItem(
    icon: ImageVector? = null,
    title: String,
    summary: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    beta: Boolean = false,
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.medium,
    colors: ListItemColors = switchItemColors(checked, enabled),
    supportingContent: (@Composable () -> Unit)? = null,
    onCheckedChange: (Boolean) -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val switchInteractionSource = remember { MutableInteractionSource() }
    val stateAlpha = remember(checked, enabled) { Modifier.alpha(if (enabled) 1f else 0.5f) }

    CenteredListItem(
        modifier = modifier.clip(shape).then(Modifier
            .toggleable(
                value = checked,
                interactionSource = interactionSource,
                role = Role.Switch,
                enabled = enabled,
                indication = LocalIndication.current,
                onValueChange = onCheckedChange
            )),
        colors = colors,
        shape = shape,
        headlineContent = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (beta) {
                    LabelItem(
                        modifier = Modifier.then(stateAlpha),
                        text = "Beta"
                    )
                }
                Text(
                    modifier = Modifier.then(stateAlpha),
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        leadingContent = icon?.let {
            {
                Icon(
                    modifier = Modifier.then(stateAlpha),
                    imageVector = icon,
                    contentDescription = null
                )
            }
        },
        trailingContent = {
            ExpressiveSwitch(
                checked = checked,
                enabled = enabled,
                onCheckedChange = onCheckedChange,
                interactionSource = switchInteractionSource
            )
        },
        supportingContent = {
            if (supportingContent != null) {
                supportingContent()
            } else if (summary != null) {
                Text(
                    modifier = Modifier.then(stateAlpha),
                    text = summary
                )
            }
        }
    )
}

@Composable
fun RadioItem(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    CenteredListItem(
        headlineContent = {
            Text(title)
        },
        leadingContent = {
            RadioButton(selected = selected, onClick = onClick)
        }
    )
}
