package com.example.notecraft.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.notecraft.AppContainer
import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.data.remote.ProfileName
import com.example.notecraft.data.remote.toAppUser
import com.example.notecraft.ui.appContainer
import com.example.notecraft.ui.preview.PreviewSurface
import com.example.notecraft.ui.theme.Spacing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Làm quen cho tài khoản mới; tên gợi ý lấy từ tham số "email" của route. */
class OnboardingViewModel(private val container: AppContainer, private val handle: SavedStateHandle) : ViewModel() {
    var step by mutableStateOf(handle.get<Int>("step") ?: 1)
        private set
    var name by mutableStateOf(handle.get<String>("name") ?: handle.get<String>("email").orEmpty().substringBefore('@'))
        private set
    var purpose by mutableStateOf(handle.get<String>("purpose")?.let(Purpose::valueOf) ?: Purpose.STUDY)
        private set
    var saving by mutableStateOf(false)
        private set
    var done by mutableStateOf(false)
        private set

    fun changeName(value: String) { name = value.take(MAX_NAME); handle["name"] = name }
    fun choose(value: Purpose) { purpose = value; handle["purpose"] = value.name }
    fun goTo(value: Int) { step = value; handle["step"] = value }
    fun skipName() { changeName(""); goTo(2) }

    /** Tạo ghi chú mẫu trên máy rồi vào app. Lỗi tạo mẫu không được chặn người dùng ở đây. */
    /**
     * Lưu tên lên máy chủ (PATCH /users/me) để hiện khi chia sẻ ghi chú và vào phòng.
     * Mất mạng hoặc máy chủ chậm thì bỏ qua: người dùng đổi tên sau ở màn Tài khoản.
     */
    private suspend fun saveName() {
        val value = name.trim().takeIf { it.isNotEmpty() } ?: return
        val uid = container.auth.uid.takeIf { it.isNotEmpty() } ?: return
        try {
            val saved = withTimeoutOrNull(SAVE_NAME_TIMEOUT_MS) {
                container.client.connect(uid).data { api, token -> api.rename(token, ProfileName(value)) }
            } ?: return
            if (saved.uid == uid) container.auth.updateUser(saved.toAppUser())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    fun finish() {
        if (saving) return
        saving = true
        viewModelScope.launch {
            try {
                container.notes.save(
                    NoteEntity(
                        userId = container.auth.uid,
                        title = SampleNote.TITLE,
                        content = SampleNote.content(name, purpose),
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
            saveName()
            done = true
        }
    }

    private companion object {
        const val MAX_NAME = 60
        const val SAVE_NAME_TIMEOUT_MS = 5_000L
    }
}

@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val container = appContainer()
    val vm: OnboardingViewModel = viewModel(
        factory = viewModelFactory { initializer { OnboardingViewModel(container, createSavedStateHandle()) } },
    )
    LaunchedEffect(vm.done) { if (vm.done) onDone() }
    BackHandler(enabled = vm.step == 2 && !vm.saving) { vm.goTo(1) }
    if (vm.step == 1) NameStep(vm.name, vm::changeName, onNext = { vm.goTo(2) }, onSkip = vm::skipName)
    else PurposeStep(vm.purpose, vm::choose, saving = vm.saving, onFinish = vm::finish)
}

@Composable
private fun NameStep(name: String, onName: (String) -> Unit, onNext: () -> Unit, onSkip: () -> Unit) =
    StepLayout(
        step = 1,
        title = "Bạn muốn được gọi là gì?",
        actions = {
            StepButton("Tiếp tục", enabled = name.isNotBlank(), onClick = onNext)
            TextButton(onClick = onSkip, modifier = Modifier.heightIn(min = 48.dp)) { Text("Bỏ qua") }
        },
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = onName,
            label = { Text("Tên của bạn") },
            singleLine = true,
            shape = MaterialTheme.shapes.small,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { if (name.isNotBlank()) onNext() }),
            modifier = Modifier.fillMaxWidth(),
        )
    }

@Composable
private fun PurposeStep(selected: Purpose, onSelect: (Purpose) -> Unit, saving: Boolean, onFinish: () -> Unit) =
    StepLayout(
        step = 2,
        title = "Bạn dùng NoteCraft để làm gì?",
        actions = { StepButton("Bắt đầu", enabled = !saving, onClick = onFinish) },
    ) {
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Purpose.entries.forEach { PurposeCard(it, selected == it, enabled = !saving) { onSelect(it) } }
        }
    }

@Composable
private fun PurposeCard(purpose: Purpose, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = if (selected) colors.primaryContainer else colors.surfaceContainerLowest,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) colors.primary else colors.outline),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
    ) {
        Row(
            Modifier.padding(Spacing.lg),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected, onClick = null)
            Column {
                Text(purpose.label, style = MaterialTheme.typography.titleMedium)
                Text(purpose.hint, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun StepButton(label: String, enabled: Boolean, onClick: () -> Unit) = Button(
    onClick = onClick,
    enabled = enabled,
    shape = MaterialTheme.shapes.medium,
    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
) { Text(label, style = MaterialTheme.typography.titleSmall) }

/** Khung chung: thanh tiến trình, tiêu đề, nội dung cuộn được, nút luôn nằm trên bàn phím. */
@Composable
private fun StepLayout(
    step: Int,
    title: String,
    actions: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Box(Modifier.systemBarsPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 480.dp).fillMaxSize().padding(Spacing.xl)) {
                Row(
                    Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "Bước $step trên $STEPS" },
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LinearProgressIndicator(progress = { step / STEPS.toFloat() }, modifier = Modifier.weight(1f))
                    Text(
                        "$step/$STEPS",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = Spacing.xl),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xl),
                ) {
                    Text(
                        title,
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.semantics { heading() },
                    )
                    content()
                }
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { actions() }
            }
        }
    }
}

private const val STEPS = 2

// ---------- Preview ----------
@Preview(name = "Bước 1", widthDp = 412, heightDp = 800)
@Preview(name = "Bước 1 · chữ 200%", widthDp = 360, heightDp = 740, fontScale = 2f)
@Composable
private fun NameStepPreview() = PreviewSurface(padding = 0.dp) { NameStep("an", {}, {}, {}) }

@Preview(name = "Bước 2", widthDp = 412, heightDp = 800)
@Preview(name = "Bước 2 · chữ 200%", widthDp = 360, heightDp = 740, fontScale = 2f)
@Preview(name = "Bước 2 · xoay ngang", widthDp = 892, heightDp = 412)
@Composable
private fun PurposeStepPreview() = PreviewSurface(padding = 0.dp) { PurposeStep(Purpose.STUDY, {}, false, {}) }
