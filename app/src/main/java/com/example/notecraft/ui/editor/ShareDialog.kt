package com.example.notecraft.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.data.remote.NoteShare

/** Hộp thoại chia sẻ của chủ ghi chú: mời theo email, đổi quyền xem/sửa, thu hồi. */
@Composable
internal fun ShareDialog(
    state: ShareUiState,
    onInvite: (email: String, edit: Boolean) -> Unit,
    onChangeRole: (NoteShare, edit: Boolean) -> Unit,
    onRemove: (NoteShare) -> Unit,
    onDismiss: () -> Unit,
) {
    var email by rememberSaveable { mutableStateOf("") }
    var edit by rememberSaveable { mutableStateOf(false) }
    val submit = {
        if (email.isNotBlank() && !state.busy) {
            onInvite(email.trim(), edit)
            email = ""
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Chia sẻ ghi chú") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Người nhận cần đăng nhập NoteCraft bằng email này ít nhất một lần. " +
                        "Thư mục, ghim và lịch nhắc của mỗi người là riêng.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.padding(top = 12.dp))
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Email người nhận") },
                    singleLine = true,
                    enabled = !state.busy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { submit() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(selected = !edit, onClick = { edit = false }, label = { Text("Chỉ xem") })
                    FilterChip(selected = edit, onClick = { edit = true }, label = { Text("Được sửa") })
                    Spacer(Modifier.weight(1f))
                    FilledTonalButton(onClick = submit, enabled = email.isNotBlank() && !state.busy) { Text("Mời") }
                }
                state.error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 8.dp))
                }

                HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Đang chia sẻ với", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    if (state.busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                }
                val shares = state.shares
                when {
                    shares == null -> Text("Đang tải…", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                    shares.isEmpty() -> Text("Chưa chia sẻ với ai.", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                    else -> shares.forEach { share ->
                        ShareRow(share, enabled = !state.busy, onChangeRole = { onChangeRole(share, it) }, onRemove = { onRemove(share) })
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Xong") } },
    )
}

@Composable
private fun ShareRow(share: NoteShare, enabled: Boolean, onChangeRole: (edit: Boolean) -> Unit, onRemove: () -> Unit) {
    val canEdit = share.role == NoteEntity.ACCESS_EDIT
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(share.displayName ?: share.email.orEmpty(), style = MaterialTheme.typography.bodyMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (share.displayName != null && share.email != null) {
                Text(share.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(4.dp))
        TextButton(onClick = { onChangeRole(!canEdit) }, enabled = enabled && share.email != null) {
            Text(if (canEdit) "Được sửa" else "Chỉ xem")
        }
        IconButton(onClick = onRemove, enabled = enabled) {
            Icon(Icons.Filled.Close, contentDescription = "Thu hồi quyền của ${share.displayName ?: share.email}")
        }
    }
}
