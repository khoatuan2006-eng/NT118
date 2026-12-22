package com.example.notecraft.ui.spaces

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.notecraft.data.FolderRepository
import com.example.notecraft.data.local.SpaceFolderLinkEntity
import com.example.notecraft.ui.appContainer
import com.example.notecraft.ui.components.NcIcons
import com.example.notecraft.ui.notes.FolderIcon
import com.example.notecraft.ui.notes.folderError
import com.example.notecraft.ui.theme.Spacing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private enum class FolderLinkChoice { CREATE, EXISTING, NONE }

/**
 * Hộp thoại liên kết thư mục cá nhân với phòng học.
 * Không tự động ghép theo tên khi trùng: nếu đã có thư mục trùng tên, chuyển sẵn sang chế độ chọn để người dùng xác nhận.
 */
@Composable
internal fun SpaceFolderLinkDialog(
    spaceId: String,
    spaceName: String,
    memberCount: Int,
    currentFolderId: String?,
    isAfterJoin: Boolean,
    onDismiss: () -> Unit,
    onSaved: (folderId: String?) -> Unit,
) {
    val container = appContainer()
    val repo = container.spaces
    val uid = repo.currentUid
    val folders by remember(uid) { container.folders.observe(uid) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()

    val suggestedName = remember(spaceName) { FolderRepository.clean(spaceName) }
    val matchingExisting = remember(folders, suggestedName) {
        folders.firstOrNull { it.name.equals(suggestedName, ignoreCase = true) }
    }

    var choice by remember(currentFolderId, folders.isEmpty(), matchingExisting?.id) {
        mutableStateOf(
            when {
                currentFolderId != null && folders.any { it.id == currentFolderId } -> FolderLinkChoice.EXISTING
                matchingExisting != null -> FolderLinkChoice.EXISTING
                else -> FolderLinkChoice.CREATE
            },
        )
    }
    var newName by remember(suggestedName) { mutableStateOf(suggestedName) }
    var pickedFolderId by remember(currentFolderId, folders) {
        mutableStateOf(
            currentFolderId?.takeIf { id -> folders.any { it.id == id } }
                ?: matchingExisting?.id
                ?: folders.firstOrNull()?.id,
        )
    }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val cleanNewName = FolderRepository.clean(newName)
    val duplicateNewName = folders.any { it.name.equals(cleanNewName, ignoreCase = true) }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text("Liên kết thư mục cá nhân") },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        rememberVectorPainter(NcIcons.People),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        spaceName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    "Mỗi thành viên tự chọn thư mục riêng. Liên kết không tự chia sẻ nội dung thư mục; các ghi chú cũ giữ nguyên vị trí.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                // 1. Tạo thư mục mới
                OutlinedCard(
                    onClick = { if (!saving) { choice = FolderLinkChoice.CREATE; error = null } },
                    border = BorderStroke(
                        if (choice == FolderLinkChoice.CREATE) 1.5.dp else 1.dp,
                        if (choice == FolderLinkChoice.CREATE) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = choice == FolderLinkChoice.CREATE, onClick = null)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "Tạo thư mục mới",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        if (choice == FolderLinkChoice.CREATE) {
                            OutlinedTextField(
                                value = newName,
                                onValueChange = { newName = it.take(FolderRepository.MAX_NAME); error = null },
                                label = { Text("Tên thư mục") },
                                singleLine = true,
                                enabled = !saving,
                                isError = duplicateNewName,
                                supportingText = if (duplicateNewName) {
                                    { Text("Đã có thư mục cùng tên — hãy chọn ở mục bên dưới hoặc đặt tên khác.") }
                                } else null,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                // 2. Chọn thư mục có sẵn
                if (folders.isNotEmpty()) {
                    OutlinedCard(
                        onClick = {
                            if (!saving) {
                                choice = FolderLinkChoice.EXISTING
                                if (pickedFolderId == null) pickedFolderId = folders.first().id
                                error = null
                            }
                        },
                        border = BorderStroke(
                            if (choice == FolderLinkChoice.EXISTING) 1.5.dp else 1.dp,
                            if (choice == FolderLinkChoice.EXISTING) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = choice == FolderLinkChoice.EXISTING, onClick = null)
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "Chọn thư mục có sẵn",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                            if (choice == FolderLinkChoice.EXISTING) {
                                HorizontalDivider(
                                    Modifier.padding(vertical = 4.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant,
                                )
                                folders.forEach { folder ->
                                    val selected = pickedFolderId == folder.id
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clickable(enabled = !saving) {
                                                pickedFolderId = folder.id
                                                error = null
                                            }
                                            .padding(vertical = 6.dp, horizontal = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        RadioButton(selected = selected, onClick = null)
                                        Spacer(Modifier.width(8.dp))
                                        FolderIcon(folder.color, Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            folder.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            "${folder.count}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. Để sau / Bỏ liên kết
                OutlinedCard(
                    onClick = { if (!saving) { choice = FolderLinkChoice.NONE; error = null } },
                    border = BorderStroke(
                        if (choice == FolderLinkChoice.NONE) 1.5.dp else 1.dp,
                        if (choice == FolderLinkChoice.NONE) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = choice == FolderLinkChoice.NONE, onClick = null)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (isAfterJoin || currentFolderId == null) "Để sau" else "Bỏ liên kết thư mục",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }

                if (error != null) {
                    Text(
                        error!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        dismissButton = {
            if (!isAfterJoin) {
                TextButton(enabled = !saving, onClick = onDismiss) { Text("Hủy") }
            }
        },
        confirmButton = {
            val canConfirm = !saving && when (choice) {
                FolderLinkChoice.CREATE -> cleanNewName.isNotEmpty() && !duplicateNewName
                FolderLinkChoice.EXISTING -> pickedFolderId != null
                FolderLinkChoice.NONE -> true
            }
            Button(
                enabled = canConfirm,
                onClick = {
                    if (choice == FolderLinkChoice.NONE && (isAfterJoin || currentFolderId == null)) {
                        onSaved(null)
                        return@Button
                    }
                    scope.launch {
                        saving = true
                        error = null
                        try {
                            val targetFolderId: String? = when (choice) {
                                FolderLinkChoice.CREATE -> {
                                    val color = FolderRepository.defaultColor(cleanNewName)
                                    val created = container.folders.create(cleanNewName, color)
                                    if (created !is FolderRepository.Result.Ok) {
                                        error = folderError(created)
                                        return@launch
                                    }
                                    created.id
                                }
                                FolderLinkChoice.EXISTING -> pickedFolderId
                                FolderLinkChoice.NONE -> null
                            }
                            repo.setSpaceFolder(spaceId, spaceName, memberCount, targetFolderId)
                            onSaved(targetFolderId)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            error = friendlyError(e)
                        } finally {
                            saving = false
                        }
                    }
                },
            ) {
                if (saving) {
                    CircularProgressIndicator(
                        Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (isAfterJoin) "Hoàn tất" else "Lưu")
            }
        },
    )
}

/** Khi một thư mục gắn với nhiều phòng, cho phép chọn đúng phòng muốn mở. */
@Composable
internal fun SpaceChooserDialog(
    folderName: String,
    links: List<SpaceFolderLinkEntity>,
    onPick: (spaceId: String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Mở phòng từ \"$folderName\"") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                links.forEach { link ->
                    OutlinedCard(
                        onClick = { onPick(link.spaceId) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            InitialAvatar(
                                name = link.spaceName.ifBlank { "Phòng" },
                                seed = link.spaceId,
                                size = 32.dp,
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    link.spaceName.ifBlank { "Phòng nhóm" },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (link.memberCount > 0) {
                                    Text(
                                        "${link.memberCount} thành viên",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Đóng") }
        },
    )
}
