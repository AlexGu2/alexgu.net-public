package com.alexgu.alexphotos

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Pick one of your albums, or type a name to make a new one, for the pictures that were selected. */
@Composable
fun AddToAlbumDialog(existing: List<String>, onChosen: (String) -> Unit, onCancel: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    val name = CustomAlbums.cleanName(typed)
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Add to Album") },
        text = {
            Column {
                Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                    existing.forEach { album ->
                        Text(
                            album,
                            color = ios.blue,
                            fontSize = 17.sp,
                            modifier = Modifier.fillMaxWidth().clickable { onChosen(album) }.padding(vertical = 10.dp),
                        )
                    }
                }
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it.take(MOST_NAME_LENGTH) },
                    label = { Text(if (existing.isEmpty()) "Name of a new album" else "Or a new album") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onChosen(name) }, enabled = name.isNotEmpty()) { Text("Create") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

private const val MOST_NAME_LENGTH = 40
