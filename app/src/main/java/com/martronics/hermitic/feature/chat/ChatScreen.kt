package com.martronics.hermitic.feature.chat

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.martronics.hermitic.core.data.ActiveRunState
import com.martronics.hermitic.core.data.RunPhase
import com.martronics.hermitic.core.data.ToolStatus
import com.martronics.hermitic.core.data.ToolTimelineItem
import com.martronics.hermitic.core.data.entity.MessageEntity
import kotlinx.coroutines.launch

private val AmberBannerDarkBg = Color(0xFF382313)
private val AmberBannerLightBg = Color(0xFFFBE4CB)
private val AmberBannerBorder = Color(0xFFD9A066)

@Composable
fun ChatScreen(
    onBack: () -> Unit,
    viewModel: ChatViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    ChatScreenContent(
        state = state,
        onBack = onBack,
        onRefreshTranscript = viewModel::refreshTranscript,
        onDismissErrors = viewModel::dismissErrors,
        onDraftChanged = viewModel::onDraftChanged,
        onSendMessage = viewModel::sendMessage,
        onSteerRun = viewModel::steerRun,
        onStopRun = viewModel::stopRun,
        onContinueRun = viewModel::continueRun,
        onSelectApprovalChoice = viewModel::submitApprovalChoice,
        onSubmitClarify = viewModel::submitClarify,
        onSkipClarify = viewModel::skipClarify,
        onRetryFailedMessage = viewModel::retryFailedMessage,
        onClearFailedMessage = viewModel::clearFailedMessage,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreenContent(
    state: ChatUiState,
    onBack: () -> Unit,
    onRefreshTranscript: () -> Unit,
    onDismissErrors: () -> Unit,
    onDraftChanged: (String) -> Unit,
    onSendMessage: () -> Unit,
    onSteerRun: () -> Unit,
    onStopRun: () -> Unit,
    onContinueRun: () -> Unit,
    onSelectApprovalChoice: (String) -> Unit,
    onSubmitClarify: (String) -> Unit,
    onSkipClarify: () -> Unit,
    onRetryFailedMessage: (MessageEntity) -> Unit,
    onClearFailedMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    val activeRun = state.activeRun
    val hasLiveContent = activeRun.streamedText.isNotBlank() ||
        activeRun.interimText.isNotBlank() ||
        activeRun.tools.isNotEmpty() ||
        activeRun.pendingApproval != null ||
        activeRun.pendingClarify != null

    val showLiveTurn = activeRun.isActive || hasLiveContent ||
        activeRun.phase == RunPhase.INCOMPLETE ||
        activeRun.phase == RunPhase.CANCELLED

    val totalItems = state.messages.size + if (showLiveTurn) 1 else 0

    val isNearBottom by remember {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val count = layoutInfo.totalItemsCount
            if (count == 0) {
                true
            } else {
                val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                !listState.canScrollForward || lastVisible >= count - 3
            }
        }
    }

    var autoScrollEnabled by remember { mutableStateOf(true) }
    var isAutoScrolling by remember { mutableStateOf(false) }

    LaunchedEffect(isNearBottom, isAutoScrolling) {
        if (isNearBottom) {
            autoScrollEnabled = true
        } else if (!isAutoScrolling) {
            autoScrollEnabled = false
        }
    }

    LaunchedEffect(
        state.messages.size,
        state.activeRun.streamedText.length,
        state.activeRun.tools.size,
        state.activeRun.pendingApproval,
        state.activeRun.pendingClarify,
        showLiveTurn,
    ) {
        if (autoScrollEnabled && totalItems > 0) {
            isAutoScrolling = true
            try {
                listState.animateScrollToItem(totalItems - 1)
            } finally {
                isAutoScrolling = false
            }
        }
    }

    val showJumpToBottom = !isNearBottom && !isAutoScrolling && totalItems > 0

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = state.sessionTitle.ifBlank { "Hermes Session" },
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        ChatStatusSubtitle(
                            state = state,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = onRefreshTranscript) {
                        Icon(Icons.Default.Refresh, contentDescription = "Sync transcript")
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding(),
        ) {
            if (state.isRefreshingTranscript || state.activeRun.phase == RunPhase.RECONNECTING) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            val combinedError = state.activeRun.errorMessage ?: state.transcriptError
            combinedError?.let { error ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = error,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onDismissErrors) {
                            Text("Dismiss")
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(
                        items = state.messages,
                        key = { it.id },
                    ) { msg ->
                        MessageRow(
                            message = msg,
                            onRetryFailed = { onRetryFailedMessage(msg) },
                            onClearFailed = { onClearFailedMessage(msg.id) },
                        )
                    }

                    if (showLiveTurn) {
                        item(key = "live-active-run") {
                            LiveRunCard(
                                run = state.activeRun,
                                onSelectApprovalChoice = onSelectApprovalChoice,
                                onClarify = onSubmitClarify,
                                onSkipClarify = onSkipClarify,
                                onContinue = onContinueRun,
                            )
                        }
                    }
                }

                if (showJumpToBottom) {
                    Surface(
                        onClick = {
                            autoScrollEnabled = true
                            coroutineScope.launch {
                                if (totalItems > 0) {
                                    isAutoScrolling = true
                                    try {
                                        listState.animateScrollToItem(totalItems - 1)
                                    } finally {
                                        isAutoScrolling = false
                                    }
                                }
                            }
                        },
                        shape = RoundedCornerShape(20.dp),
                        shadowElevation = 6.dp,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 12.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Default.ArrowDownward,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "New messages",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }

            ComposerBar(
                draftText = state.draftText,
                isActive = state.activeRun.isActive,
                supportsSteer = state.supportsSteer,
                onDraftChanged = onDraftChanged,
                onSend = onSendMessage,
                onSteer = onSteerRun,
                onStop = onStopRun,
            )
        }
    }
}

@Composable
private fun ChatStatusSubtitle(state: ChatUiState) {
    val phase = state.activeRun.phase
    when (phase) {
        RunPhase.STREAMING, RunPhase.SUBMITTING, RunPhase.WAITING_APPROVAL, RunPhase.WAITING_CLARIFY -> {
            val infiniteTransition = rememberInfiniteTransition(label = "streaming-dot")
            val dotAlpha by infiniteTransition.animateFloat(
                initialValue = 0.35f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 700),
                    repeatMode = RepeatMode.Reverse,
                ),
                label = "dot-alpha",
            )
            val label = when (phase) {
                RunPhase.SUBMITTING -> "Starting run..."
                RunPhase.WAITING_APPROVAL -> "Waiting for approval..."
                RunPhase.WAITING_CLARIFY -> "Waiting for reply..."
                else -> "Streaming response..."
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = dotAlpha)),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        RunPhase.RECONNECTING -> {
            Text(
                text = "Reconnecting stream...",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        RunPhase.STOPPING -> {
            Text(
                text = "Stopping run...",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        else -> {
            val modelLabel = state.sessionModel?.takeIf { it.isNotBlank() } ?: "Hermes"
            Text(
                text = "${state.sessionMessageCount} msgs · $modelLabel",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ComposerBar(
    draftText: String,
    isActive: Boolean,
    supportsSteer: Boolean,
    onDraftChanged: (String) -> Unit,
    onSend: () -> Unit,
    onSteer: () -> Unit,
    onStop: () -> Unit,
) {
    val inputEnabled = !isActive || supportsSteer
    val placeholder = when {
        isActive && supportsSteer -> "Steer agent mid-turn..."
        isActive -> "Run in progress..."
        else -> "Message Hermes..."
    }

    Surface(
        tonalElevation = 3.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            OutlinedTextField(
                value = draftText,
                onValueChange = onDraftChanged,
                placeholder = { Text(placeholder) },
                maxLines = 5,
                enabled = inputEnabled,
                modifier = Modifier.weight(1f),
            )

            if (isActive) {
                if (supportsSteer) {
                    FilledTonalIconButton(
                        onClick = onSteer,
                        enabled = draftText.isNotBlank(),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Directions,
                            contentDescription = "Steer",
                            tint = if (draftText.isNotBlank()) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }

                FilledIconButton(
                    onClick = onStop,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Icon(Icons.Default.Stop, contentDescription = "Stop run")
                }
            } else {
                FilledIconButton(
                    onClick = onSend,
                    enabled = draftText.isNotBlank(),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
                }
            }
        }
    }
}

@Composable
private fun MessageRow(
    message: MessageEntity,
    onRetryFailed: () -> Unit,
    onClearFailed: () -> Unit,
) {
    if (message.role == "tool") {
        val status = if (message.runStatus == "failed" || message.displayKind == "error") {
            ToolStatus.FAILED
        } else {
            ToolStatus.COMPLETED
        }
        ToolTimelineCard(
            item = ToolTimelineItem(
                id = message.id,
                tool = message.toolName?.takeIf { it.isNotBlank() } ?: "tool",
                status = status,
                preview = message.content.ifBlank { "[empty]" },
            ),
        )
        return
    }

    val isUser = message.role == "user"
    val isFailedLocal = isUser && message.id.startsWith("local-user-") && message.runStatus == "failed"

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Column(
            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.widthIn(max = 340.dp),
        ) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = if (isUser) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                } else {
                    MaterialTheme.colorScheme.surface
                },
                tonalElevation = if (isUser) 0.dp else 1.dp,
            ) {
                Box(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    if (isUser) {
                        Text(
                            text = message.content.ifBlank { "[empty]" },
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    } else {
                        MarkdownContent(
                            markdown = message.content.ifBlank { "[empty]" },
                        )
                    }
                }
            }

            if (isFailedLocal) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "Failed to send",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    TextButton(onClick = onRetryFailed) {
                        Text("Retry")
                    }
                    TextButton(onClick = onClearFailed) {
                        Text("Clear")
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveRunCard(
    run: ActiveRunState,
    onSelectApprovalChoice: (String) -> Unit,
    onClarify: (String) -> Unit,
    onSkipClarify: () -> Unit,
    onContinue: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        run.tools.forEach { tool ->
            ToolTimelineCard(item = tool)
        }

        run.pendingApproval?.let { approval ->
            ApprovalDecisionCard(
                approval = approval,
                onSelectChoice = onSelectApprovalChoice,
                submittingChoice = run.submittingApprovalChoice,
            )
        }

        run.pendingClarify?.let { clarify ->
            ClarifyDecisionCard(
                clarify = clarify,
                onSubmitAnswer = onClarify,
                onSkip = onSkipClarify,
                isSubmitting = run.isSubmittingClarify,
            )
        }

        if (run.interimText.isNotBlank() && run.streamedText.isBlank() && run.phase != RunPhase.COMPLETED) {
            Text(
                text = run.interimText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        val isIncomplete = run.phase == RunPhase.INCOMPLETE ||
            run.isIncompleteBudgetExhausted ||
            (!run.incompleteReason.isNullOrBlank() && run.phase != RunPhase.COMPLETED)

        // Once a run has finished, the refreshed transcript owns the assistant bubble: rendering
        // run.streamedText here too would duplicate the persisted message (and, for tool-using
        // runs, the tool timeline) straight below it.
        val showLiveBubble = run.phase != RunPhase.COMPLETED &&
            (run.streamedText.isNotBlank() ||
                run.phase == RunPhase.SUBMITTING ||
                run.phase == RunPhase.STOPPING)
        val showStatusTag = run.phase == RunPhase.SUBMITTING ||
            run.phase == RunPhase.STOPPING ||
            run.phase == RunPhase.RECONNECTING ||
            run.phase == RunPhase.CANCELLED

        if (isIncomplete) {
            PartialBudgetExhaustedBanner(
                partialOutput = run.streamedText,
                reason = run.incompleteReason,
                onContinue = onContinue,
            )
        } else if (showLiveBubble || showStatusTag) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val statusTag = when (run.phase) {
                        RunPhase.SUBMITTING -> "Starting run..."
                        RunPhase.STOPPING -> "Stopping..."
                        RunPhase.RECONNECTING -> "Reconnecting stream..."
                        RunPhase.CANCELLED -> "Cancelled"
                        else -> null
                    }
                    statusTag?.let { tag ->
                        Text(
                            text = tag,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (run.streamedText.isNotBlank()) {
                        MarkdownContent(markdown = run.streamedText)
                    }
                }
            }
        }
    }
}

@Composable
private fun PartialBudgetExhaustedBanner(
    partialOutput: String,
    reason: String?,
    onContinue: () -> Unit,
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val containerColor = if (isDark) AmberBannerDarkBg else AmberBannerLightBg

    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.dp, AmberBannerBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = "Partial answer",
                    tint = AmberBannerBorder,
                    modifier = Modifier.size(20.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Turn limit reached · Partial answer preserved",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    reason?.takeIf { it.isNotBlank() }?.let { r ->
                        Text(
                            text = r,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (partialOutput.isNotBlank()) {
                MarkdownContent(markdown = partialOutput)
            }

            Button(
                onClick = onContinue,
                modifier = Modifier.defaultMinSize(minHeight = 44.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Continue",
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
        }
    }
}