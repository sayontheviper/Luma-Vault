package com.example.ui.components

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically

/** One feel for everything that slides up: a quick, settled spring in and a clean exit. */
val panelEnter: EnterTransition =
    slideInVertically(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)) { it / 3 } +
        scaleIn(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow), initialScale = 0.96f) +
        fadeIn(tween(180))

val panelExit: ExitTransition =
    slideOutVertically(tween(180, easing = FastOutLinearInEasing)) { it / 3 } +
        scaleOut(tween(180), targetScale = 0.97f) + fadeOut(tween(140))
