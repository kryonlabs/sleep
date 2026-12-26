package xyz.waozi.sleep

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import java.net.URI
import kotlinx.coroutines.launch

@Composable
fun AutomationSettings() {
    CardBox {
        Text("Automation", style = MaterialTheme.typography.titleLarge)
        Text("Choose which events to share with each destination. Event names and times can reveal your sleep routine. No notes, recordings or alarm labels are included.",
            style = MaterialTheme.typography.bodySmall)
        for (channel in AutomationChannel.entries) key(channel) {
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            AutomationDestination(channel)
        }
    }
}

@Composable
private fun AutomationDestination(channel: AutomationChannel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val webhook = channel == AutomationChannel.WEBHOOK
    val results by Automation.results.collectAsState()
    var rule by remember { mutableStateOf(Automation.read(context, channel)) }
    var open by rememberSaveable { mutableStateOf(false) }
    // URLs can contain bearer tokens. Keep drafts out of saved instance state.
    var draft by remember { mutableStateOf(rule.target) }
    var reveal by remember { mutableStateOf(false) }
    var confirmTest by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    val target = draft.trim()
    val valid = channel.accepts(target)
    val changed = target != rule.target
    val saved = rule.target.isNotEmpty()
    val destination = if (webhook && saved) URI(rule.target).host else rule.target
    fun save(value: AutomationRule) {
        Automation.save(context, value)
        rule = value
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(channel.label, style = MaterialTheme.typography.titleMedium)
            Text(if (rule.enabled) "${rule.events.size} events enabled" else "Off", style = MaterialTheme.typography.bodySmall)
        }
        TextButton({ open = !open; reveal = false }) { Text(if (open) "Close" else "Configure") }
    }
    if (open) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(if (webhook) "HTTPS POST with JSON fields event and timestamp (Unix milliseconds). The server also sees your IP address. Redirects are refused."
            else "Only the specified app receives the broadcast action xyz.waozi.sleep.EVENT with extras event (String) and timestamp (Long, Unix milliseconds).",
            style = MaterialTheme.typography.bodySmall)
        if (saved) Text("Saved destination · $destination")
        OutlinedTextField(draft, { draft = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(if (webhook) "HTTPS URL" else "Target package") },
            keyboardOptions = KeyboardOptions(keyboardType = if (webhook) KeyboardType.Password else KeyboardType.Ascii),
            visualTransformation = if (webhook && !reveal) PasswordVisualTransformation() else VisualTransformation.None,
            isError = target.isNotEmpty() && !valid,
            trailingIcon = if (webhook) {{ TextButton({ reveal = !reveal }) { Text(if (reveal) "Hide" else "Show") } }} else null)
        if (target.isNotEmpty() && !valid) Text(if (webhook) "Use an HTTPS address without embedded credentials or a fragment."
            else "Enter the app’s full package name.", color = MaterialTheme.colorScheme.error)
        if (changed && saved) Text("The saved destination stays in effect until you save. Changing it turns off delivery and clears all event selections.")
        Row {
            Button({
                save(rule.replaceTarget(target))
                draft = target
                reveal = false
            }, enabled = valid && changed && !testing) { Text("Save") }
            if (saved) TextButton({
                save(rule.replaceTarget(""))
                draft = ""
                reveal = false
            }) { Text("Forget destination") }
        }
        if (saved) {
            AutomationSwitch("Send selected events", rule.enabled, rule.enabled || (rule.events.isNotEmpty() && !changed)) {
                save(rule.copy(enabled = it))
            }
            if (rule.events.isEmpty()) Text("Select events below, then turn on delivery.")
            OutlinedButton({ confirmTest = true }, enabled = !testing && !changed) { Text("Test ${channel.label}") }
            results[channel]?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            for (event in AutomationEvent.entries) {
                AutomationSwitch(event.label, event in rule.events, !changed) { save(rule.select(event, it)) }
            }
        }
    }
    if (confirmTest) AlertDialog(onDismissRequest = { confirmTest = false },
        title = { Text("Send one test to $destination?") },
        text = { Text("Sends TEST and the current time even when automatic delivery is off. The receiving app or server may run actions.") },
        dismissButton = { TextButton({ confirmTest = false }) { Text("Cancel") } },
        confirmButton = { TextButton({
            confirmTest = false
            testing = true
            val selected = rule
            scope.launch {
                try { Automation.test(context, selected) } finally { testing = false }
            }
        }) { Text("Send test") } })
}

@Composable
private fun AutomationSwitch(label: String, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, change, Modifier.semantics { contentDescription = label }, enabled = enabled)
    }
}
