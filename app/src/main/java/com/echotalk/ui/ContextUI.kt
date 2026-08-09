package com.echotalk.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.echotalk.context.ReasoningMode
import com.echotalk.data.TokenUsage
import com.echotalk.data.WarningLevel
import kotlinx.coroutines.launch

/**
 * Compact token usage indicator shown in the top bar or as a floating chip.
 */
@Composable
fun TokenUsageIndicator(
    usage: TokenUsage,
    onCompress: () -> Unit,
    modifier: Modifier = Modifier,
    alwaysClickable: Boolean = false,
) {
    val warningLevel = usage.getWarningLevel()
    val backgroundColor = when (warningLevel) {
        WarningLevel.CRITICAL -> MaterialTheme.colorScheme.error
        WarningLevel.HIGH -> MaterialTheme.colorScheme.errorContainer
        WarningLevel.MEDIUM -> MaterialTheme.colorScheme.tertiaryContainer
        WarningLevel.NORMAL -> MaterialTheme.colorScheme.surfaceVariant
    }
    
    val contentColor = when (warningLevel) {
        WarningLevel.CRITICAL -> MaterialTheme.colorScheme.onError
        WarningLevel.HIGH -> MaterialTheme.colorScheme.onErrorContainer
        WarningLevel.MEDIUM -> MaterialTheme.colorScheme.onTertiaryContainer
        WarningLevel.NORMAL -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val isClickable = alwaysClickable || warningLevel >= WarningLevel.HIGH

    Surface(
        modifier = modifier,
        color = backgroundColor,
        shape = RoundedCornerShape(16.dp),
        onClick = if (isClickable) onCompress else { {} }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = when (warningLevel) {
                    WarningLevel.CRITICAL -> Icons.Default.Warning
                    WarningLevel.HIGH -> Icons.Default.Warning
                    else -> Icons.Default.DataUsage
                },
                contentDescription = "Token usage",
                modifier = Modifier.size(16.dp),
                tint = contentColor,
            )
            
            Text(
                text = usage.formatShort(),
                style = MaterialTheme.typography.labelSmall,
                color = contentColor,
            )
            
            if (warningLevel >= WarningLevel.HIGH) {
                Icon(
                    imageVector = Icons.Default.Compress,
                    contentDescription = "Compress",
                    modifier = Modifier.size(16.dp),
                    tint = contentColor,
                )
            }
        }
    }
}

/**
 * Detailed token usage card shown in a dialog or bottom sheet.
 */
@Composable
fun TokenUsageCard(
    usage: TokenUsage,
    onCompress: () -> Unit,
    onDismiss: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Context Usage",
                    style = MaterialTheme.typography.titleMedium,
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, "Close")
                }
            }

            // Progress bar
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                LinearProgressIndicator(
                    progress = { usage.usagePercent.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = when (usage.getWarningLevel()) {
                        WarningLevel.CRITICAL -> MaterialTheme.colorScheme.error
                        WarningLevel.HIGH -> MaterialTheme.colorScheme.error
                        WarningLevel.MEDIUM -> MaterialTheme.colorScheme.tertiary
                        WarningLevel.NORMAL -> MaterialTheme.colorScheme.primary
                    },
                )
                Text(
                    text = usage.formatUsage(),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            Divider()

            // Breakdown
            TokenBreakdownRow("System Prompt", usage.systemPromptTokens)
            TokenBreakdownRow("Conversation", usage.historyTokens)
            TokenBreakdownRow("Messages", usage.messageCount)

            if (usage.getWarningLevel() >= WarningLevel.MEDIUM) {
                Divider()
                
                val warningText = when (usage.getWarningLevel()) {
                    WarningLevel.CRITICAL -> "Context is critically full! Compress now to continue."
                    WarningLevel.HIGH -> "Context is nearly full. Consider compressing soon."
                    WarningLevel.MEDIUM -> "Context usage is moderate. You may want to compress."
                    else -> ""
                }
                
                if (warningText.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.3f),
                                RoundedCornerShape(8.dp)
                            )
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            Icons.Default.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                        )
                        Text(
                            text = warningText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            // Action buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onCompress,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.Compress, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Compress Now")
                }
                
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Close")
                }
            }
        }
    }
}

@Composable
private fun TokenBreakdownRow(label: String, value: Int) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value.toString(),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/**
 * Reasoning mode selector for models that support it (o1, o3, deepseek-r1).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReasoningModeSelector(
    currentMode: ReasoningMode,
    availableModes: List<ReasoningMode>,
    onModeSelect: (ReasoningMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }

    // Only show if multiple modes are available
    if (availableModes.size <= 1) return

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        modifier = modifier,
    ) {
        Surface(
            modifier = Modifier.menuAnchor(),
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
            onClick = { expanded = true },
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Psychology,
                    contentDescription = "Reasoning mode",
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Text(
                    text = currentMode.displayName,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Icon(
                    imageVector = if (expanded) Icons.Default.ArrowDropUp else Icons.Default.ArrowDropDown,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }

        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            availableModes.forEach { mode ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(
                                text = mode.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = getModeDescription(mode),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    onClick = {
                        onModeSelect(mode)
                        expanded = false
                    },
                    leadingIcon = {
                        if (mode == currentMode) {
                            Icon(Icons.Default.Check, contentDescription = null)
                        }
                    },
                )
            }
        }
    }
}

private fun getModeDescription(mode: ReasoningMode): String = when (mode) {
    ReasoningMode.NORMAL -> "Standard response"
    ReasoningMode.LOW -> "Quick response, less thorough"
    ReasoningMode.MEDIUM -> "Balanced thinking"
    ReasoningMode.HIGH -> "Deep reasoning, slower"
    ReasoningMode.EXTENDED -> "Maximum reasoning depth"
}
