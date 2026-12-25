package app.liftbeats.design

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp

/** A phone on its side: little height, so things go next to each other instead of below. */
@Composable
fun isLowWindow() = windowHeight() < 480.dp

@Composable
fun windowHeight() = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }

/** Android's own bars and the camera hole. */
val safeEdges: WindowInsets @Composable get() = WindowInsets.systemBars.union(WindowInsets.displayCutout)
val safeSides: WindowInsets @Composable get() = safeEdges.only(WindowInsetsSides.Horizontal)
