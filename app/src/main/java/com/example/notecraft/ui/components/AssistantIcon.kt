package com.example.notecraft.ui.components

import androidx.compose.ui.tooling.preview.Preview
import com.example.notecraft.ui.preview.PreviewData
import com.example.notecraft.ui.preview.PreviewSurface
import com.example.notecraft.ui.preview.ThemePreviews
import android.animation.ValueAnimator
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.example.notecraft.R
import androidx.compose.material3.MaterialTheme
import kotlinx.coroutines.delay

private enum class AssistantFrame(val label: String, val durationMs: Long) {
    Icon("", 4400), Question("Việc gì khó", 1550), Answer("Có tôi lo", 2100)
}

private const val INTRO_LOOPS = 2

@Composable
fun AssistantButton(onClick: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    val width = LocalConfiguration.current.screenWidthDp
    val compact = width < 370
    val iconOnly = LocalDensity.current.fontScale > (if (compact) 1.08f else 1.22f) || width < 345
    var frame by remember { mutableStateOf(AssistantFrame.Icon) }
    LaunchedEffect(owner, iconOnly) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            frame = AssistantFrame.Icon
            if (!iconOnly && ValueAnimator.areAnimatorsEnabled()) {
                // Chạy giới thiệu 2 vòng rồi dừng ở biểu tượng: chuyển động tự chạy liên tục
                // làm phân tán chú ý (WCAG 2.2.2, Nielsen #8). Mở lại màn hình sẽ chạy lại.
                repeat(INTRO_LOOPS) {
                    for (step in AssistantFrame.entries) {
                        frame = step
                        delay(step.durationMs)
                    }
                }
                frame = AssistantFrame.Icon
            }
        }
    }

    val fullWidth = if (compact) 86.dp else 100.dp
    val pillWidth by animateDpAsState(
        targetValue = if (frame == AssistantFrame.Icon) 48.dp else fullWidth,
        animationSpec = if (frame == AssistantFrame.Icon) tween(340, 110)
            else tween(310, easing = FastOutSlowInEasing),
        label = "Độ rộng nút trợ lý",
    )
    // Chừa sẵn chỗ cho lời thoại để các nút bên cạnh đứng yên.
    Box(
        Modifier.size(if (iconOnly) 48.dp else fullWidth, 48.dp),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Box(
            Modifier.size(pillWidth, 48.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(vertical = 6.dp)
                .clip(CircleShape)
                .background(Brush.horizontalGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary)))
                .clearAndSetSemantics { contentDescription = "Mở trợ lý AI" },
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = frame,
                modifier = Modifier.requiredSize(fullWidth, 36.dp),
                contentAlignment = Alignment.Center,
                transitionSpec = {
                    val enter = when (targetState) {
                        AssistantFrame.Icon -> scaleIn(
                            spring(dampingRatio = 0.5f, stiffness = 360f), initialScale = 0.45f
                        ) + fadeIn(tween(180, 120))
                        AssistantFrame.Question -> fadeIn(tween(170, 150))
                        AssistantFrame.Answer -> fadeIn(tween(130, 100)) +
                            scaleIn(spring(dampingRatio = 0.52f, stiffness = 420f), initialScale = 0.72f)
                    }
                    enter togetherWith (slideOutVertically(tween(170)) { -it / 2 } + fadeOut(tween(140)))
                },
                label = "Trợ lý NoteCraft",
            ) { step ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (step == AssistantFrame.Icon) {
                        val tilt = remember { Animatable(0f) }
                        LaunchedEffect(owner, iconOnly) {
                            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                                tilt.snapTo(0f)
                                if (!iconOnly && ValueAnimator.areAnimatorsEnabled()) {
                                    delay(3650)
                                    tilt.animateTo(0f, keyframes {
                                        durationMillis = 620
                                        -10f at 160
                                        12f at 330
                                        -4f at 480
                                    })
                                }
                            }
                        }
                        AssistantIcon(
                            Modifier.size(28.dp).graphicsLayer {
                                rotationZ = tilt.value
                                translationY = -kotlin.math.abs(tilt.value) * 0.2.dp.toPx()
                            }.background(Color.White, CircleShape).padding(3.dp)
                        )
                    } else {
                        AssistantPhrase(step)
                    }
                }
            }
        }
    }
}

@Composable
private fun AssistantPhrase(step: AssistantFrame) {
    val question = step == AssistantFrame.Question
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        step.label.split(' ').forEachIndexed { index, word ->
            val progress = remember { Animatable(0f) }
            LaunchedEffect(Unit) {
                delay(if (question) 140L + index * 95L else 80L + index * 45L)
                progress.animateTo(1f, spring(dampingRatio = 0.58f, stiffness = 460f))
            }
            Text(
                word,
                modifier = Modifier.graphicsLayer {
                    alpha = progress.value.coerceIn(0f, 1f)
                    translationY = (1f - progress.value) * (if (question) 12.dp else 5.dp).toPx()
                },
                color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                maxLines = 1, softWrap = false,
            )
        }
    }
}

@Composable
fun AssistantIcon(modifier: Modifier, description: String? = null) {
    Image(painterResource(R.drawable.ic_note_assistant), description, modifier)
}

// ---------- Preview ----------
@Preview(name = "Nút trợ lý AI", showBackground = true, backgroundColor = 0xFFF8FAFC)
@Composable
private fun AssistantButtonPreview() = PreviewSurface { AssistantButton(onClick = {}) }
