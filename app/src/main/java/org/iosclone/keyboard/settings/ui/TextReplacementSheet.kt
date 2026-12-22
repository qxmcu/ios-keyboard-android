package org.iosclone.keyboard.settings.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.PlatformImeOptions
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.iosclone.keyboard.R
import org.iosclone.keyboard.dictionary.TextReplacementManager
import org.iosclone.keyboard.i18n.tr

/**
 * Settings › Typing › Text Replacement (issue #28), like iOS: the list of shortcuts, a page to
 * add or change one (the phrase may have several lines), and saving them to a file.
 */
@Composable
fun TextReplacementSheet(manager: TextReplacementManager, dialogs: SettingsDialogs, onDone: () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    var items by remember { mutableStateOf(manager.getAllShortcuts().toSortedMap().toList()) }
    // null: closed, "" to "": a new one.
    var editing by remember { mutableStateOf<Pair<String, String>?>(null) }
    fun reload() { items = manager.getAllShortcuts().toSortedMap().toList() }
    fun toast(s: String) = Toast.makeText(context, tr(s), Toast.LENGTH_SHORT).show()

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val ok = try { context.contentResolver.openOutputStream(uri)?.use { it.write(manager.export().toByteArray()); true } ?: false } catch (_: Exception) { false }
        toast(if (ok) "Shortcuts saved" else "Couldn't save the shortcuts")
    }
    val load = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val n = try {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }?.let { manager.addAll(TextReplacementManager.parse(it)) } ?: 0
        } catch (_: Exception) { 0 }
        reload()
        if (n > 0) Toast.makeText(context, tr("{0} shortcuts added").replace("{0}", "$n"), Toast.LENGTH_SHORT).show()
        else dialogs.alert(IOSAlertSpec(title = "No Shortcuts Found", confirmText = "OK",
            message = "Pick a file saved here, a Gboard dictionary export, or a text file with one shortcut,phrase per line."))
    }

    GlassSheet("Text Replacement", onDone, tag = "text_replacement",
        subtitle = "Type a shortcut and a space to get the phrase. Shortcuts can have symbols, like #ad or ;home.",
        actions = {
            GlassIconButton(R.drawable.ic_set_plus, "Add Shortcut", { editing = "" to "" }, Modifier.testTag("shortcut_add"))
            GlassCapsuleButton("Done", onDone, prominent = true)
        }) {
        if (items.isNotEmpty()) Column(
            Modifier.fillMaxWidth().glassInset()
                .heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.5f).dp)
                .verticalScroll(rememberScrollState())
        ) {
            items.forEachIndexed { i, (shortcut, phrase) ->
                if (i > 0) GlassDivider()
                Row(
                    Modifier.fillMaxWidth().clickable { editing = shortcut to phrase }.padding(horizontal = 18.dp, vertical = 13.dp).testTag("shortcut_row"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(phrase.replace(Regex("\\s*\\n\\s*"), " "), fontSize = 16.sp, color = iosText(dark), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(12.dp))
                    Text(shortcut, fontSize = 16.sp, color = iosSecondary(dark), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.heightIn(min = 20.dp))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassWideButton("Import from File", { load.launch(arrayOf("*/*")) }, Modifier.weight(1f))
            GlassWideButton("Save to File", { save.launch("shortcuts.json") }, Modifier.weight(1f), enabled = items.isNotEmpty())
        }
    }
    editing?.let { (shortcut, phrase) ->
        ShortcutEditor(shortcut, phrase, taken = { it != shortcut && items.any { p -> p.first == it } },
            onCancel = { editing = null },
            onDelete = if (shortcut.isEmpty()) null else ({ manager.deleteShortcut(shortcut); reload(); editing = null }),
            onSave = { s, p ->
                if (shortcut.isNotEmpty() && s != shortcut) manager.deleteShortcut(shortcut)
                manager.addOrUpdateShortcut(s, p); reload(); editing = null
            })
    }
}

/** One shortcut: Phrase and Shortcut fields, as on iOS. */
@Composable
private fun ShortcutEditor(shortcut: String, phrase: String, taken: (String) -> Boolean, onCancel: () -> Unit, onDelete: (() -> Unit)?, onSave: (String, String) -> Unit) {
    val dark = isSystemInDarkTheme()
    var s by remember { mutableStateOf(shortcut) }
    var p by remember { mutableStateOf(phrase) }
    val key = s.trim().lowercase()
    val problem = if (s.isBlank()) null else TextReplacementManager.problem(s) ?: if (taken(key)) "There is already a phrase for this shortcut" else null
    GlassSheet(if (shortcut.isEmpty()) "New Shortcut" else "Edit Shortcut", onCancel, tag = "shortcut_editor") {
        ShortcutField("Phrase", p, "On my way!", "shortcut_phrase", lines = 6, caps = true) { p = it }
        Spacer(Modifier.height(10.dp))
        ShortcutField("Shortcut", s, "omw", "shortcut_key", lines = 1, caps = false) { s = it }
        if (problem != null) Text(tr(problem), fontSize = 13.sp, color = Color(0xFFFF3B30), modifier = Modifier.padding(start = 8.dp, top = 8.dp))
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onDelete != null) GlassWideButton("Delete", onDelete, Modifier.weight(1f), GlassTone.RED)
            else GlassWideButton("Cancel", onCancel, Modifier.weight(1f))
            GlassWideButton("Save", { onSave(key, p.trim()) }, Modifier.weight(1f).testTag("shortcut_save"), GlassTone.PROMINENT,
                enabled = s.isNotBlank() && p.isNotBlank() && problem == null)
        }
    }
}

@Composable
private fun ShortcutField(label: String, value: String, hint: String, tag: String, lines: Int, caps: Boolean, onChange: (String) -> Unit) {
    val dark = isSystemInDarkTheme()
    Text(tr(label), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = iosSecondary(dark), modifier = Modifier.padding(start = 8.dp, bottom = 6.dp))
    BasicTextField(
        value = value, onValueChange = onChange, singleLine = lines == 1, maxLines = lines,
        textStyle = TextStyle(color = iosText(dark), fontSize = 17.sp), cursorBrush = SolidColor(glassAccent(dark)),
        keyboardOptions = KeyboardOptions(capitalization = if (caps) KeyboardCapitalization.Sentences else KeyboardCapitalization.None, autoCorrectEnabled = caps,
            platformImeOptions = if (caps) null else PlatformImeOptions(org.iosclone.keyboard.service.IOSInputMethodService.AS_TYPED)),
        modifier = Modifier.fillMaxWidth().glassField().padding(horizontal = 14.dp, vertical = 13.dp).testTag(tag),
        decorationBox = { inner -> Box { if (value.isEmpty()) Text(hint, fontSize = 17.sp, color = iosSecondary(dark).copy(alpha = 0.6f)); inner() } }
    )
}
