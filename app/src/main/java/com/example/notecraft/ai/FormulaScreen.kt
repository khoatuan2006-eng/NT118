package com.example.notecraft.ai

import com.example.notecraft.ui.theme.SuccessText
import com.example.notecraft.ui.theme.WarningTint
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.semantics.contentDescription
import com.example.notecraft.BuildConfig
import androidx.compose.ui.tooling.preview.Preview
import com.example.notecraft.ui.preview.PreviewData
import com.example.notecraft.ui.preview.PreviewSurface
import com.example.notecraft.ui.preview.ThemePreviews
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import com.example.notecraft.ui.theme.Spacing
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

private enum class InputMode(val label: String) { HAND("Viết tay"), CAMERA("Máy ảnh") }

/** Mẫu chèn nhanh (nhãn hiển thị → LaTeX chèn vào), để sửa kết quả nhận dạng mà không cần nhớ cú pháp. */
private val SNIPPETS = listOf(
    "a/b" to "\\frac{}{}", "x²" to "^{}", "xᵢ" to "_{}", "√" to "\\sqrt{}", "∑" to "\\sum_{i=1}^{n}",
    "∫" to "\\int_{a}^{b}", "lim" to "\\lim_{x \\to 0}", "α" to "\\alpha", "β" to "\\beta", "π" to "\\pi",
    "θ" to "\\theta", "≤" to "\\le", "≥" to "\\ge", "≠" to "\\ne", "±" to "\\pm", "∞" to "\\infty", "·" to "\\cdot",
)

/**
 * Nhập công thức bằng viết tay (LiteRT, offline) hoặc chụp ảnh (CameraX + LiteRT, offline);
 * ô LaTeX luôn gõ/sửa được, kèm hàng mẫu chèn nhanh tại con trỏ.
 * Sau khi nhận dạng: tô vàng ký hiệu mô hình không chắc, cho sửa tay, xem trước,
 * nhờ AI sửa lỗi nhận dạng hoặc giải thích công thức (Gemini qua máy chủ của nhóm), rồi chèn vào ghi chú.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FormulaScreen(onCancel: () -> Unit, onResult: (String) -> Unit, noteTitle: String? = null) {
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
    // Giữ vị trí con trỏ ở màn hình; ViewModel chỉ lưu chuỗi. Đồng bộ lại khi chuỗi đổi từ nơi khác
    // (kết quả nhận dạng, dùng đề xuất của AI, xóa).
    var field by remember { mutableStateOf(TextFieldValue(state.latex, TextRange(state.latex.length))) }
    LaunchedEffect(state.latex) {
        if (field.text != state.latex) field = TextFieldValue(state.latex, TextRange(state.latex.length))
    }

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
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text("Chèn công thức", fontWeight = FontWeight.SemiBold) },
                navigationIcon = { IconButton(onClick = onCancel) { Icon(Icons.Filled.Close, contentDescription = "Hủy") } },
                actions = {
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Tùy chọn") }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        // Mục bật/tắt: Checkbox thật thay cho ký tự "✓" để TalkBack đọc đúng trạng thái.
                        ToggleMenuItem("Tự nhận dạng khi ngừng viết", autoRecognize) {
                            autoRecognize = !autoRecognize; menuOpen = false
                        }
                        // Công cụ cho nhóm phát triển (so khớp với notebook Python): chỉ có ở bản debug.
                        if (BuildConfig.DEBUG) {
                            ToggleMenuItem("Hiện ảnh mô hình nhìn thấy", showModelView) {
                                showModelView = !showModelView; menuOpen = false
                            }
                            DropdownMenuItem(
                                text = { Text("Kiểm tra mô hình (so với Python)") },
                                enabled = ready,
                                onClick = { menuOpen = false; vm.runParityTest { parityReport = it } },
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.background) {
                Button(
                    onClick = { onResult(state.latex.trim()) },
                    enabled = state.latex.isNotBlank(),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.navigationBarsPadding().padding(Spacing.lg).fillMaxWidth().heightIn(min = 52.dp),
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
                .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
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
                EngineStatus.Loading -> Banner("Đang nạp mô hình nhận dạng…")
                is EngineStatus.Failed -> Banner(e.message)
                EngineStatus.Ready -> Unit
            }

            when (mode) {
                InputMode.HAND -> {
                    HandwritingPad(
                        ink = ink,
                        onStrokeEnd = { if (autoRecognize && ready) vm.scheduleAuto { ink.toPoints() } },
                        modifier = Modifier.fillMaxWidth().height(220.dp),
                    )
                    // FlowRow: nút tự xuống dòng khi màn hẹp hoặc cỡ chữ lớn thay vì bị ép/cắt chữ.
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        OutlinedButton(onClick = {
                            ink.undo()
                            if (ink.isEmpty) vm.clearResult()
                            else if (autoRecognize && ready) vm.scheduleAuto { ink.toPoints() }
                        }, enabled = !ink.isEmpty) { Text("Hoàn tác") }
                        OutlinedButton(onClick = { ink.clear(); vm.clearResult() }, enabled = !ink.isEmpty) { Text("Xóa") }
                        FilledTonalButton(
                            onClick = { vm.cancelAuto(); vm.recognizeStrokes(ink.toPoints()) },
                            enabled = ready && !ink.isEmpty && !state.recognizing,
                        ) { Text("Nhận dạng") }
                    }
                }

                InputMode.CAMERA -> {
                    if (!hasCamera) {
                        Banner("Cần quyền máy ảnh để chụp công thức. Ảnh chỉ được xử lý trên máy, không gửi đi đâu.")
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                        ) {
                            FilledTonalButton(onClick = { askCamera.launch(Manifest.permission.CAMERA) }) { Text("Cấp quyền máy ảnh") }
                            OutlinedButton(onClick = { pickImage.launch("image/*") }, enabled = ready) { Text("Chọn ảnh") }
                        }
                    } else {
                        FormulaCamera(camera, Modifier.fillMaxWidth().height(260.dp))
                        FlowRow(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                        ) {
                            FilledTonalButton(
                                onClick = { camera.takePicture(context, { vm.recognizeBitmap(it) }, { vm.showMessage(it) }) },
                                enabled = ready && !state.recognizing,
                            ) { Text("Chụp & nhận dạng") }
                            OutlinedButton(onClick = { pickImage.launch("image/*") }, enabled = ready) { Text("Chọn ảnh") }
                            TextButton(onClick = { camera.toggleTorch() }) { Text("Đèn") }
                        }
                    }
                }
            }

            if (state.recognizing) LinearProgressIndicator(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primary)

            // Sửa lỗi bằng AI nằm ngay trong thẻ kết quả, cạnh các ký hiệu tô vàng mà nó dựa vào.
            state.result?.takeIf { it.tokens.isNotEmpty() }?.let { res ->
                RecognizedCard(
                    res,
                    fixing = state.checking,
                    canFix = state.latex.isNotBlank() && !state.checking,
                    onFix = { vm.checkWithGemini(noteTitle) },
                )
            }

            // Bước 1: AI đọc lại chữ viết. Chỉ là sửa lỗi NHẬN DẠNG, chưa nói công thức đúng hay sai.
            state.suggestion?.let { s ->
                WhiteCard(border = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)) {
                    Text("AI đọc lại chữ viết của bạn là", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Spacer(Modifier.height(6.dp))
                    SelectionContainer { Text(s, fontFamily = FontFamily.Monospace) }
                    MarkdownText("$$\n$s\n$$", Modifier.fillMaxWidth())
                    state.check?.changes?.takeIf { it.isNotEmpty() }?.let { changes ->
                        changes.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                        Spacer(Modifier.height(4.dp))
                    }
                    Text(
                        if (state.modelView != null) "AI đã so với ảnh chữ viết, nhưng vẫn có thể đọc nhầm: hãy so với công thức bạn viết trước khi dùng."
                        else "AI không có ảnh để so, chỉ sửa lỗi LaTeX hiển nhiên: hãy so với công thức bạn viết trước khi dùng.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow {
                        TextButton(onClick = vm::acceptSuggestion) { Text("Dùng bản này") }
                        TextButton(onClick = vm::dismissSuggestion) { Text("Giữ bản của tôi") }
                    }
                }
            }

            // Bước 2: đánh giá ý nghĩa của công thức (đúng/sai về toán học).
            state.check?.let { check ->
                MeaningCard(
                    check,
                    evaluatedOther = check.formula != state.latex.trim(),
                    onUseCorrect = vm::useCorrectFormula,
                    onDismiss = vm::dismissCheck,
                )
            }


            if (BuildConfig.DEBUG && showModelView) state.modelView?.let { bmp ->
                Column {
                    Text("Ảnh mô hình nhìn thấy (96×512)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Image(bmp.asImageBitmap(), contentDescription = "Ảnh đầu vào của mô hình",
                        contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth())
                }
            }

            OutlinedTextField(
                value = field,
                onValueChange = { field = it; vm.onLatexChange(it.text) },
                label = { Text("LaTeX (gõ hoặc sửa)") },
                placeholder = { Text("\\frac{-b \\pm \\sqrt{b^2 - 4ac}}{2a}", fontFamily = FontFamily.Monospace) },
                textStyle = TextStyle(fontFamily = FontFamily.Monospace),
                shape = MaterialTheme.shapes.medium,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            // Chèn nhanh tại con trỏ (hoặc thay đoạn đang chọn); con trỏ đặt vào ô {} đầu tiên của mẫu.
            LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                items(SNIPPETS) { (label, latex) ->
                    AssistChip(
                        onClick = {
                            val sel = field.selection
                            val text = field.text.replaceRange(sel.min, sel.max, latex)
                            val slot = latex.indexOf("{}").let { if (it >= 0) it + 1 else latex.length }
                            field = TextFieldValue(text, TextRange(sel.min + slot))
                            vm.onLatexChange(text)
                        },
                        shape = MaterialTheme.shapes.small,
                        colors = AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        label = { Text(label) },
                        modifier = Modifier.semantics { contentDescription = "Chèn $latex" },
                    )
                }
            }

            WhiteCard {
                Text("Xem trước", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                if (state.latex.isNotBlank()) MarkdownText("$$\n${state.latex.trim()}\n$$", Modifier.fillMaxWidth())
                else Text("Công thức hiển thị ở đây", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            // Nút phụ, cần mạng (Gemini qua máy chủ của nhóm). Gửi kèm tiêu đề ghi chú làm ngữ cảnh.
            // Kiểm tra cũng dùng được cho công thức gõ tay (không qua nhận dạng).
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                OutlinedButton(
                    onClick = { vm.checkWithGemini(noteTitle) },
                    enabled = state.latex.isNotBlank() && !state.checking,
                ) {
                    if (state.checking) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
                    Text("Kiểm tra đúng/sai bằng AI")
                }
                OutlinedButton(
                    onClick = { vm.explain(noteTitle) },
                    enabled = state.latex.isNotBlank() && !state.explaining,
                ) {
                    if (state.explaining) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
                    Text("Giải thích công thức bằng AI")
                }
            }

            state.explanation?.let { text ->
                WhiteCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("AI giải thích", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
private fun RecognizedCard(
    res: FormulaRecognizer.Result,
    fixing: Boolean = false,
    canFix: Boolean = true,
    onFix: () -> Unit = {},
) {
    val low = FormulaRecognizer.Result.LOW_CONFIDENCE
    val nLow = res.confidences.count { it < low }
    WhiteCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Mô hình đọc được", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text("${res.millis} ms · offline", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            buildAnnotatedString {
                res.tokens.forEachIndexed { i, t ->
                    if (res.confidences[i] < low) {
                        withStyle(SpanStyle(background = WarningTint.copy(alpha = 0.35f), fontWeight = FontWeight.Bold)) { append(t) }
                    } else append(t)
                }
            },
            fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            if (nLow == 0) "Mô hình khá chắc chắn với mọi ký hiệu."
            else "$nLow ký hiệu tô vàng: mô hình không chắc. Sửa tay trong ô LaTeX hoặc nhờ AI đọc lại và kiểm tra.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.sm))
        // Có ký hiệu không chắc: AI là bước nên làm tiếp (nút nổi bật). Không có: chỉ là lựa chọn kiểm tra lại.
        val label: @Composable () -> Unit = {
            if (fixing) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
            Text(if (nLow > 0) "Sửa lỗi & kiểm tra bằng AI" else "Nhờ AI kiểm tra lại")
        }
        if (nLow > 0) FilledTonalButton(onClick = onFix, enabled = canFix) { label() }
        else TextButton(onClick = onFix, enabled = canFix) { label() }
    }
}

/** Màu xanh lá cho kết luận "đúng" (theme chưa có màu thành công). */
private val CorrectGreen = SuccessText

/**
 * Kết quả đánh giá ý nghĩa: đúng / sai / chưa kết luận, các lỗi kèm đoạn LaTeX bị sai,
 * công thức đúng (nếu sai) và kết quả thay số của máy chủ. Không tự đổi công thức của người dùng.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MeaningCard(
    check: FormulaCheck,
    evaluatedOther: Boolean,
    onUseCorrect: () -> Unit = {},
    onDismiss: () -> Unit = {},
) {
    val definition = check.kind == "definition"
    val (title, color) = when (check.meaning) {
        // Định nghĩa không có đúng/sai về nội dung, chỉ có cách viết hợp lệ hay không.
        FormulaMeaning.CORRECT -> (if (definition) "Cách viết hợp lệ" else "Công thức đúng") to CorrectGreen
        FormulaMeaning.INCORRECT -> (if (definition) "Cách viết có thể sai" else "Công thức có thể sai") to MaterialTheme.colorScheme.error
        FormulaMeaning.UNKNOWN -> "Chưa kết luận được" to MaterialTheme.colorScheme.onSurfaceVariant
    }
    WhiteCard(border = color.copy(alpha = 0.5f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Kiểm tra ý nghĩa · ${check.kindLabel}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, contentDescription = "Đóng kết quả kiểm tra") }
        }
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = color)
        if (evaluatedOther) {
            Text("Đánh giá cho bản AI đọc lại:", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SelectionContainer { Text(check.formula, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
        }
        check.note?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        if (check.note == null && check.meaning == FormulaMeaning.UNKNOWN && check.issues.isEmpty() && check.numericDetail == null) {
            Text("AI không đủ thông tin để nói đúng hay sai (ví dụ phương trình chưa biết đề, ký hiệu tự đặt).",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        check.issues.forEach { issue ->
            Spacer(Modifier.height(Spacing.sm))
            if (issue.part.isNotEmpty()) {
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(background = color.copy(alpha = 0.15f), fontFamily = FontFamily.Monospace)) { append(issue.part) }
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text(issue.problem, style = MaterialTheme.typography.bodyMedium)
            if (issue.suggestion.isNotEmpty()) {
                Text("→ ${issue.suggestion}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        check.numericDetail?.let { detail ->
            Spacer(Modifier.height(Spacing.sm))
            Text(
                "Máy chủ thay số kiểm tra: $detail",
                style = MaterialTheme.typography.bodySmall,
                color = if (check.numericHolds == false) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (check.meaning == FormulaMeaning.UNKNOWN && check.numericHolds == true && check.issues.isNotEmpty()) {
                Text("AI cho là sai nhưng thay số thấy các vế bằng nhau: hãy tự xem lại nhận xét trên.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        check.correctFormula?.let { fixed ->
            Spacer(Modifier.height(Spacing.sm))
            Text("Công thức đúng nên là", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SelectionContainer { Text(fixed, fontFamily = FontFamily.Monospace) }
            MarkdownText("$$\n$fixed\n$$", Modifier.fillMaxWidth())
            TextButton(onClick = onUseCorrect) { Text("Dùng công thức đúng") }
        }
        Spacer(Modifier.height(4.dp))
        Text("Nhận xét của AI có thể sai. Công thức chỉ thay đổi khi bạn bấm dùng.",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun WhiteCard(border: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.outlineVariant, content: @Composable () -> Unit) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, border),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth(),
    ) { Column(Modifier.padding(Spacing.lg)) { content() } }
}

@Composable
private fun Banner(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)), modifier = Modifier.fillMaxWidth(),
    ) {
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.padding(Spacing.md))
    }
}

@Composable
private fun ToggleMenuItem(label: String, checked: Boolean, onToggle: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label) },
        trailingIcon = { Checkbox(checked = checked, onCheckedChange = null) },
        onClick = onToggle,
        modifier = Modifier.semantics { toggleableState = ToggleableState(checked); role = Role.Checkbox },
    )
}

// ---------- Preview ----------
@ThemePreviews
@Composable
private fun RecognizedCardPreview() = PreviewSurface {
    RecognizedCard(
        FormulaRecognizer.Result(
            latex = "\\frac{a}{b}+x^{2}",
            rawLatex = "\\frac{a}{b}+x^{2}",
            tokens = listOf("\\frac", "{", "a", "}", "{", "b", "}", "+", "x", "^", "{", "2", "}"),
            confidences = listOf(0.98f, 0.99f, 0.95f, 0.99f, 0.99f, 0.42f, 0.99f, 0.9f, 0.55f, 0.97f, 0.99f, 0.93f, 0.99f),
            millis = 84,
        )
    )
}

@ThemePreviews
@Composable
private fun MeaningCardPreview() = PreviewSurface {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        MeaningCard(
            FormulaCheck(
                formula = "(a+b)^2=a^2+b^2",
                kind = "identity",
                meaning = FormulaMeaning.INCORRECT,
                issues = listOf(FormulaCheck.Issue("a^2+b^2", "Thiếu hạng tử 2ab ở vế phải.", "Viết a^2+2ab+b^2")),
                correctFormula = "(a+b)^2=a^2+2ab+b^2",
                numericHolds = false,
                numericDetail = "Với a = 1.2, b = 0.7: các vế ra 3.61 và 1.93, không bằng nhau.",
                note = "Khai triển bình phương của một tổng phải có hạng tử 2ab.",
            ),
            evaluatedOther = false,
        )
        MeaningCard(
            FormulaCheck(
                formula = "X=[x_{1},x_{2},x_{3}]^{T}", kind = "definition", meaning = FormulaMeaning.CORRECT,
                note = "Định nghĩa vectơ cột X gồm ba thành phần x₁, x₂, x₃; cách viết hợp lệ.",
            ),
            evaluatedOther = false,
        )
    }
}

@Preview(name = "Banner + menu bật/tắt", showBackground = true, backgroundColor = 0xFFFFFFFF, widthDp = 360)
@Composable
private fun BannerPreview() = PreviewSurface {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Banner("Cần quyền máy ảnh để chụp công thức. Ảnh chỉ được xử lý trên máy, không gửi đi đâu.")
        ToggleMenuItem("Tự nhận dạng khi ngừng viết", checked = true) {}
        ToggleMenuItem("Hiện ảnh mô hình nhìn thấy", checked = false) {}
    }
}
