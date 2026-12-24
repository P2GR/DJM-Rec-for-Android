package com.audiopro.djmrec.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import com.audiopro.djmrec.ui.theme.DjmRecMotion
import com.audiopro.djmrec.ui.theme.rememberReducedMotion

/** Text that fades over to its next wording, or shows it [atOnce]; when only a number in it changes, that updates in place. */
@Composable
fun FadingText(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE,
    atOnce: Boolean = false) {
    val reducedMotion = rememberReducedMotion()
    AnimatedContent(text, modifier.fillMaxWidth(), transitionSpec = {
        if (atOnce) fadeIn(snap()) togetherWith fadeOut(snap()) using null
        else DjmRecMotion.fadeTransform(reduced = reducedMotion)
    }, contentKey = { it.filterNot(Char::isDigit) }, label = "text") {
        Text(it, style = style, color = color, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    }
}

/** Unfolds [content] once there is a [value], and folds it away with the last one when there is none. */
@Composable
fun <T : Any> Unfolding(value: T?, content: @Composable (T) -> Unit) {
    val reducedMotion = rememberReducedMotion()
    AnimatedContent(value, transitionSpec = { DjmRecMotion.fadeTransform(reduced = reducedMotion) },
        contentKey = { it != null }, label = "unfolding") {
        // As wide when empty, so it only unfolds down.
        Box(Modifier.fillMaxWidth()) { if (it != null) content(it) }
    }
}
