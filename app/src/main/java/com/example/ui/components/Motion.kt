package com.example.ui.components

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically

/** One feel for everything that slides up: a quick, settled spring in and a clean exit. */
val panelEnter: EnterTransition =
    slideInVertically(spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)) { it / 3 } +
        fadeIn(tween(160))

val panelExit: ExitTransition =
    slideOutVertically(tween(180, easing = FastOutLinearInEasing)) { it / 3 } + fadeOut(tween(140))
