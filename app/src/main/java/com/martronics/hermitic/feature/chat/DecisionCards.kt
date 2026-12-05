package com.martronics.hermitic.feature.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.martronics.hermitic.core.data.PendingApproval
import com.martronics.hermitic.core.data.PendingClarify

@Composable
fun ApprovalDecisionCard(
    approval: PendingApproval,
    onSelectChoice: (String) -> Unit,
    submittingChoice: String? = null,
    modifier: Modifier = Modifier,
) {
    val choices = remember(approval.requestId, approval.executionGeneration, approval.choices) {
        approval.choices.ifEmpty { listOf("once", "session", "deny") }
    }
    var localSubmitting by remember(approval.requestId, approval.executionGeneration) {
        mutableStateOf<String?>(null)
    }
    val activeChoice = submittingChoice ?: localSubmitting
    val isSubmitting = activeChoice != null
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.primary,
        ),
        modifier = modifier.fillMaxWidth(),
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
                    imageVector = Icons.Default.Shield,
                    contentDescription = "Approval required",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "Approval Required",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                )
                approval.tool?.takeIf { it.isNotBlank() }?.let { toolName ->
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Text(
                            text = toolName,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            val bodyDescription = approval.description?.takeIf { it.isNotBlank() }
                ?: approval.summary?.takeIf { it.isNotBlank() }
            bodyDescription?.let { desc ->
                Text(
                    text = desc,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            val commandText = approval.command?.takeIf { it.isNotBlank() }
                ?: approval.edit?.takeIf { it.isNotBlank() }
            commandText?.let { cmd ->
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (isDark) CodeContainerDark else CodeContainerLight,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = cmd,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(8.dp),
                    )
                }
            }

            val rows = when {
                choices.size <= 3 -> listOf(choices)
                else -> choices.chunked(2)
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                rows.forEach { rowChoices ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowChoices.forEach { rawChoice ->
                            val isBusyThis = activeChoice?.equals(rawChoice, ignoreCase = true) == true
                            ApprovalChoiceButton(
                                rawChoice = rawChoice,
                                enabled = !isSubmitting,
                                isBusy = isBusyThis,
                                onClick = {
                                    localSubmitting = rawChoice
                                    onSelectChoice(rawChoice)
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (rowChoices.size == 1 && rows.size > 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ApprovalChoiceButton(
    rawChoice: String,
    enabled: Boolean,
    isBusy: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val norm = rawChoice.trim().lowercase()
    val label = when (norm) {
        "once" -> "Once"
        "session" -> "Session"
        "always" -> "Always"
        "deny" -> "Deny"
        "allow" -> "Allow"
        else -> rawChoice.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
    }
    val btnModifier = modifier.defaultMinSize(minHeight = 44.dp)

    when {
        norm == "once" || norm == "allow" -> {
            Button(
                onClick = onClick,
                enabled = enabled,
                modifier = btnModifier,
            ) {
                ChoiceButtonLabel(label = label, isBusy = isBusy)
            }
        }
        norm == "deny" || norm == "reject" -> {
            OutlinedButton(
                onClick = onClick,
                enabled = enabled,
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
                border = BorderStroke(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.5f),
                ),
                modifier = btnModifier,
            ) {
                ChoiceButtonLabel(label = label, isBusy = isBusy)
            }
        }
        else -> {
            OutlinedButton(
                onClick = onClick,
                enabled = enabled,
                border = BorderStroke(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outline,
                ),
                modifier = btnModifier,
            ) {
                ChoiceButtonLabel(label = label, isBusy = isBusy)
            }
        }
    }
}

@Composable
private fun ChoiceButtonLabel(label: String, isBusy: Boolean) {
    if (isBusy) {
        CircularProgressIndicator(
            modifier = Modifier.size(16.dp),
            strokeWidth = 2.dp,
        )
    } else {
        Text(text = label, maxLines = 1)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClarifyDecisionCard(
    clarify: PendingClarify,
    onSubmitAnswer: (String) -> Unit,
    onSkip: (() -> Unit)? = null,
    isSubmitting: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var freeText by remember(clarify.requestId, clarify.executionGeneration) { mutableStateOf("") }
    var selectedChoices by remember(clarify.requestId, clarify.executionGeneration) {
        mutableStateOf(emptySet<String>())
    }
    var localSubmitting by remember(clarify.requestId, clarify.executionGeneration) {
        mutableStateOf(false)
    }
    val busy = isSubmitting || localSubmitting

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.secondary,
        ),
        modifier = modifier.fillMaxWidth(),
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
                    imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                    contentDescription = "Clarification requested",
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "Agent Clarification",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                )
            }

            Text(
                text = clarify.question,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = MaterialTheme.colorScheme.onSurface,
            )

            if (clarify.choices.isNotEmpty()) {
                if (clarify.multiSelect) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        clarify.choices.forEach { choice ->
                            val selected = choice in selectedChoices
                            FilterChip(
                                selected = selected,
                                enabled = !busy,
                                onClick = {
                                    selectedChoices = if (selected) {
                                        selectedChoices - choice
                                    } else {
                                        selectedChoices + choice
                                    }
                                },
                                leadingIcon = if (selected) {
                                    {
                                        Icon(
                                            imageVector = Icons.Default.Done,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                } else {
                                    null
                                },
                                label = { Text(choice) },
                                modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                            )
                        }
                    }

                    Button(
                        onClick = {
                            if (selectedChoices.isNotEmpty()) {
                                localSubmitting = true
                                val ordered = clarify.choices.filter { it in selectedChoices }
                                onSubmitAnswer(ordered.joinToString(", "))
                            }
                        },
                        enabled = !busy && selectedChoices.isNotEmpty(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 44.dp),
                    ) {
                        if (busy) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Text("Submit (${selectedChoices.size})")
                        }
                    }
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        clarify.choices.forEach { choice ->
                            SuggestionChip(
                                enabled = !busy,
                                onClick = {
                                    localSubmitting = true
                                    onSubmitAnswer(choice)
                                },
                                label = { Text(choice) },
                                modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = freeText,
                    onValueChange = { freeText = it },
                    placeholder = { Text("Or type a reply...") },
                    enabled = !busy,
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = {
                        val trimmed = freeText.trim()
                        if (trimmed.isNotEmpty()) {
                            localSubmitting = true
                            onSubmitAnswer(trimmed)
                        }
                    },
                    enabled = !busy && freeText.isNotBlank(),
                    modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                ) {
                    Text("Reply")
                }
            }

            if (onSkip != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        onClick = {
                            localSubmitting = true
                            onSkip()
                        },
                        enabled = !busy,
                        modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                    ) {
                        Text("Skip")
                    }
                }
            }
        }
    }
}
