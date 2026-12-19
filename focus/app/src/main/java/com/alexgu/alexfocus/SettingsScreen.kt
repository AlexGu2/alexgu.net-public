package com.alexgu.alexfocus

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(resumeCount: Int, onLoggedInChanged: () -> Unit) {
    val context = LocalContext.current
    val app = context.focusApp
    val scope = rememberCoroutineScope()
    var address by rememberSaveable { mutableStateOf(app.settings.serverAddress) }
    var password by rememberSaveable { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var loggedIn by remember { mutableStateOf(app.settings.isLoggedIn) }
    var pending by remember(resumeCount, busy) { mutableIntStateOf(app.sessions.pending().size) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SectionCard("Server") {
            if (loggedIn) {
                Secondary("Logged in to ${app.settings.serverAddress.removePrefix("https://")}.")
                QuietButton("Log out", onClick = {
                    app.settings.token = null
                    loggedIn = false
                    message = ""
                    onLoggedInChanged()
                }, modifier = Modifier.fillMaxWidth())
            } else {
                Secondary("Alex Dashboard sends your focus time to your server so it shows on the dashboard.")
                TextInput(address, { address = it }, "Server address", keyboardType = KeyboardType.Uri)
                TextInput(
                    password,
                    { password = it },
                    "Password",
                    keyboardType = KeyboardType.Password,
                    visualTransformation = PasswordVisualTransformation(),
                )
                FilledButton("Log in", enabled = !busy && password.isNotEmpty(), modifier = Modifier.fillMaxWidth(), onClick = {
                    val normalized = Address.normalize(address)
                    if (normalized == null) {
                        message = "Use an address that starts with https://, like dashboard.alexgu.net."
                        return@FilledButton
                    }
                    busy = true
                    message = ""
                    scope.launch {
                        try {
                            val token = withContext(Dispatchers.IO) { ServerClient(normalized, null).login(password, app.settings.deviceName) }
                            app.settings.serverAddress = normalized
                            app.settings.token = token
                            password = ""
                            loggedIn = true
                            SyncWorker.enqueue(context)
                            onLoggedInChanged()
                        } catch (problem: Exception) {
                            message = ServerClient.describe(problem)
                        } finally {
                            busy = false
                        }
                    }
                })
            }
            ErrorLine(message)
        }
        SectionCard("Focus sessions") {
            val total = app.sessions.all().size
            Secondary(
                when {
                    total == 0 -> "No focus sessions yet."
                    pending == 0 -> "$total saved on this phone. All of them are on the server."
                    else -> "$total saved on this phone. $pending waiting to be sent to the server."
                },
            )
            if (pending > 0 && loggedIn) {
                QuietButton("Send now", modifier = Modifier.fillMaxWidth(), onClick = {
                    busy = true
                    scope.launch {
                        val result = withContext(Dispatchers.IO) { SessionSync.sendPending(app.sessions, app.settings.client()) }
                        message = result.problem?.let { ServerClient.describe(it) }.orEmpty()
                        busy = false
                    }
                })
            }
        }
        SectionCard("Permissions") {
            val usage = remember(resumeCount) { Permissions.usageAccessGranted(context) }
            val overlay = remember(resumeCount) { Permissions.overlayGranted(context) }
            val notifications = remember(resumeCount) { Permissions.notificationsGranted(context) }
            PermissionRow("Usage access", "So it can see which app is open.", usage) {
                context.startActivity(Permissions.usageAccessSettings(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PermissionRow("Display over other apps", "So it can cover them.", overlay) {
                context.startActivity(Permissions.overlaySettings(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PermissionRow("Notifications", "So the timer shows while you focus.", notifications) {
                (context as? MainActivity)?.askForNotifications()
            }
        }
    }
}
