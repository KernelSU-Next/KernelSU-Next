package com.rifsxd.ksunext.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.rifsxd.ksunext.R
import com.rifsxd.ksunext.ui.rememberScrollConnection

@Composable
fun LogOutput(
    text: String,
    scrollState: ScrollState,
    modifier: Modifier = Modifier,
    // Hoisted so the screen can lower its snackbar while the button is hidden.
    isScrollingDown: MutableState<Boolean> = remember { mutableStateOf(false) },
    action: @Composable () -> Unit = {},
) {
    // Same hide-on-scroll behaviour as the floating nav bar.
    val scrollOffset = remember { mutableStateOf(0f) }
    val previousScrollOffset = remember { mutableStateOf(0f) }
    val scrollConnection = rememberScrollConnection(
        isScrollingDown = isScrollingDown,
        scrollOffset = scrollOffset,
        previousScrollOffset = previousScrollOffset,
        threshold = 30f,
    )

    LaunchedEffect(text) {
        // New output brings the button back.
        isScrollingDown.value = false
        scrollState.animateScrollTo(scrollState.maxValue)
    }

    Box(modifier = modifier.fillMaxSize().padding(16.dp)) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.Terminal, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = stringResource(R.string.log_output),
                            modifier = Modifier.padding(start = 12.dp).semantics { heading() },
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .nestedScroll(scrollConnection)
                            .verticalScroll(scrollState)
                            .padding(horizontal = 20.dp)
                    ) {
                        Text(
                            text = text,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                        )
                        // Lets the last lines scroll clear of the action button.
                        Spacer(Modifier.height(88.dp))
                    }
                }

                // Floats over the console and slides off its bottom edge, like the nav bar.
                AnimatedVisibility(
                    visible = !isScrollingDown.value,
                    modifier = Modifier.align(Alignment.BottomEnd),
                    enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                    exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
                ) {
                    // Padding is inside so the slide covers the whole gap to the edge.
                    Box(modifier = Modifier.padding(16.dp)) {
                        action()
                    }
                }
            }
        }
    }
}
