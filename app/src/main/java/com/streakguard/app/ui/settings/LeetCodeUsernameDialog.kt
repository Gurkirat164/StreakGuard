package com.streakguard.app.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.streakguard.app.ui.components.ApplyDialogMotion
import com.streakguard.app.ui.components.DialogAction
import com.streakguard.app.ui.components.statusContentMotion

@Composable
internal fun LeetCodeUsernameDialog(
    username: String,
    enabled: Boolean,
    saving: Boolean,
    error: String?,
    onEdit: () -> Unit,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var handle by rememberSaveable { mutableStateOf(username) }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = {
            ApplyDialogMotion()
            Text("LeetCode username")
        },
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Use your public handle. No password or cookies are needed.")
            Column {
                OutlinedTextField(handle, { handle = it; onEdit() }, label = { Text("Username") },
                    prefix = { Text("@") }, singleLine = true, enabled = !saving, isError = error != null)
                AnimatedContent(error, transitionSpec = { statusContentMotion() }, label = "Username validation") { message ->
                    message?.let {
                        Text(it, color = androidx.compose.material3.MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 12.dp))
                    }
                }
            }
        } },
        confirmButton = { DialogAction(
            label = if (saving) "Checking…" else "Save",
            enabled = enabled && !saving && handle.trim().removePrefix("@").isNotBlank() && !handle.trim().any { it.isWhitespace() },
            onClick = { onSave(handle) },
        ) },
        dismissButton = { DialogAction("Cancel", onClick = onDismiss, enabled = !saving) },
    )
}
