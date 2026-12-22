package com.example.notecraft.ui.spaces

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.notecraft.data.remote.SpaceSummary
import com.example.notecraft.ui.appContainer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InviteSheet(
    space: SpaceSummary? = null,
    initialCode: String = "",
    onDismiss: () -> Unit,
    onSubmit: (suspend (String) -> String?)? = null,
) {
    val context = LocalContext.current
    val repo = appContainer().spaces
    val scope = rememberCoroutineScope()
    var raw by rememberSaveable(initialCode) { mutableStateOf(initialCode) }
    var scanning by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val code = SpaceInvite.parse(raw)
    fun update(value: String) {
        raw = SpaceInvite.parse(value) ?: value.take(512)
        preview = null
        error = null
    }
    ModalBottomSheet(
        onDismissRequest = { if (!saving) onDismiss() },
        sheetState = rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { it != SheetValue.Hidden || !saving },
        ),
    ) {
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                if (space != null) "Mời thành viên" else if (scanning) "Quét QR" else "Tham gia phòng",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            if (space != null) {
                Text(space.name, maxLines = 2)
                val qr by produceState<Bitmap?>(null, space.joinCode) {
                    value = withContext(Dispatchers.Default) {
                        val matrix = SpaceInvite.matrix(space.joinCode)
                        val pixels = IntArray(matrix.width * matrix.height) {
                            if (matrix[it % matrix.width, it / matrix.width]) 0xff101427.toInt() else -1
                        }
                        Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
                    }
                }
                Box(Modifier.size(208.dp), contentAlignment = Alignment.Center) {
                    qr?.let {
                        Image(it.asImageBitmap(), "Mã QR mời vào phòng", Modifier.fillMaxSize(), filterQuality = FilterQuality.None)
                    } ?: CircularProgressIndicator()
                }
                Text(space.joinCode, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text("Chỉ gửi cho người bạn muốn mời.", style = MaterialTheme.typography.bodySmall)
                Button(onClick = { shareSpaceInvite(context, space.name, space.joinCode) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Chia sẻ liên kết")
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    TextButton(onClick = {
                        copyJoinCode(context, space.joinCode)
                        Toast.makeText(context, "Đã sao chép mã", Toast.LENGTH_SHORT).show()
                    }) { Text("Sao chép mã") }
                    TextButton(onClick = {
                        copyJoinCode(context, SpaceInvite.link(space.joinCode))
                        Toast.makeText(context, "Đã sao chép liên kết", Toast.LENGTH_SHORT).show()
                    }) { Text("Sao chép liên kết") }
                }
            } else if (scanning) {
                InviteScanner(onCode = { update(it); scanning = false }, onCancel = { scanning = false })
            } else if (onSubmit != null) {
                if (preview == null) {
                    OutlinedButton(
                        onClick = { scanning = true }, enabled = !saving, modifier = Modifier.fillMaxWidth(),
                    ) { Text("Quét mã QR") }
                    OutlinedTextField(
                        value = raw, onValueChange = ::update, singleLine = true, enabled = !saving,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Mã phòng hoặc liên kết") },
                        supportingText = { Text("Nhập 6 ký tự hoặc dán lời mời") },
                    )
                } else {
                    Text(preview.orEmpty(), style = MaterialTheme.typography.titleMedium)
                    Text("Mã phòng · $code")
                    TextButton(onClick = { preview = null; error = null }, enabled = !saving) { Text("Đổi mã") }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Button(
                    enabled = code != null && !saving,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        if (code != null && !saving) {
                            saving = true
                            error = null
                            scope.launch {
                                try {
                                    if (preview == null) preview = repo.previewInvite(code)
                                    else error = onSubmit(code)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    error = friendlyError(e)
                                } finally {
                                    saving = false
                                }
                            }
                        }
                    },
                ) { Text(if (saving) "Đang xử lý…" else if (preview == null) "Xem phòng" else "Tham gia") }
            }
        }
    }
}
