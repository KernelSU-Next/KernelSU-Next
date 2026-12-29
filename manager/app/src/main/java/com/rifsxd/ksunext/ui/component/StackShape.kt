package com.rifsxd.ksunext.ui.component

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

private val OuterCorner = 28.dp
private val InnerCorner = 8.dp

/** Shape of an item in a vertical stack: rounded outer ends, tighter corners in between. */
fun stackShape(isFirst: Boolean = false, isLast: Boolean = false): Shape {
    val top = if (isFirst) OuterCorner else InnerCorner
    val bottom = if (isLast) OuterCorner else InnerCorner
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

fun stackShape(index: Int, count: Int): Shape =
    stackShape(isFirst = index == 0, isLast = index == count - 1)
