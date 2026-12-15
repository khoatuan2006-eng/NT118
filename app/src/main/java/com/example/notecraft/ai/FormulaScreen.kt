package com.example.notecraft.ai

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.notecraft.ui.components.MarkdownText
import com.example.notecraft.ui.theme.Amber
import com.example.notecraft.ui.theme.Indigo50
import com.example.notecraft.ui.theme.Indigo600
import com.example.notecraft.ui.theme.Indigo900
import com.example.notecraft.ui.theme.PureWhite
import com.example.notecraft.ui.theme.Slate200
import com.example.notecraft.ui.theme.Slate50
import com.example.notecraft.ui.theme.Slate500
import com.example.notecraft.ui.theme.Slate900
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Điểm nối giữa phần ghi chú (Người 1) và phần AI (Người 2).
 * Màn hình trả về chuỗi LaTeX THÔ (không kèm $$) qua onResult; màn hình soạn thảo tự bọc $$...$$.
 */
object FormulaContract {
    const val RESULT_KEY = "formula_latex"
}

private enum class InputMode(val label: String) { HAND("Viết tay"), CAMERA("Máy ảnh"), TYPE("Gõ LaTeX") }

private val SAMPLES = listOf("\\frac{a}{b}", "x^{2}", "\\sqrt{x}", "\\sum_{i=1}^{n} i", "\\int_{a}^{b} f(x)\\,dx", "\\lim_{x \\to 0}")

/**
 * Nhập công thức bằng 3 cách: viết tay (LiteRT, offline), chụp ảnh (CameraX + LiteRT, offline), gõ LaTeX.
 * Sau khi nhận dạng: tô vàng ký hiệu mô hình không chắc, cho sửa tay, xem trước,
 * nhờ Gemini kiểm tra hoặc giải thích (cần máy chủ), rồi chèn vào ghi chú.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FormulaScreen(onCancel: () -> Unit, onResult: (String) -> Unit) {
    val vm: FormulaViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var mode by rememberSaveable { mutableStateOf(InputMode.HAND) }
    var autoRecognize by rememberSaveable { mutableStateOf(true) }
    var showModelView by rememberSaveable { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var parityReport by remember { mutableStateOf<String?>(null) }
    val ink = remember { InkState() }
    val camera = remember { CameraController() }
    val snackbar = remember { SnackbarHostState() }
    val ready = state.engine == EngineStatus.Ready

    LaunchedEffect(state.message) {
        state.message?.let { snackbar.showSnackbar(it); vm.messageShown() }
    }

    var hasCamera by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasCamera = it }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            try { vm.recognizeBitmap(withContext(Dispatchers.IO) { loadBitmap(context, uri) }) }
            catch (e: Exception) { vm.showMessage("Không đọc được ảnh: ${e.message}") }
        }
    }

    Scaffold(
        containerColor = Slate50,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Slate50),
                title = { Text("Chèn công thức", fontWeight = FontWeight.SemiBold) },
                navigationIcon = { IconButton(onClick = onCancel) { Icon(Icons.Filled.Close, contentDescription = "Hủy") } },
                actions = {
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Tùy chọn") }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text((if (autoRecognize) "✓ " else "") + "Tự nhận dạng khi ngừng viết") },
                            onClick = { autoRecognize = !autoRecognize; menuOpen = false },
                        )
                        DropdownMenuItem(
                            text = { Text((if (showModelView) "✓ " else "") + "Hiện ảnh mô hình nhìn thấy") },
                            onClick = { showModelView = !showModelView; menuOpen = false },
                        )
                        DropdownMenuItem(
                            text = { Text("Kiểm tra mô hình (so với Python)") },
                            enabled = ready,
                            onClick = { menuOpen = false; vm.runParityTest { parityReport = it } },
                        )
                    }
                },
            )
        },
        bottomBar = {
            Surface(color = Slate50) {
                Button(
                    onClick = { onResult(state.latex.trim()) },
                    enabled = state.latex.isNotBlank(),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Indigo600, contentColor = PureWhite),
                    modifier = Modifier.navigationBarsPadding().padding(16.dp).fillMaxWidth().height(50.dp),
                ) { Text("Chèn vào ghi chú", fontWeight = FontWeight.SemiBold) }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .imePadding()
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                InputMode.entries.forEachIndexed { i, m ->
                    SegmentedButton(
                        selected = mode == m,
                        onClick = { mode = m },
                        shape = SegmentedButtonDefaults.itemShape(i, InputMode.entries.size),
                    ) { Text(m.label) }
                }
            }

            // Trạng thái mô hình
            when (val e = state.engine) {
                EngineStatus.Loading -> if (mode != InputMode.TYPE) Banner("Đang nạp mô hình nhận dạng…")
                is EngineStatus.Failed -> if (mode != InputMode.TYPE) Banner(e.message)
                EngineStatus.Ready -> Unit
            }

            when (mode) {
                InputMode.HAND -> {
                    HandwritingPad(
                        ink = ink,
                        onStrokeEnd = { if (autoRecognize && ready) vm.scheduleAuto { ink.toPoints() } },
                        modifier = Modifier.fillMaxWidth().height(220.dp),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = {
                            ink.undo()
                            if (ink.isEmpty) vm.clearResult()
                            else if (autoRecognize && ready) vm.scheduleAuto { ink.toPoints() }
                        }, enabled = !ink.isEmpty) { Text("Hoàn tác") }
                        OutlinedButton(onClick = { ink.clear(); vm.clearResult() }, enabled = !ink.isEmpty) { Text("Xóa") }
                        Spacer(Modifier.weight(1f))
                        Button(
                            onClick = { vm.cancelAuto(); vm.recognizeStrokes(ink.toPoints()) },
                            enabled = ready && !ink.isEmpty && !state.recognizing,
                            colors = ButtonDefaults.buttonColors(containerColor = Indigo600),
                        ) { Text("Nhận dạng") }
                    }
                }

                InputMode.CAMERA -> {
                    if (!hasCamera) {
                        Banner("Cần quyền máy ảnh để chụp công thức. Ảnh chỉ được xử lý trên máy, không gửi đi đâu.")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { askCamera.launch(Manifest.permission.CAMERA) },
                                colors = ButtonDefaults.buttonColors(containerColor = Indigo600)) { Text("Cấp quyền máy ảnh") }
                            OutlinedButton(onClick = { pickImage.launch("image/*") }, enabled = ready) { Text("Chọn ảnh") }
                        }
                    } else {
                        FormulaCamera(camera, Modifier.fillMaxWidth().height(260.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Button(
                                onClick = { camera.takePicture(context, { vm.recognizeBitmap(it) }, { vm.showMessage(it) }) },
                                enabled = ready && !state.recognizing,
                                colors = ButtonDefaults.buttonColors(containerColor = Indigo600),
                            ) { Text("Chụp & nhận dạng") }
                            OutlinedButton(onClick = { pickImage.launch("image/*") }, enabled = ready) { Text("Chọn ảnh") }
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { camera.toggleTorch() }) { Text("Đèn") }
                        }
                    }
                }

                InputMode.TYPE -> {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(SAMPLES) { s ->
                            AssistChip(
                                onClick = { vm.onLatexChange(state.latex + s) },
                                shape = RoundedCornerShape(10.dp),
                                colors = AssistChipDefaults.assistChipColors(containerColor = PureWhite),
                                border = BorderStroke(1.dp, Slate200),
                                label = { Text(s, fontFamily = FontFamily.Monospace) },
                            )
                        }
                    }
                }
            }

            if (state.recognizing) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Indigo600)

            state.result?.takeIf { it.tokens.isNotEmpty() && mode != InputMode.TYPE }?.let { RecognizedCard(it) }

            if (showModelView && mode != InputMode.TYPE) state.modelView?.let { bmp ->
                Column {
                    Text("Ảnh mô hình nhìn thấy (96×512)", style = MaterialTheme.typography.labelMedium, color = Slate500)
                    Image(bmp.asImageBitmap(), contentDescription = "Ảnh đầu vào của mô hình",
                        contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth())
                }
            }

            OutlinedTextField(
                value = state.latex,
                onValueChange = vm::onLatexChange,
                label = { Text("LaTeX (có thể sửa)") },
                placeholder = { Text("\\frac{-b \\pm \\sqrt{b^2 - 4ac}}{2a}", fontFamily = FontFamily.Monospace) },
                textStyle = TextStyle(fontFamily = FontFamily.Monospace),
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = PureWhite, unfocusedContainerColor = PureWhite,
                    focusedBorderColor = Indigo600, unfocusedBorderColor = Slate200,
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            WhiteCard {
                Text("Xem trước", style = MaterialTheme.typography.labelMedium, color = Slate500)
                Spacer(Modifier.height(8.dp))
                if (state.latex.isNotBlank()) MarkdownText("$$\n${state.latex.trim()}\n$$", Modifier.fillMaxWidth())
                else Text("Công thức hiển thị ở đây", color = Slate500.copy(alpha = 0.7f))
            }

            // Gemini (cần máy chủ của nhóm)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = vm::checkWithGemini, enabled = state.latex.isNotBlank() && !state.checking) {
                    if (state.checking) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
                    Text("Gemini kiểm tra")
                }
                OutlinedButton(onClick = vm::explain, enabled = state.latex.isNotBlank() && !state.explaining) {
                    if (state.explaining) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
                    Text("Giải thích")
                }
            }

            state.suggestion?.let { s ->
                WhiteCard(border = Indigo600.copy(alpha = 0.4f)) {
                    Text("Gemini đề xuất sửa thành", style = MaterialTheme.typography.labelMedium, color = Indigo900)
                    Spacer(Modifier.height(6.dp))
                    SelectionContainer { Text(s, fontFamily = FontFamily.Monospace) }
                    MarkdownText("$$\n$s\n$$", Modifier.fillMaxWidth())
                    Text("Gemini chỉ thấy chuỗi LaTeX, không thấy ảnh: hãy so với công thức bạn viết trước khi dùng.",
                        style = MaterialTheme.typography.bodySmall, color = Slate500)
                    Row {
                        TextButton(onClick = vm::acceptSuggestion) { Text("Dùng bản này") }
                        TextButton(onClick = vm::dismissSuggestion) { Text("Giữ bản của tôi") }
                    }
                }
            }

            state.explanation?.let { text ->
                WhiteCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Giải thích (Gemini)", style = MaterialTheme.typography.labelMedium, color = Slate500)
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = vm::dismissExplanation) { Icon(Icons.Filled.Close, contentDescription = "Đóng") }
                    }
                    MarkdownText(text, Modifier.fillMaxWidth())
                }
            }

            Spacer(Modifier.height(8.dp))
        }
    }

    parityReport?.let { report ->
        AlertDialog(
            onDismissRequest = { parityReport = null },
            confirmButton = { TextButton(onClick = { parityReport = null }) { Text("Đóng") } },
            title = { Text("Kiểm tra mô hình") },
            text = {
                SelectionContainer {
                    Text(report, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()))
                }
            },
        )
    }
}

/** Kết quả mô hình, tô vàng các ký hiệu có xác suất thấp để người dùng kiểm tra đúng chỗ. */
@Composable
private fun RecognizedCard(res: FormulaRecognizer.Result) {
    val low = FormulaRecognizer.Result.LOW_CONFIDENCE
    val nLow = res.confidences.count { it < low }
    WhiteCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Mô hình đọc được", style = MaterialTheme.typography.labelMedium, color = Slate500)
            Spacer(Modifier.weight(1f))
            Text("${res.millis} ms · offline", style = MaterialTheme.typography.labelSmall, color = Slate500)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            buildAnnotatedString {
                res.tokens.forEachIndexed { i, t ->
                    if (res.confidences[i] < low) {
                        withStyle(SpanStyle(background = Amber.copy(alpha = 0.35f), fontWeight = FontWeight.Bold)) { append(t) }
                    } else append(t)
                }
            },
            fontFamily = FontFamily.Monospace, color = Slate900,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            if (nLow == 0) "Mô hình khá chắc chắn với mọi ký hiệu."
            else "$nLow ký hiệu tô vàng: mô hình không chắc, hãy kiểm tra hoặc nhờ Gemini kiểm tra.",
            style = MaterialTheme.typography.bodySmall, color = Slate500,
        )
    }
}

@Composable
private fun WhiteCard(border: androidx.compose.ui.graphics.Color = Slate200, content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = PureWhite),
        border = BorderStroke(1.dp, border),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth(),
    ) { Column(Modifier.padding(16.dp)) { content() } }
}

@Composable
private fun Banner(text: String) {
    Surface(
        color = Indigo50, shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, Indigo600.copy(alpha = 0.15f)), modifier = Modifier.fillMaxWidth(),
    ) {
        Text(text, style = MaterialTheme.typography.bodySmall, color = Indigo900, modifier = Modifier.padding(12.dp))
    }
}
