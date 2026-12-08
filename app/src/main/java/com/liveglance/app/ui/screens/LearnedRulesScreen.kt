package com.liveglance.app.ui.screens

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.liveglance.app.R
import com.liveglance.app.core.data.WatchedAppCategory
import com.liveglance.app.ui.components.ExpressiveFilterChip
import com.liveglance.app.ui.components.ExpressiveGroupedRow
import com.liveglance.app.ui.components.ExpressiveSearchBar
import com.liveglance.app.ui.components.ExpressiveSwitch
import com.liveglance.app.ui.components.GlanceIcons
import com.liveglance.app.ui.components.GroupPosition
import com.liveglance.app.ui.model.NotificationRuleUi
import com.liveglance.app.ui.theme.glanceCardBackground

/** Verdict / category filter chips for the Learned rules list. */
enum class LearnedRuleFilter(@param:StringRes val labelRes: Int) {
    ALL(R.string.learned_rules_filter_all),
    LIVE(R.string.learned_rules_filter_live),
    IGNORED(R.string.learned_rules_filter_ignored),
    FOOD(R.string.sandbox_mode_food),
    PACKAGE(R.string.sandbox_mode_package),
    AIRLINE(R.string.sandbox_mode_airline);

    fun accepts(rule: NotificationRuleUi): Boolean = when (this) {
        ALL -> true
        LIVE -> rule.isLiveUpdate
        IGNORED -> !rule.isLiveUpdate
        FOOD -> rule.category == WatchedAppCategory.FOOD
        PACKAGE -> rule.category == WatchedAppCategory.PACKAGE
        AIRLINE -> rule.category == WatchedAppCategory.AIRLINE
    }
}

/** Applies the chip [filter] and a case-insensitive [query] over app, package, stage and template text. */
fun filterLearnedRules(rules: List<NotificationRuleUi>, filter: LearnedRuleFilter, query: String): List<NotificationRuleUi> {
    val needle = query.trim()
    return rules.filter { rule ->
        filter.accepts(rule) && (
            needle.isEmpty() ||
                listOf(rule.appName, rule.packageName, rule.stage, rule.titleTemplate, rule.bodyTemplate)
                    .any { it.contains(needle, ignoreCase = true) }
            )
    }
}

@Composable
fun LearnedRulesScreen(
    rules: List<NotificationRuleUi>,
    ruleCacheEnabled: Boolean,
    onToggleRuleCache: (Boolean) -> Unit,
    onToggleRule: (Long, Boolean) -> Unit,
    onDeleteRule: (Long) -> Unit,
    onClearAll: () -> Unit,
    onBack: () -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(LearnedRuleFilter.ALL) }
    var expandedId by rememberSaveable { mutableStateOf<Long?>(null) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    val visible = remember(rules, filter, query) { filterLearnedRules(rules, filter, query) }
    val totalHits = remember(rules) { rules.sumOf { it.hitCount }.coerceAtMost(Int.MAX_VALUE.toLong()).toInt() }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.learned_rules_clear_dialog_title)) },
            text = { Text(stringResource(R.string.learned_rules_clear_dialog_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    onClearAll()
                }) { Text(stringResource(R.string.action_clear)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    PredictiveBackDetailScaffold(title = stringResource(R.string.learned_rules_title), onBack = onBack) { contentPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            item(key = "summary", contentType = "summary") {
                RuleCacheSummaryCard(
                    ruleCount = rules.size,
                    totalHits = totalHits,
                    ruleCacheEnabled = ruleCacheEnabled,
                    onToggleRuleCache = onToggleRuleCache,
                    onClearAll = { confirmClear = true }
                )
            }
            item(key = "search", contentType = "search_bar") {
                ExpressiveSearchBar(
                    query = query,
                    onQueryChange = { query = it },
                    placeholder = stringResource(R.string.learned_rules_search_placeholder)
                )
            }
            item(key = "filters", contentType = "chips") {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LearnedRuleFilter.entries.forEach { option ->
                        ExpressiveFilterChip(
                            label = stringResource(option.labelRes),
                            selected = filter == option,
                            onClick = { filter = option }
                        )
                    }
                }
            }
            if (visible.isEmpty()) {
                item(key = "empty", contentType = "row") {
                    ExpressiveGroupedRow(
                        position = GroupPosition.SINGLE,
                        title = stringResource(
                            if (rules.isEmpty()) R.string.learned_rules_empty_title else R.string.learned_rules_no_results
                        ),
                        subtitle = stringResource(R.string.learned_rules_empty_subtitle),
                        icon = GlanceIcons.AutoAwesome
                    )
                }
            }
            items(count = visible.size, key = { visible[it].id }, contentType = { "rule" }) { idx ->
                val rule = visible[idx]
                LearnedRuleCard(
                    rule = rule,
                    expanded = expandedId == rule.id,
                    onToggleExpanded = { expandedId = if (expandedId == rule.id) null else rule.id },
                    onToggleEnabled = { enabled -> onToggleRule(rule.id, enabled) },
                    onDelete = { onDeleteRule(rule.id) }
                )
            }
        }
    }
}

@Composable
private fun RuleCacheSummaryCard(
    ruleCount: Int,
    totalHits: Int,
    ruleCacheEnabled: Boolean,
    onToggleRuleCache: (Boolean) -> Unit,
    onClearAll: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = glanceCardBackground(),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = GlanceIcons.Timer,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = pluralStringResource(R.plurals.learned_rules_count, ruleCount, ruleCount),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = pluralStringResource(R.plurals.learned_rules_total_hits, totalHits, totalHits),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.learned_rules_cache_toggle),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f)
                )
                ExpressiveSwitch(checked = ruleCacheEnabled, onCheckedChange = onToggleRuleCache)
            }
            OutlinedButton(
                onClick = onClearAll,
                enabled = ruleCount > 0,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(GlanceIcons.DeleteOutline, contentDescription = null)
                Text(
                    text = stringResource(R.string.learned_rules_clear_all),
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun LearnedRuleCard(
    rule: NotificationRuleUi,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onDelete: () -> Unit
) {
    val verdict = if (rule.isLiveUpdate) {
        stringResource(R.string.learned_rules_verdict_live, rule.stage)
    } else {
        stringResource(R.string.learned_rules_verdict_ignored)
    }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (rule.enabled) glanceCardBackground() else MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onToggleExpanded)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = rule.appName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = verdict,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (rule.isLiveUpdate) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
                    )
                }
                if (rule.isSandbox) RuleBadge(stringResource(R.string.learned_rules_badge_sandbox))
                RuleBadge(pluralStringResource(R.plurals.learned_rules_hit_badge, rule.hitCountInt, rule.hitCountInt))
            }
            Text(
                text = rule.bodyTemplate.ifBlank { rule.titleTemplate },
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
                maxLines = if (expanded) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis
            )
            if (rule.bodyTemplate.isNotBlank() && !rule.titleTemplate.equals(rule.appName, ignoreCase = true)) {
                Text(
                    text = stringResource(R.string.learned_rules_title_pattern, rule.titleTemplate),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            AnimatedVisibility(visible = expanded) {
                LearnedRuleDetails(rule = rule, onToggleEnabled = onToggleEnabled, onDelete = onDelete)
            }
        }
    }
}

@Composable
private fun LearnedRuleDetails(
    rule: NotificationRuleUi,
    onToggleEnabled: (Boolean) -> Unit,
    onDelete: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val details = buildList {
            add(stringResource(if (rule.isAiTemplate) R.string.learned_rules_source_ai else R.string.learned_rules_source_auto))
            if (rule.modelId.isNotBlank()) add(stringResource(R.string.learned_rules_model, rule.modelId))
            if (rule.channelId.isNotBlank()) add(stringResource(R.string.learned_rules_channel, rule.channelId))
        }
        Text(
            text = details.joinToString(separator = stringResource(R.string.dot_separator)),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        val sample = listOf(rule.sampleTitle, rule.sampleBody).filter { it.isNotBlank() }.joinToString("\n")
        if (sample.isNotBlank()) {
            Text(
                text = stringResource(R.string.learned_rules_sample, sample),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.learned_rules_rule_enabled),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f)
            )
            ExpressiveSwitch(checked = rule.enabled, onCheckedChange = onToggleEnabled)
            IconButton(onClick = onDelete) {
                Icon(GlanceIcons.DeleteOutline, contentDescription = stringResource(R.string.learned_rules_delete))
            }
        }
    }
}

@Composable
private fun RuleBadge(text: String) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

private val NotificationRuleUi.hitCountInt: Int
    get() = hitCount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
