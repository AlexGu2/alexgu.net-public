package com.alexgu.alexphotos

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.ZoneId
import kotlin.math.roundToInt

/** Settings, opened from the gear on the Library: which server to use, logging in, and backing up everything not yet on the server. */
@Composable
fun SettingsScreen(
    viewModel: BackupViewModel,
    onClose: () -> Unit,
    onRequestAccess: () -> Unit,
    onBackUp: () -> Unit,
    onOpenRecentlyDeleted: () -> Unit,
    onFreeUp: (List<MediaItem>) -> Unit,
) {
    BackHandler(onBack = onClose)
    Column(
        Modifier
            .fillMaxSize()
            .background(ios.groupedBackground)
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.clickable(onClick = onClose).padding(top = 6.dp, end = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChevronLeftIcon(ios.blue, 24.dp)
            Text("Library", color = ios.blue, fontSize = 17.sp)
        }
        Text(
            "Settings",
            color = ios.label,
            fontSize = 34.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        SectionTitle("Server")
        Card { ServerSection(viewModel) }
        SectionTitle("Appearance")
        Card { AppearanceSection(viewModel) }
        SectionTitle("Back up")
        if (!viewModel.hasMediaAccess) {
            Card { AccessPrompt(onRequestAccess) }
        } else {
            Card { BackupPanel(viewModel, onBackUp) }
        }
        SectionTitle("Storage")
        Card { StorageSection(viewModel) }
        SectionTitle("Check backup and free up space")
        Card { CheckSection(viewModel, onFreeUp) }
        SectionTitle("Duplicates")
        Card { DuplicatesSection(viewModel, onFreeUp) }
        SectionTitle("Recently deleted")
        Card {
            Text(
                "Pictures you delete are kept for 30 days, on this phone and on your server. Look at them here, or bring them back.",
                color = ios.secondaryLabel,
                fontSize = 13.sp,
            )
            OutlinedButton(onClick = onOpenRecentlyDeleted) { Text("Open Recently Deleted") }
        }
        SectionTitle("Automatic backup")
        Card {
            SwitchRow(
                title = "Back up new photos automatically",
                detail = "New pictures and videos are backed up in the background a few minutes after you take them, " +
                    "even with the app closed. It follows the mobile data setting below. Anything not yet on the server " +
                    "is backed up too.",
                checked = viewModel.autoBackup,
                onChange = viewModel::changeAutoBackup,
            )
        }
        SectionTitle("Warnings")
        Card {
            SwitchRow(
                title = "Warn me about problems",
                detail = "A notification once a day if no backup has finished in a week, or if the server's disk is " +
                    "almost full. It also checks while the app is closed.",
                checked = viewModel.healthAlerts,
                onChange = viewModel::changeHealthAlerts,
            )
        }
        SectionTitle("Mobile data")
        Card { MobileDataSection(viewModel) }
        SectionTitle("Backup log")
        Card { BackupLogSection(viewModel) }
        SectionTitle("Private tunnel (advanced)")
        Card { PrivateTunnelSection(viewModel) }
        Text(
            "Your pictures are sent only to the server above, a computer you control.",
            color = ios.secondaryLabel,
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text.uppercase(),
        color = ios.secondaryLabel,
        fontSize = 13.sp,
        modifier = Modifier.padding(start = 16.dp, top = 8.dp),
    )
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(ios.card).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

@Composable
private fun ServerSection(viewModel: BackupViewModel) {
    var typed by remember { mutableStateOf(viewModel.serverAddress) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = typed,
            onValueChange = { typed = it },
            label = { Text("Address of the PC running the server") },
            placeholder = { Text("192.168.1.20") },
            singleLine = true,
            isError = viewModel.addressProblem != null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            modifier = Modifier.weight(1f),
        )
        Button(onClick = { viewModel.saveServerAddress(typed) }) { Text("Connect") }
    }
    val problem = viewModel.addressProblem
    val (statusText, statusColor) = when (val status = viewModel.serverStatus) {
        ServerStatus.NotSet -> "Type the address shown by the server, then tap Connect." to ios.secondaryLabel
        ServerStatus.Checking -> "Checking the server…" to ios.secondaryLabel
        ServerStatus.LoginNeeded -> "This server has a password. Log in below." to ios.secondaryLabel
        is ServerStatus.Connected -> "Connected. ${status.itemsOnServer} backed up on the server." to ios.green
        is ServerStatus.Failed -> status.message to ios.red
    }
    Text(text = problem ?: statusText, color = if (problem != null) ios.red else statusColor, fontSize = 14.sp)
    if (viewModel.serverStatus == ServerStatus.LoginNeeded) LoginRow(viewModel)
}

@Composable
private fun LoginRow(viewModel: BackupViewModel) {
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Server password") },
            singleLine = true,
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(
                    onClick = { showPassword = !showPassword },
                    modifier = Modifier.semantics { contentDescription = if (showPassword) "Hide password" else "Show password" },
                ) {
                    EyeIcon(ios.secondaryLabel, slashed = showPassword, size = 24.dp)
                }
            },
            isError = viewModel.loginProblem != null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            modifier = Modifier.weight(1f),
        )
        Button(onClick = { viewModel.logIn(password) }, enabled = password.isNotEmpty() && !viewModel.loggingIn) {
            Text(if (viewModel.loggingIn) "Logging in…" else "Log in")
        }
    }
    viewModel.loginProblem?.let { Text(it, color = ios.red, fontSize = 14.sp) }
}

@Composable
private fun AccessPrompt(onAllow: () -> Unit) {
    Text("To back up your photos and videos, Alex Photos needs permission to see them.", color = ios.label, fontSize = 15.sp)
    Button(onClick = onAllow) { Text("Allow access to photos and videos") }
}

@Composable
private fun MobileDataSection(viewModel: BackupViewModel) {
    Text(
        if (viewModel.onMobileData) "Right now: mobile data" else "Right now: Wi-Fi",
        color = ios.label,
        fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold,
    )
    SwitchRow(
        title = "Back up on mobile data",
        detail = "Off: backups pause until the phone is on Wi-Fi, so they do not use your data plan.",
        checked = viewModel.backUpOnMobileData,
        onChange = viewModel::allowBackUpOnMobileData,
    )
    SwitchRow(
        title = "Open server pictures on mobile data",
        detail = "On: pictures only on the server open as a small preview, with a button for full quality. Off: they wait for Wi-Fi. Connecting and logging in always work.",
        checked = viewModel.browseOnMobileData,
        onChange = viewModel::allowBrowseOnMobileData,
    )
}

/** What recent backups did and why any file failed, newest first; kept on the phone. */
@Composable
private fun BackupLogSection(viewModel: BackupViewModel) {
    var shown by remember { mutableStateOf(false) }
    Text(
        "A record of each backup: when it started, any file that failed and why, and how it ended.",
        color = ios.secondaryLabel,
        fontSize = 13.sp,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { shown = !shown }) { Text(if (shown) "Hide log" else "Show log") }
        OutlinedButton(onClick = viewModel::clearLog, enabled = viewModel.logLines.isNotEmpty()) { Text("Clear") }
    }
    if (shown) {
        if (viewModel.logLines.isEmpty()) {
            Text("Nothing recorded yet. The next backup will appear here.", color = ios.secondaryLabel, fontSize = 14.sp)
        }
        for (line in viewModel.logLines.take(SHOWN_LOG_LINES)) {
            Text(line, color = ios.label, fontSize = 12.sp)
        }
        if (viewModel.logLines.size > SHOWN_LOG_LINES) {
            Text("Showing the newest $SHOWN_LOG_LINES of ${viewModel.logLines.size} lines.", color = ios.secondaryLabel, fontSize = 12.sp)
        }
    }
}

private const val SHOWN_LOG_LINES = 40

/** An optional second address for the same server, inside a WireGuard tunnel; leave empty to keep it off. */
@Composable
private fun PrivateTunnelSection(viewModel: BackupViewModel) {
    var typed by remember { mutableStateOf(viewModel.privateAddress) }
    Text(
        "Optional. If you have set up a WireGuard tunnel to your server, put the server's address inside it here. " +
            "The app uses it only while it answers, and otherwise uses the address above.",
        color = ios.secondaryLabel,
        fontSize = 13.sp,
    )
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = typed,
            onValueChange = { typed = it },
            label = { Text("Private tunnel address") },
            placeholder = { Text("http://10.8.0.1:8080") },
            singleLine = true,
            isError = viewModel.privateAddressProblem != null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            modifier = Modifier.weight(1f),
        )
        Button(onClick = { viewModel.savePrivateAddress(typed) }) { Text("Save") }
    }
    val problem = viewModel.privateAddressProblem
    val (statusText, statusColor) = when {
        viewModel.privateAddress.isEmpty() -> "Off." to ios.secondaryLabel
        viewModel.activeAddress == viewModel.privateAddress -> "Using the private tunnel right now." to ios.green
        else -> "The tunnel isn't answering, so the regular address is used." to ios.secondaryLabel
    }
    Text(text = problem ?: statusText, color = if (problem != null) ios.red else statusColor, fontSize = 14.sp)
}

@Composable
private fun AppearanceSection(viewModel: BackupViewModel) {
    val look = viewModel.appearance
    Text("Changes apply right away.", color = ios.secondaryLabel, fontSize = 13.sp)
    Text("Theme", color = ios.label, fontSize = 16.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (mode in ThemeMode.entries) {
            ChoiceChip(mode.label, selected = look.mode == mode) { viewModel.changeAppearance(look.copy(mode = mode)) }
        }
    }
    Text("Accent color", color = ios.label, fontSize = 16.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (accent in AccentColor.entries) {
            val shown = if (look.mode == ThemeMode.Dark || (look.mode == ThemeMode.System && isSystemInDarkTheme())) accent.dark else accent.light
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(shown)
                    .border(if (look.accent == accent) 3.dp else 0.dp, ios.label, CircleShape)
                    .clickable { viewModel.changeAppearance(look.copy(accent = accent)) }
                    .semantics { contentDescription = "${accent.label} accent" + if (look.accent == accent) ", selected" else "" },
            )
        }
    }
    SliderRow("Text size", "${(look.textScale * 100).roundToInt()}%", look.textScale, Appearance.MIN_SCALE..Appearance.MAX_SCALE) {
        viewModel.changeAppearance(look.copy(textScale = it))
    }
    SliderRow("Button and bar size", "${(look.interfaceScale * 100).roundToInt()}%", look.interfaceScale, Appearance.MIN_SCALE..Appearance.MAX_SCALE) {
        viewModel.changeAppearance(look.copy(interfaceScale = it))
    }
    SliderRow(
        "Pictures across the grid",
        "${look.gridColumns}",
        look.gridColumns.toFloat(),
        Appearance.MIN_COLUMNS.toFloat()..Appearance.MAX_COLUMNS.toFloat(),
        steps = Appearance.MAX_COLUMNS - Appearance.MIN_COLUMNS - 1,
    ) { viewModel.changeAppearance(look.copy(gridColumns = it.roundToInt())) }
    SliderRow(
        "Space between pictures",
        "${look.tileGapDp} dp",
        look.tileGapDp.toFloat(),
        0f..Appearance.MAX_TILE_GAP_DP.toFloat(),
        steps = Appearance.MAX_TILE_GAP_DP - 1,
    ) { viewModel.changeAppearance(look.copy(tileGapDp = it.roundToInt())) }
    OutlinedButton(onClick = { viewModel.changeAppearance(Appearance()) }, enabled = look != Appearance()) { Text("Reset to normal") }
}

@Composable
private fun DuplicatesSection(viewModel: BackupViewModel, onTrash: (List<MediaItem>) -> Unit) {
    val state = viewModel.duplicateState
    var confirming by remember { mutableStateOf(false) }
    when (state) {
        is DuplicateState.Idle -> {
            Text(
                "Finds pictures on this phone that are exact copies of each other, even with different names. " +
                    "Nothing is removed until you say so, and the oldest copy of each is always kept.",
                color = ios.secondaryLabel,
                fontSize = 13.sp,
            )
            Button(onClick = viewModel::findDuplicates, enabled = viewModel.hasMediaAccess) { Text("Find duplicates") }
        }
        is DuplicateState.Running -> {
            Text(
                if (state.total == 0) "Looking…" else "Comparing ${state.done} of ${state.total} files…",
                color = ios.label,
                fontSize = 16.sp,
            )
            LinearProgressIndicator(
                progress = { if (state.total == 0) 0f else state.done / state.total.toFloat() },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(onClick = viewModel::stopFindingDuplicates) { Text("Stop") }
        }
        is DuplicateState.Finished -> {
            val extras = state.groups.flatMap { it.extras }
            if (extras.isEmpty()) {
                Text("No duplicates found.", color = ios.label, fontSize = 16.sp)
            } else {
                Text(
                    "${extras.size} extra ${if (extras.size == 1) "copy" else "copies"} in ${state.groups.size} " +
                        "${if (state.groups.size == 1) "group" else "groups"} (${formatBytes(extras.sumOf { it.size })}).",
                    color = ios.label,
                    fontSize = 16.sp,
                )
                state.groups.take(MOST_GROUPS_LISTED).forEach { group ->
                    Text(
                        "Keeps ${group.keep.name}; removes ${group.extras.joinToString { it.name }}",
                        color = ios.secondaryLabel,
                        fontSize = 13.sp,
                    )
                }
                if (state.groups.size > MOST_GROUPS_LISTED) {
                    Text("…and ${state.groups.size - MOST_GROUPS_LISTED} more groups.", color = ios.secondaryLabel, fontSize = 13.sp)
                }
                Button(onClick = { confirming = true }) { Text("Move ${extras.size} to the trash") }
            }
            OutlinedButton(onClick = viewModel::findDuplicates) { Text("Search again") }
            if (confirming) {
                AlertDialog(
                    onDismissRequest = { confirming = false },
                    title = { Text("Remove the extra copies?") },
                    text = {
                        Text(
                            "${extras.size} pictures (${formatBytes(extras.sumOf { it.size })}) move to the phone's trash for 30 days. " +
                                "One copy of each stays.",
                        )
                    },
                    confirmButton = { TextButton(onClick = { confirming = false; onTrash(extras) }) { Text("Remove") } },
                    dismissButton = { TextButton(onClick = { confirming = false }) { Text("Cancel") } },
                )
            }
        }
    }
}

private const val MOST_GROUPS_LISTED = 5

@Composable
private fun StorageSection(viewModel: BackupViewModel) {
    LaunchedEffect(viewModel.serverStatus) { viewModel.loadStats() }
    val onPhone = viewModel.items
    val backedUp = onPhone.filter { it.id in viewModel.backedUpIds }
    val notBackedUp = onPhone.size - backedUp.size
    val stats = viewModel.serverStats
    StorageLine(
        "On this phone",
        "${pictures(onPhone.size)} (${formatBytes(onPhone.sumOf { it.size })}): ${backedUp.size} backed up, $notBackedUp not yet",
    )
    StorageLine(
        "On the server",
        if (stats == null) "Not connected" else "${pictures(stats.items)} (${formatBytes(stats.backedUpBytes)})",
    )
    if (stats != null) {
        StorageLine("Room left on the server's disk", "${formatBytes(stats.diskFreeBytes)} free of ${formatBytes(stats.diskTotalBytes)}")
    }
    if (stats != null) StorageLine("Second copy of the pictures", describeSecondCopy(stats.secondCopy, ZoneId.systemDefault()))
    StorageLine("Last backup finished", BackupLog.lastBackupEnd(viewModel.logLines) ?: "No backup yet")
}

private fun pictures(count: Int) = if (count == 1) "1 picture" else "$count pictures"

@Composable
private fun StorageLine(title: String, value: String) {
    Column {
        Text(title, color = ios.secondaryLabel, fontSize = 13.sp)
        Text(value, color = ios.label, fontSize = 16.sp)
    }
}

@Composable
private fun CheckSection(viewModel: BackupViewModel, onFreeUp: (List<MediaItem>) -> Unit) {
    val state = viewModel.checkState
    val ready = viewModel.hasMediaAccess && viewModel.serverStatus is ServerStatus.Connected
    var confirming by remember { mutableStateOf(false) }
    when (state) {
        is CheckState.Idle -> {
            Text(
                "Compares every picture on this phone with the server's copy, byte for byte. Nothing is changed. " +
                    "Afterwards you can free up space by removing the phone copies that were verified.",
                color = ios.secondaryLabel,
                fontSize = 13.sp,
            )
            Button(onClick = viewModel::startCheck, enabled = ready) { Text("Check my backup") }
            if (!ready) Text("Connect to the server first.", color = ios.secondaryLabel, fontSize = 13.sp)
        }
        is CheckState.Running -> {
            Text("Checking ${state.done} of ${state.total}…", color = ios.label, fontSize = 16.sp)
            LinearProgressIndicator(
                progress = { if (state.total == 0) 0f else state.done / state.total.toFloat() },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(onClick = viewModel::stopCheck) { Text("Stop") }
        }
        is CheckState.Finished -> {
            val problems = state.notOnServer + state.different + state.unreadable
            Text(
                if (problems == 0) "All ${state.verified.size} pictures are safely on the server." else "${state.verified.size} verified.",
                color = ios.label,
                fontSize = 16.sp,
            )
            if (state.notOnServer > 0) Text("${state.notOnServer} ${if (state.notOnServer == 1) "is" else "are"} not on the server yet. Back ${if (state.notOnServer == 1) "it" else "them"} up first.", color = ios.red, fontSize = 14.sp)
            if (state.different > 0) Text("${state.different} ${if (state.different == 1) "differs" else "differ"} from the server's copy and ${if (state.different == 1) "is" else "are"} kept on the phone.", color = ios.red, fontSize = 14.sp)
            if (state.unreadable > 0) Text("${state.unreadable} could not be read on this phone and ${if (state.unreadable == 1) "was" else "were"} skipped.", color = ios.red, fontSize = 14.sp)
            if (state.verified.isNotEmpty()) {
                val batch = BackupCheck.freeUpBatch(state.verified)
                Text(
                    "${state.verified.size} pictures (${formatBytes(state.verified.sumOf { it.size })}) can be removed from this phone. " +
                        "They go to the phone's trash for 30 days first.",
                    color = ios.secondaryLabel,
                    fontSize = 13.sp,
                )
                Button(onClick = { confirming = true }) { Text("Free up space") }
                if (batch.size < state.verified.size) {
                    Text("Up to ${batch.size} at a time; run it again for the rest.", color = ios.secondaryLabel, fontSize = 13.sp)
                }
            }
            OutlinedButton(onClick = viewModel::startCheck, enabled = ready) { Text("Check again") }
            if (confirming) {
                val batch = BackupCheck.freeUpBatch(state.verified)
                AlertDialog(
                    onDismissRequest = { confirming = false },
                    title = { Text("Remove from this phone?") },
                    text = {
                        Text(
                            "${batch.size} pictures (${formatBytes(batch.sumOf { it.size })}) will move to the phone's trash. " +
                                "The server keeps its copy of each.",
                        )
                    },
                    confirmButton = { TextButton(onClick = { confirming = false; onFreeUp(batch) }) { Text("Remove") } },
                    dismissButton = { TextButton(onClick = { confirming = false }) { Text("Cancel") } },
                )
            }
        }
        is CheckState.Failed -> {
            Text(state.message, color = ios.red, fontSize = 14.sp)
            Button(onClick = viewModel::startCheck, enabled = ready) { Text("Try again") }
        }
    }
}

@Composable
private fun ChoiceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label,
        color = if (selected) ios.background else ios.label,
        fontSize = 15.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) ios.blue else ios.groupedBackground)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun SliderRow(
    title: String,
    value: String,
    current: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onChange: (Float) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(title, color = ios.label, fontSize = 16.sp)
        Text(value, color = ios.secondaryLabel, fontSize = 16.sp)
    }
    Slider(value = current, onValueChange = onChange, valueRange = range, steps = steps)
}

@Composable
private fun SwitchRow(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, color = ios.label, fontSize = 16.sp)
            Text(detail, color = ios.secondaryLabel, fontSize = 13.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun StopButton(viewModel: BackupViewModel) {
    OutlinedButton(onClick = viewModel::stopBackup, enabled = !viewModel.stopping) {
        Text(if (viewModel.stopping) "Stopping…" else "Stop")
    }
}

@Composable
private fun BackupPanel(viewModel: BackupViewModel, onBackUp: () -> Unit) {
    when (val upload = viewModel.uploadState) {
        is UploadState.Running -> {
            if (upload.total == 0) {
                Text("Getting ready…", color = ios.label)
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = ios.blue)
            } else {
                Text("Backing up ${upload.done + 1} of ${upload.total}: ${upload.currentName}", color = ios.label)
                LinearProgressIndicator(
                    progress = { BackupNotifications.permille(upload.bytesDone, upload.bytesTotal) / 1000f },
                    modifier = Modifier.fillMaxWidth(),
                    color = ios.blue,
                )
                Text(
                    "${formatBytes(upload.bytesDone)} of ${formatBytes(upload.bytesTotal)}. You can leave the app; it keeps going.",
                    color = ios.secondaryLabel,
                    fontSize = 14.sp,
                )
            }
            StopButton(viewModel)
        }
        is UploadState.Waiting -> {
            Text("${upload.reason} ${upload.done} of ${upload.total} done. It will carry on by itself.", color = ios.label)
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = ios.blue)
            StopButton(viewModel)
        }
        is UploadState.PreparingPreviews -> {
            Text("Preparing previews… ${upload.done} of ${upload.total}", color = ios.label)
            LinearProgressIndicator(
                progress = { if (upload.total == 0) 0f else upload.done / upload.total.toFloat() },
                modifier = Modifier.fillMaxWidth(),
                color = ios.blue,
            )
            StopButton(viewModel)
        }
        is UploadState.Finished -> {
            Text(upload.summary.text(), color = ios.label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            upload.problem?.let { Text(it, color = ios.red, fontSize = 14.sp) }
            OutlinedButton(onClick = viewModel::dismissResult) { Text("OK") }
        }
        UploadState.Idle -> {
            val remaining = viewModel.notBackedUpCount
            val connected = viewModel.serverStatus is ServerStatus.Connected
            Text(
                when {
                    viewModel.items.isEmpty() -> "No photos or videos found on this phone."
                    remaining == 0 && connected -> "Everything on this phone is backed up."
                    else -> "$remaining not backed up yet. In the Library, tap Select to choose some, or back up everything."
                },
                color = ios.label,
                fontSize = 15.sp,
            )
            Button(onClick = onBackUp, enabled = connected && remaining > 0) { Text("Back up all ($remaining)") }
            if (!connected && viewModel.items.isNotEmpty()) Text("Connect to the server above first.", color = ios.red, fontSize = 14.sp)
            if (viewModel.backupMustWaitForWifi) Text(WAIT_FOR_WIFI_BACKUP_MESSAGE, color = ios.red, fontSize = 14.sp)
        }
    }
}
