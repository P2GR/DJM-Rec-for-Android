package com.audiopro.djmrec.ui

import android.app.Activity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Language
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.unit.dp
import com.audiopro.djmrec.AppLanguage
import com.audiopro.djmrec.R
import com.audiopro.djmrec.ui.theme.TextSecondary

/** App language row; opens the list of languages, each written in its own language. */
@Composable
fun LanguageSetting(modifier: Modifier = Modifier) {
    val activity = LocalContext.current as Activity
    val current = remember { AppLanguage.current(activity) }
    var open by rememberSaveable { mutableStateOf(false) }
    val systemDefault = stringResource(R.string.language_system_default)
    Surface(shape = RoundedCornerShape(20.dp), tonalElevation = 1.dp, modifier = modifier) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { open = true }.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Filled.Language, contentDescription = null)
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.language_title), style = MaterialTheme.typography.titleSmall)
                Text(nativeName(current, AppLanguage.options[current] ?: systemDefault),
                    style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        }
    }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(R.string.language_title)) },
        text = {
            Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                (listOf("" to systemDefault) + AppLanguage.options.toList()).forEach { (tag, name) ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected = tag == current, role = Role.RadioButton) {
                            open = false
                            if (tag != current) AppLanguage.select(activity, tag)
                        },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = tag == current, onClick = null)
                        Text(nativeName(tag, name), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.action_cancel)) } }
    )
}

/** Tagged with its language so CJK names get their own glyphs and screen readers the right voice. */
private fun nativeName(tag: String, name: String) =
    if (tag.isEmpty()) AnnotatedString(name) else AnnotatedString(name, SpanStyle(localeList = LocaleList(tag)))
