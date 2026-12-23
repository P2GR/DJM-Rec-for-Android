package com.audiopro.djmrec.ui.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch

/** A bottom sheet whose [content] gets a way to close it that slides it out first, as a swipe down does. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SlidingSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        content { scope.launch { sheet.hide() }.invokeOnCompletion { if (!sheet.isVisible) onDismiss() } }
    }
}
