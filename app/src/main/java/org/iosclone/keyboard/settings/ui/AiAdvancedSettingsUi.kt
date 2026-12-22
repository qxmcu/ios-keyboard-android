package org.iosclone.keyboard.settings.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PlatformImeOptions
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.iosclone.keyboard.R
import org.iosclone.keyboard.i18n.tr
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.writingtools.AiDiagnostics
import org.iosclone.keyboard.writingtools.AiErrors
import org.iosclone.keyboard.writingtools.AiHeader
import org.iosclone.keyboard.writingtools.GeminiWritingToolsClient
import org.json.JSONObject

/**
 * Optional Advanced settings for the user's own OpenAI-compatible AI service:
 * extra headers, request parameters, timeouts and Test Connection. Hidden for Gemini.
 */
@Composable
fun CustomAiAdvancedSection(prefs: KeyboardPreferences, dialogs: SettingsDialogs) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var headers by remember { mutableStateOf(prefs.customAiHeaders) }
    var temperature by remember { mutableStateOf(prefs.customAiTemperature) }
    var maxTokens by remember { mutableStateOf(prefs.customAiMaxTokens) }
    var reasoning by remember { mutableStateOf(prefs.customAiReasoningEffort) }
    var extraJson by remember { mutableStateOf(prefs.customAiExtraJson) }
    var connectTimeout by remember { mutableIntStateOf(prefs.customAiConnectTimeoutSec) }
    var readTimeout by remember { mutableIntStateOf(prefs.customAiReadTimeoutSec) }
    var testing by remember { mutableStateOf(false) }

    Spacer(Modifier.height(16.dp))
    IOSGroupedCard {
        IOSSettingsActionRow(
            title = "Test Connection",
            subtitle = "Sends a short test message, never your text, to check the address, key, model and headers",
            trailingText = if (testing) "Testing…" else null,
            onClick = {
                if (testing) return@IOSSettingsActionRow
                val baseUrl = prefs.customAiBaseUrl
                val model = prefs.customAiModel
                if (baseUrl.isBlank() || model.isBlank()) {
                    dialogs.alert(IOSAlertSpec(
                        title = "Test Connection",
                        message = "Set the server address and model first.",
                        confirmText = "OK"
                    ))
                    return@IOSSettingsActionRow
                }
                testing = true
                scope.launch {
                    val options = prefs.customAiRequestOptions()
                    val result = GeminiWritingToolsClient(context).testConnection(baseUrl, prefs.customAiKey, model, options)
                    testing = false
                    result.fold(
                        onSuccess = { res ->
                            val message = tr("The server answered (HTTP {0}). The address, authentication (when needed), model and response parsing work.")
                                .replace("{0}", res.httpStatus.toString())
                            dialogs.overlay {
                                AiTestResultDialog(passed = true, message = message, details = null) { dialogs.close() }
                            }
                        },
                        onFailure = { e ->
                            val details = AiDiagnostics.from(e, prefs.aiSensitiveValues() + options.sensitiveValues())
                                ?.format()?.takeIf { it.isNotBlank() }
                            dialogs.overlay {
                                AiTestResultDialog(passed = false, message = AiErrors.message(e), details = details) { dialogs.close() }
                            }
                        }
                    )
                }
            },
            showDivider = false
        )
    }
    IOSSectionHeader(title = "Advanced AI Service")
    IOSGroupedCard {
        IOSSettingsActionRow(
            title = "Custom Headers",
            subtitle = "Extra request headers, e.g. a provider session ID. Values are hidden and kept out of errors and backups",
            trailingText = if (headers.isEmpty()) "Not Set" else "${headers.size}",
            onClick = {
                dialogs.overlay {
                    CustomHeadersSheet(
                        initial = headers,
                        onDone = { updated ->
                            prefs.customAiHeaders = updated
                            headers = prefs.customAiHeaders
                            dialogs.close()
                        }
                    )
                }
            }
        )
        IOSSettingsActionRow(
            title = "Temperature",
            subtitle = "Leave empty to leave it out. The default is 0.3",
            trailingText = temperature.ifBlank { "Not Set" },
            onClick = {
                dialogs.alert(IOSAlertSpec(
                    title = "Temperature",
                    message = "A number from 0 to 2, or leave empty to leave it out. The default is 0.3.",
                    inputInitial = temperature, inputHint = "0.3",
                    confirmText = "Save", dismissText = "Cancel",
                    onConfirm = { v ->
                        val text = v.trim()
                        val num = text.toDoubleOrNull()
                        if (text.isNotEmpty() && (num == null || num < 0.0 || num > 2.0)) {
                            dialogs.alert(IOSAlertSpec(title = "Temperature", message = "Use a number from 0 to 2, or leave it empty.", confirmText = "OK"))
                        } else {
                            prefs.customAiTemperature = text
                            temperature = prefs.customAiTemperature
                        }
                    }
                ))
            }
        )
        IOSSettingsActionRow(
            title = "Maximum Output Tokens",
            subtitle = "Leave empty to leave it out",
            trailingText = maxTokens.ifBlank { "Not Set" },
            onClick = {
                dialogs.alert(IOSAlertSpec(
                    title = "Maximum Output Tokens",
                    message = "A whole number above 0, or leave it empty to leave it out.",
                    inputInitial = maxTokens, inputHint = "e.g. 1024",
                    confirmText = "Save", dismissText = "Cancel",
                    onConfirm = { v ->
                        val text = v.trim()
                        val num = text.toIntOrNull()
                        if (text.isNotEmpty() && (num == null || num <= 0)) {
                            dialogs.alert(IOSAlertSpec(title = "Maximum Output Tokens", message = "Use a whole number above 0, or leave it empty.", confirmText = "OK"))
                        } else {
                            prefs.customAiMaxTokens = text
                            maxTokens = prefs.customAiMaxTokens
                        }
                    }
                ))
            }
        )
        IOSSettingsActionRow(
            title = "Reasoning Effort",
            trailingText = when (reasoning) {
                "low" -> "Low"
                "medium" -> "Medium"
                "high" -> "High"
                else -> "Off"
            },
            onClick = {
                val opts = listOf("Off", "Low", "Medium", "High")
                val current = opts.indexOfFirst { it.equals(reasoning, ignoreCase = true) }.coerceAtLeast(0)
                dialogs.sheet(IOSActionSheetSpec(title = "Reasoning Effort", options = opts, selectedIndex = current) { which ->
                    val value = if (which == 0) "" else opts[which].lowercase()
                    prefs.customAiReasoningEffort = value
                    reasoning = prefs.customAiReasoningEffort
                })
            }
        )
        IOSSettingsActionRow(
            title = "Provider JSON Fields",
            subtitle = "Add fields your provider needs, as a JSON object",
            trailingText = if (extraJson.isBlank()) "Not Set" else "Configured",
            onClick = {
                dialogs.overlay {
                    AiExtraJsonDialog(
                        initial = extraJson,
                        onCancel = { dialogs.close() },
                        onSave = { value ->
                            prefs.customAiExtraJson = value
                            extraJson = prefs.customAiExtraJson
                            dialogs.close()
                        }
                    )
                }
            }
        )
        IOSSettingsActionRow(
            title = "Connect Timeout",
            trailingText = "$connectTimeout s",
            onClick = {
                dialogs.alert(IOSAlertSpec(
                    title = "Connect Timeout",
                    message = "Seconds to wait for the server to answer a new connection (1 to 300).",
                    inputInitial = connectTimeout.toString(), inputHint = "12",
                    confirmText = "Save", dismissText = "Cancel",
                    onConfirm = { v ->
                        val num = v.trim().toIntOrNull()
                        if (num == null || num !in 1..300) {
                            dialogs.alert(IOSAlertSpec(title = "Connect Timeout", message = "Use a number from 1 to 300 seconds.", confirmText = "OK"))
                        } else {
                            prefs.customAiConnectTimeoutSec = num
                            connectTimeout = prefs.customAiConnectTimeoutSec
                        }
                    }
                ))
            }
        )
        IOSSettingsActionRow(
            title = "Read Timeout",
            subtitle = "Useful for slow local models or long reasoning",
            trailingText = "$readTimeout s",
            onClick = {
                dialogs.alert(IOSAlertSpec(
                    title = "Read Timeout",
                    message = "Seconds to wait for the answer after connecting (1 to 300).",
                    inputInitial = readTimeout.toString(), inputHint = "60",
                    confirmText = "Save", dismissText = "Cancel",
                    onConfirm = { v ->
                        val num = v.trim().toIntOrNull()
                        if (num == null || num !in 1..300) {
                            dialogs.alert(IOSAlertSpec(title = "Read Timeout", message = "Use a number from 1 to 300 seconds.", confirmText = "OK"))
                        } else {
                            prefs.customAiReadTimeoutSec = num
                            readTimeout = prefs.customAiReadTimeoutSec
                        }
                    }
                ))
            },
            showDivider = false
        )
    }
}

/** One text box of these sheets. */
@Composable
private fun AiField(value: String, onChange: (String) -> Unit, hint: String, tag: String, secret: Boolean = false, code: Boolean = false) {
    val dark = isSystemInDarkTheme()
    BasicTextField(
        value = value, onValueChange = onChange, singleLine = !code,
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None,
            keyboardType = if (secret) KeyboardType.Password else KeyboardType.Ascii,
            platformImeOptions = PlatformImeOptions(org.iosclone.keyboard.service.IOSInputMethodService.AS_TYPED)),
        textStyle = TextStyle(color = iosText(dark), fontSize = if (code) 15.sp else 17.sp, fontFamily = if (code) FontFamily.Monospace else null),
        cursorBrush = SolidColor(glassAccent(dark)),
        modifier = Modifier.fillMaxWidth().then(if (code) Modifier.heightIn(min = 110.dp, max = 220.dp) else Modifier)
            .glassField().padding(horizontal = 14.dp, vertical = 13.dp).testTag(tag),
        decorationBox = { inner -> Box { if (value.isEmpty()) Text(tr(hint), fontSize = if (code) 15.sp else 17.sp, color = iosSecondary(dark).copy(alpha = 0.7f)); inner() } }
    )
}

@Composable
private fun AiProblem(text: String) =
    Text(tr(text), fontSize = 13.sp, color = Color(0xFFFF3B30), modifier = Modifier.padding(start = 8.dp, top = 8.dp))

/** The service's extra headers. Saved values are masked and never shown again. */
@Composable
fun CustomHeadersSheet(initial: List<AiHeader>, onDone: (List<AiHeader>) -> Unit) {
    val dark = isSystemInDarkTheme()
    var list by remember { mutableStateOf(initial) }
    // null: the list; -1: a new header; else the one being changed.
    var editing by remember { mutableStateOf<Int?>(if (initial.isEmpty()) -1 else null) }
    GlassSheet("Custom Headers", { onDone(list) }, tag = "ai_headers_sheet",
        subtitle = "Header values are hidden and never included in errors or backups.",
        actions = {
            if (editing == null) GlassIconButton(R.drawable.ic_set_plus, "Add Header", { editing = -1 })
            GlassCapsuleButton("Done", { onDone(list) }, prominent = true)
        }) {
        val at = editing
        if (at == null) {
            if (list.isEmpty()) Text(tr("No custom headers."), fontSize = 15.sp, color = iosSecondary(dark), modifier = Modifier.padding(8.dp))
            else Column(Modifier.fillMaxWidth().glassInset().heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                list.forEachIndexed { i, h ->
                    if (i > 0) GlassDivider()
                    Row(Modifier.fillMaxWidth().clickable { editing = i }.padding(start = 18.dp, end = 12.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(h.name, fontSize = 16.sp, color = iosText(dark))
                            Text("••••••••", fontSize = 13.sp, color = iosSecondary(dark))
                        }
                        GlassIconButton(R.drawable.ic_set_trash, "Delete", { list = list.filterIndexed { j, _ -> j != i } }, tone = GlassTone.RED)
                    }
                }
            }
        } else {
            var name by remember(at) { mutableStateOf(list.getOrNull(at)?.name.orEmpty()) }
            var value by remember(at) { mutableStateOf("") }
            var error by remember(at) { mutableStateOf<String?>(null) }
            AiField(name, { name = it; error = null }, "Header name", "header_name_field")
            Spacer(Modifier.height(8.dp))
            AiField(value, { value = it; error = null }, if (at >= 0) "Leave empty to keep the saved value" else "Header value", "header_value_field", secret = true)
            error?.let { AiProblem(it) }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassWideButton("Cancel", { if (list.isEmpty()) onDone(list) else editing = null }, Modifier.weight(1f))
                GlassWideButton("Save", {
                    val n = name.trim(); val v = value.trim()
                    when {
                        !AiHeader.isAllowedName(n) -> error = "Header names can use letters, numbers and dashes."
                        v.isEmpty() && at < 0 -> error = "Enter a header value."
                        v.any { it == '\r' || it == '\n' } -> error = "Header values must be one line."
                        else -> {
                            val header = AiHeader(n, v.ifEmpty { list[at].value })
                            // A name is only there once: the new value takes the old one's place.
                            list = list.filterIndexed { i, h -> i == at || !h.name.equals(n, ignoreCase = true) }
                                .let { rest -> if (at >= 0) rest.map { if (it === list[at]) header else it } else rest + header }
                            editing = null
                        }
                    }
                }, Modifier.weight(1f), GlassTone.PROMINENT)
            }
        }
    }
}

/** Extra JSON fields for the service, checked as you type. */
@Composable
fun AiExtraJsonDialog(initial: String, onCancel: () -> Unit, onSave: (String) -> Unit) {
    var value by remember { mutableStateOf(initial) }
    val trimmed = value.trim()
    val valid = trimmed.isEmpty() || try { JSONObject(trimmed); true } catch (_: Exception) { false }
    GlassSheet("Provider JSON Fields", onCancel, tag = "ai_extra_json_dialog", subtitle = "Use a JSON object, e.g. {\"seed\": 7}. Leave empty to remove it.") {
        AiField(value, { value = it }, "{ }", "ai_extra_json_field", code = true)
        if (!valid) AiProblem("That isn't a JSON object.")
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassWideButton("Cancel", onCancel, Modifier.weight(1f))
            GlassWideButton("Save", { onSave(if (trimmed.isEmpty()) "" else JSONObject(trimmed).toString()) }, Modifier.weight(1f), GlassTone.PROMINENT, enabled = valid)
        }
    }
}

/** How Test Connection went: one sentence, with details to look at or copy. */
@Composable
fun AiTestResultDialog(passed: Boolean, message: String, details: String?, onClose: () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    var expanded by remember { mutableStateOf(false) }
    GlassSheet(if (passed) "Connection Works" else "Connection Failed", onClose, tag = "ai_test_result", subtitle = message) {
        if (!details.isNullOrBlank()) {
            if (expanded) {
                SelectionContainer {
                    Text(details, fontSize = 13.sp, color = iosText(dark), fontFamily = FontFamily.Monospace, lineHeight = 19.sp,
                        modifier = Modifier.fillMaxWidth().glassInset().heightIn(max = 240.dp).verticalScroll(rememberScrollState()).padding(16.dp).testTag("ai_test_details"))
                }
                Spacer(Modifier.height(10.dp))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassWideButton(if (expanded) "Hide Details" else "Show Details", { expanded = !expanded }, Modifier.weight(1f))
                if (expanded) GlassWideButton("Copy Details", {
                    (context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)?.setPrimaryClip(ClipData.newPlainText("AI connection details", details))
                }, Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
        }
        GlassWideButton("Done", onClose, Modifier.fillMaxWidth(), GlassTone.PROMINENT)
    }
}
