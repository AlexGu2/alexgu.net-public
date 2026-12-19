package com.alexgu.alexfocus

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Switch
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The choices made before starting: which apps stay usable, and strict mode. They are only shown while Focus mode is
 * off, so they cannot be loosened during a session.
 */
@Composable
fun RulesCard(resumeCount: Int, strict: Boolean, onStrictChange: (Boolean) -> Unit) {
    val context = LocalContext.current
    val rules = context.focusApp.rules
    var allowed by remember { mutableStateOf(rules.allowedApps) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val strictGranted = remember(resumeCount) { Permissions.strictModeGranted(context) }
    SectionCard("While you focus") {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Allowed apps", color = colors.label, fontSize = 16.sp)
                Secondary(
                    when (allowed.size) {
                        0 -> "Only the phone. Everything else is covered."
                        1 -> "The phone and 1 app you chose."
                        else -> "The phone and ${allowed.size} apps you chose."
                    },
                )
            }
            QuietButton("Choose", onClick = { choosing = true })
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Strict mode", color = colors.label, fontSize = 16.sp)
                Secondary(
                    "Blocks Settings and notifications. Ending a timer early uses one of your emergency unlocks " +
                        "(${rules.unlocksLeft} left).",
                )
            }
            Switch(checked = strict, onCheckedChange = onStrictChange)
        }
        if (strict && !strictGranted) {
            PermissionRow(
                "Accessibility",
                "Turn on \"Alex Dashboard strict mode\", under Installed apps.",
                granted = false,
            ) {
                context.startActivity(Permissions.strictModeSettings().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
    if (choosing) {
        AllowedAppsDialog(
            chosen = allowed,
            onChange = {
                allowed = it
                rules.allowedApps = it
            },
            onDone = { choosing = false },
        )
    }
}

@Composable
private fun AllowedAppsDialog(chosen: Set<String>, onChange: (Set<String>) -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val apps = remember { AllowedApps.choices(context) }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Allowed during Focus") },
        text = {
            if (apps.isEmpty()) {
                Text("No apps were found on this phone.")
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(apps, key = { it.packageName }) { app ->
                        val checked = app.packageName in chosen
                        val toggle = { onChange(if (checked) chosen - app.packageName else chosen + app.packageName) }
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = toggle),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = checked, onCheckedChange = { toggle() })
                            Text(app.name, color = colors.label, fontSize = 16.sp)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text("Done", color = colors.blue) } },
    )
}
