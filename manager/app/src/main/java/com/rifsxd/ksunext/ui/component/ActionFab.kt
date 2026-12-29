package com.rifsxd.ksunext.ui.component

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.SmallExtendedFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector

/** Pill-shaped M3 Expressive extended FAB for a screen's main action. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ActionFab(icon: ImageVector, label: String, onClick: () -> Unit) {
    SmallExtendedFloatingActionButton(
        onClick = onClick,
        shape = CircleShape,
        icon = { Icon(imageVector = icon, contentDescription = null) },
        text = { Text(label) }
    )
}
