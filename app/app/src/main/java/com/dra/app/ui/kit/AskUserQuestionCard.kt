package com.dra.app.ui.kit

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dra.app.harness.OfficialBackendId
import com.dra.app.harness.UserQuestionCodec
import com.dra.app.harness.UserQuestionItem
import com.dra.app.harness.UserQuestionOption
import com.dra.app.harness.UserQuestionRequest
import com.dra.app.harness.UserQuestionResponse
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T

/**
 * Interactive AI-to-User Question Card (`AskUserQuestion`).
 * Supports single-select, multi-select, option descriptions, recommended badges,
 * custom/secret free-text answers, multi-question wizard navigation, and collapse-to-pill
 * across Drawork native kernel and all official CLI backends (Codex / DSH / Antigravity).
 */
@Composable
fun AskUserQuestionCard(
    request: UserQuestionRequest,
    zh: Boolean,
    modifier: Modifier = Modifier,
    onSubmit: (UserQuestionResponse) -> Unit,
    onCancel: () -> Unit
) {
    val skin = LocalSkin.current
    val questions = remember(request.id, request.questions) {
        request.questions.ifEmpty {
            listOf(
                UserQuestionItem(
                    id = "q_1",
                    question = request.summaryText.ifBlank { if (zh) "请提供你的回复" else "Please provide your input" }
                )
            )
        }
    }

    var collapsed by remember(request.id) { mutableStateOf(false) }
    var currentStep by remember(request.id) { mutableIntStateOf(0) }
    val selectedById = remember(request.id) { mutableStateMapOf<String, List<String>>() }
    val customById = remember(request.id) { mutableStateMapOf<String, String>() }

    val safeStep = currentStep.coerceIn(0, (questions.size - 1).coerceAtLeast(0))
    val activeItem = questions[safeStep]

    BackHandler(enabled = !collapsed) {
        collapsed = true
    }

    fun answersFor(item: UserQuestionItem): List<String> {
        val chosen = selectedById[item.id].orEmpty().filter { it.isNotBlank() }
        val custom = customById[item.id].orEmpty().trim()
        return buildList {
            addAll(chosen)
            if (custom.isNotBlank() && custom !in chosen) add(custom)
        }
    }

    fun buildResponse(): UserQuestionResponse {
        val map = LinkedHashMap<String, List<String>>()
        for (q in questions) {
            map[q.id] = answersFor(q)
        }
        val summary = UserQuestionCodec.formatPlainSummary(request.copy(questions = questions), map)
        return UserQuestionResponse(
            cancelled = false,
            answersById = map,
            plainSummary = summary
        )
    }

    val currentAnswers = answersFor(activeItem)
    val answeredCount = questions.count { answersFor(it).isNotEmpty() }
    val sourceBackend = remember(request.sourceBackend) {
        OfficialBackendId.fromWireId(request.sourceBackend)
    }
    val sourceLabel = when (sourceBackend) {
        OfficialBackendId.CODEX -> "Codex"
        OfficialBackendId.DSH -> "DeepSeek DSH"
        OfficialBackendId.ANTIGRAVITY -> "Antigravity"
        else -> "Drawork"
    }
    val imeOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val bodyScroll = rememberScrollState()
    LaunchedEffect(request.id, safeStep) {
        bodyScroll.scrollTo(0)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = if (imeOpen) 236.dp else 400.dp)
            .padding(horizontal = 16.dp, vertical = 5.dp),
        shape = RoundedCornerShape(18.dp),
        color = skin.card,
        border = BorderStroke(1.15.dp, skin.accent.copy(alpha = 0.48f)),
        shadowElevation = if (skin.dark) 2.dp else 6.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Header bar (always visible; tap to expand/collapse)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(skin.accentSoft.copy(alpha = if (skin.dark) 0.55f else 0.72f))
                    .clickable { collapsed = !collapsed }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (sourceBackend != OfficialBackendId.DRAWORK) {
                    BackendBrandLogo(id = sourceBackend, size = 20.dp)
                } else {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(skin.accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Lu.MessageCircleQuestion,
                            contentDescription = null,
                            tint = skin.accent,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
                Column(Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Txt(
                            value = request.title.ifBlank {
                                if (zh) "AI 向你提问" else "AI Question"
                            },
                            style = T.capBold,
                            color = skin.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Pill(
                            text = sourceLabel,
                            bg = skin.card.copy(alpha = 0.85f),
                            fg = skin.accent
                        )
                        if (questions.size > 1) {
                            Pill(
                                text = "${safeStep + 1}/${questions.size}",
                                bg = skin.accent,
                                fg = skin.on
                            )
                        }
                    }
                    if (collapsed) {
                        Txt(
                            value = activeItem.question,
                            style = T.micro,
                            color = skin.sub,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Icon(
                    imageVector = if (collapsed) Lu.ChevronRight else Lu.ChevronDown,
                    contentDescription = if (collapsed) "Expand" else "Collapse",
                    tint = skin.sub,
                    modifier = Modifier.size(15.dp)
                )
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .clickable { onCancel() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Lu.X,
                        contentDescription = if (zh) "跳过提问" else "Skip question",
                        tint = skin.sub,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            AnimatedVisibility(
                visible = !collapsed,
                modifier = Modifier.weight(1f, fill = false),
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    // Multi-question step selector pills
                    if (questions.size > 1) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            questions.forEachIndexed { idx, qItem ->
                                val isCur = idx == safeStep
                                val hasAns = answersFor(qItem).isNotEmpty()
                                val chipLabel = buildString {
                                    if (hasAns) append("✓ ")
                                    append(qItem.header.ifBlank { if (zh) "问题 ${idx + 1}" else "Q${idx + 1}" })
                                }
                                Pill(
                                    text = chipLabel,
                                    bg = when {
                                        isCur -> skin.accent
                                        hasAns -> skin.ok.copy(alpha = 0.14f)
                                        else -> skin.card2
                                    },
                                    fg = when {
                                        isCur -> skin.on
                                        hasAns -> skin.ok
                                        else -> skin.sub
                                    },
                                    border = if (isCur) null else skin.hair
                                ) { currentStep = idx }
                            }
                        }
                    }

                    // Question content + scrollable options
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .heightIn(max = if (imeOpen) 132.dp else 264.dp)
                            .verticalScroll(bodyScroll),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (activeItem.header.isNotBlank() && questions.size == 1) {
                                Pill(
                                    text = activeItem.header,
                                    bg = skin.card2,
                                    fg = skin.sub
                                )
                            }
                            if (activeItem.multiSelect) {
                                Pill(
                                    text = if (zh) "可多选" else "Multi-select",
                                    bg = skin.accentSoft,
                                    fg = skin.accent
                                )
                            }
                            if (activeItem.isSecret) {
                                Pill(
                                    text = if (zh) "私密输入" else "Private",
                                    bg = skin.warn.copy(alpha = 0.15f),
                                    fg = skin.warn
                                )
                            }
                        }

                        Txt(
                            value = activeItem.question,
                            style = T.bodyBold,
                            color = skin.ink
                        )

                        if (activeItem.options.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                activeItem.options.forEach { opt ->
                                    val selectedList = selectedById[activeItem.id].orEmpty()
                                    val isSelected = opt.label in selectedList
                                    AskQuestionOptionRow(
                                        option = opt,
                                        selected = isSelected,
                                        multiSelect = activeItem.multiSelect,
                                        zh = zh,
                                        onClick = {
                                            if (activeItem.multiSelect) {
                                                val next = if (isSelected) selectedList - opt.label else selectedList + opt.label
                                                selectedById[activeItem.id] = next
                                            } else {
                                                selectedById[activeItem.id] = if (isSelected) emptyList() else listOf(opt.label)
                                                if (!isSelected) {
                                                    customById[activeItem.id] = ""
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        if (activeItem.allowCustomInput || activeItem.options.isEmpty()) {
                            val customVal = customById[activeItem.id].orEmpty()
                            val placeholderTxt = when {
                                activeItem.isSecret -> if (zh) "输入私密内容…" else "Enter secret value…"
                                activeItem.options.isNotEmpty() -> if (zh) "其他 / 补充自定义回答…" else "Other / custom answer…"
                                else -> if (zh) "输入你的回答…" else "Type your answer…"
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(skin.card2)
                                    .border(
                                        width = if (customVal.isNotBlank()) 1.dp else 0.75.dp,
                                        color = if (customVal.isNotBlank()) skin.accent.copy(alpha = 0.6f) else skin.hair,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .padding(horizontal = 11.dp, vertical = 9.dp)
                            ) {
                                if (customVal.isEmpty()) {
                                    Txt(
                                        value = placeholderTxt,
                                        style = T.cap,
                                        color = skin.faint
                                    )
                                }
                                BasicTextField(
                                    value = customVal,
                                    onValueChange = { nextTxt ->
                                        customById[activeItem.id] = nextTxt
                                        if (!activeItem.multiSelect && nextTxt.isNotBlank()) {
                                            selectedById[activeItem.id] = emptyList()
                                        }
                                    },
                                    textStyle = T.cap.copy(color = skin.ink),
                                    cursorBrush = SolidColor(skin.accent),
                                    visualTransformation = if (activeItem.isSecret) PasswordVisualTransformation() else VisualTransformation.None,
                                    maxLines = 3,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }

                    // Action footer
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (safeStep > 0) {
                            OutlineBtn(
                                text = if (zh) "上一题" else "Back",
                                height = 36.dp
                            ) { currentStep = (safeStep - 1).coerceAtLeast(0) }
                        } else {
                            OutlineBtn(
                                text = if (zh) "跳过" else "Skip",
                                height = 36.dp
                            ) { onCancel() }
                        }

                        Spacer(Modifier.weight(1f))

                        if (safeStep < questions.lastIndex) {
                            SolidBtn(
                                text = if (zh) "下一题" else "Next",
                                height = 36.dp
                            ) { currentStep = (safeStep + 1).coerceAtMost(questions.lastIndex) }
                        } else {
                            val canSubmit = currentAnswers.isNotEmpty() || answeredCount > 0
                            val submitLabel = if (questions.size > 1) {
                                if (zh) "提交回答 ($answeredCount/${questions.size})" else "Submit ($answeredCount/${questions.size})"
                            } else {
                                if (zh) "发送回答" else "Send Answer"
                            }
                            SolidBtn(
                                text = submitLabel,
                                height = 36.dp,
                                enabled = canSubmit
                            ) { onSubmit(buildResponse()) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AskQuestionOptionRow(
    option: UserQuestionOption,
    selected: Boolean,
    multiSelect: Boolean,
    zh: Boolean,
    onClick: () -> Unit
) {
    val skin = LocalSkin.current
    val cleanLabel = option.label
        .removePrefix("(Recommended)")
        .removePrefix("(recommended)")
        .removePrefix("(推荐)")
        .removePrefix("（推荐）")
        .trim()
        .ifBlank { option.label }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) skin.accentSoft else skin.card2)
            .border(
                width = if (selected) 1.1.dp else 0.75.dp,
                color = if (selected) skin.accent.copy(alpha = 0.65f) else skin.hair,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        // Radio circle or rounded checkbox
        val indicatorShape = if (multiSelect) RoundedCornerShape(5.dp) else CircleShape
        Box(
            modifier = Modifier
                .padding(top = 2.dp)
                .size(17.dp)
                .clip(indicatorShape)
                .background(if (selected) skin.accent else Color.Transparent)
                .border(
                    width = 1.4.dp,
                    color = if (selected) skin.accent else skin.faint,
                    shape = indicatorShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                if (multiSelect) {
                    Icon(
                        imageVector = Lu.Check,
                        contentDescription = null,
                        tint = skin.on,
                        modifier = Modifier.size(11.dp)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(skin.on)
                    )
                }
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Txt(
                    value = cleanLabel,
                    style = if (selected) T.capBold else T.cap,
                    color = if (selected) skin.accent else skin.ink,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (option.recommended) {
                    Pill(
                        text = if (zh) "推荐" else "Recommended",
                        bg = skin.ok.copy(alpha = 0.14f),
                        fg = skin.ok
                    )
                }
            }
            if (option.description.isNotBlank()) {
                Txt(
                    value = option.description,
                    style = T.micro,
                    color = skin.sub
                )
            }
        }
    }
}
