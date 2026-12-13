package ir.mums.stufood.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Handshake
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import ir.mums.stufood.data.history.FoodHistoryEntry
import ir.mums.stufood.data.history.FoodHistoryUser
import ir.mums.stufood.data.history.FoodState
import ir.mums.stufood.ui.components.DropdownField
import ir.mums.stufood.ui.components.HapticType
import ir.mums.stufood.ui.components.LoadingDots
import ir.mums.stufood.ui.components.MultiScriptText
import ir.mums.stufood.ui.components.rememberHapticFeedback

private val DateColumnWidth = 64.dp
private val StatusColumnWidth = 92.dp

/**
 * Settings → Food History: every meal the app has saved for the tracked student, as a
 * right-to-left table (the data is the site's, always Persian), grouped by Jalali month,
 * with a dropdown for the meal when more than one is stored.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FoodHistoryScreen(
    onBack: () -> Unit,
    vm: FoodHistoryViewModel = viewModel()
) {
    val ui by vm.ui.collectAsState()
    val hapticEnabled by vm.hapticFeedbackEnabled.collectAsState()
    val animate by vm.animationsEnabled.collectAsState()
    val haptic = rememberHapticFeedback(enabled = hapticEnabled)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Food History") },
                navigationIcon = {
                    IconButton(onClick = {
                        haptic(HapticType.CLICK)
                        onBack()
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { padding ->
        val phase = when (ui) {
            HistoryUi.Loading -> 0
            HistoryUi.Empty -> 1
            is HistoryUi.Content -> 2
        }
        AnimatedContent(
            targetState = phase,
            modifier = Modifier.fillMaxSize().padding(padding),
            transitionSpec = {
                if (animate) fadeIn(tween(220)) togetherWith fadeOut(tween(120))
                else EnterTransition.None togetherWith ExitTransition.None
            },
            label = "historyPhase"
        ) { p ->
            when (p) {
                0 -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingDots() }
                1 -> EmptyHistory()
                else -> (ui as? HistoryUi.Content)?.let { content ->
                    HistoryContent(content, animate, haptic, onSelectMeal = vm::selectMeal)
                }
            }
        }
    }
}

@Composable
private fun HistoryContent(
    content: HistoryUi.Content,
    animate: Boolean,
    haptic: (HapticType) -> Unit,
    onSelectMeal: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "profile") {
            StaggeredEntry(index = 0, animate = animate) {
                ProfileCard(content.user, content.stats)
            }
        }

        if (content.meals.size > 1) {
            item(key = "meal") {
                StaggeredEntry(index = 1, animate = animate) {
                    Card(modifier = Modifier.fillMaxWidth(), elevation = CardDefaults.cardElevation(4.dp)) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            DropdownField(
                                label = "Meal",
                                options = content.meals.map { it.name to it.key },
                                selectedValue = content.selectedMeal,
                                enabled = true,
                                onSelected = onSelectMeal,
                                haptic = haptic
                            )
                        }
                    }
                }
            }
        }

        // The key includes the meal, so switching meals plays the entry animation again.
        itemsIndexed(content.months, key = { _, month -> "${content.selectedMeal}|${month.key}" }) { index, month ->
            StaggeredEntry(index = index + 2, animate = animate) {
                MonthCard(month)
            }
        }

        item(key = "footer") {
            Text(
                "Saved on this device only. It is updated whenever you open Reserve Food.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
            )
        }
    }
}

/** Fades and slides in, a little later for each index (the same entrance the day cards use). */
@Composable
private fun StaggeredEntry(index: Int, animate: Boolean, content: @Composable () -> Unit) {
    // Lazy list items forget `remember` when scrolled away; this flag survives, so a card that
    // already entered does not animate in again every time it scrolls back into view.
    var played by rememberSaveable { mutableStateOf(false) }
    val visible = remember { MutableTransitionState(played || !animate).apply { targetState = true } }
    LaunchedEffect(Unit) { played = true }
    val delay = index.coerceAtMost(6) * 50
    AnimatedVisibility(
        visibleState = visible,
        enter = if (animate) {
            fadeIn(tween(320, delayMillis = delay)) +
                slideInVertically(tween(320, delayMillis = delay)) { h -> h / 6 }
        } else EnterTransition.None
    ) { content() }
}

// ---------------------------------------------------------------------------------------
// Header card
// ---------------------------------------------------------------------------------------

@Composable
private fun ProfileCard(user: FoodHistoryUser?, stats: HistoryStats) {
    val onContainer = MaterialTheme.colorScheme.onPrimaryContainer
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    MultiScriptText(
                        user?.name ?: "Student",
                        style = MaterialTheme.typography.titleMedium,
                        color = onContainer
                    )
                    user?.id?.let {
                        Text(
                            "ID $it",
                            style = MaterialTheme.typography.bodySmall,
                            color = onContainer.copy(alpha = 0.75f)
                        )
                    }
                }
                user?.credit?.let {
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            it,
                            style = MaterialTheme.typography.titleLarge,
                            color = onContainer
                        )
                        Text(
                            "Last credit",
                            style = MaterialTheme.typography.labelSmall,
                            color = onContainer.copy(alpha = 0.75f)
                        )
                    }
                }
            }
            HorizontalDivider(color = onContainer.copy(alpha = 0.15f))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                StatCell("Meals", stats.total, onContainer)
                StatCell("Received", stats.received, onContainer)
                StatCell("Missed", stats.missed, onContainer)
            }
        }
    }
}

@Composable
private fun StatCell(label: String, value: Int, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        // The number rolls like the credit balance does.
        AnimatedContent(
            targetState = value,
            transitionSpec = {
                (slideInVertically(tween(220)) { h -> h / 2 } + fadeIn())
                    .togetherWith(slideOutVertically(tween(220)) { h -> -h / 2 } + fadeOut())
            },
            label = "statValue"
        ) { v ->
            Text(v.toString(), style = MaterialTheme.typography.headlineSmall, color = color)
        }
        Text(label, style = MaterialTheme.typography.labelMedium, color = color.copy(alpha = 0.75f))
    }
}

// ---------------------------------------------------------------------------------------
// The table
// ---------------------------------------------------------------------------------------

@Composable
private fun MonthCard(month: HistoryMonth) {
    Card(modifier = Modifier.fillMaxWidth(), elevation = CardDefaults.cardElevation(4.dp)) {
        // Right-to-left, like the day cards and the week summary: the data is the site's Persian.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MultiScriptText(month.title, style = MaterialTheme.typography.titleMedium)
                    MultiScriptText(
                        "${month.rows.size} وعده",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Column titles
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HeaderCell("روز", Modifier.width(DateColumnWidth))
                    HeaderCell("غذا", Modifier.weight(1f))
                    HeaderCell("وضعیت", Modifier.width(StatusColumnWidth), TextAlign.Center)
                }

                month.rows.forEachIndexed { index, row ->
                    if (index > 0) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                        )
                    }
                    HistoryRow(row)
                }
            }
        }
    }
}

@Composable
private fun HeaderCell(text: String, modifier: Modifier, align: TextAlign = TextAlign.Start) {
    MultiScriptText(
        text,
        modifier = modifier,
        style = MaterialTheme.typography.labelMedium.copy(textAlign = align),
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun HistoryRow(row: FoodHistoryEntry) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.width(DateColumnWidth)) {
            MultiScriptText(row.dayName, style = MaterialTheme.typography.titleSmall)
            // The month and year are on the card's title, so the row only needs "07/09".
            Text(
                row.date.drop(5),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            MultiScriptText(row.foodName, style = MaterialTheme.typography.bodyMedium)
            row.selfName?.let {
                MultiScriptText(
                    "سلف: $it",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (row.fromBuyFood) {
                Spacer(Modifier.size(2.dp))
                BoughtTag()
            }
        }
        Box(modifier = Modifier.width(StatusColumnWidth), contentAlignment = Alignment.Center) {
            FoodStateChip(row.state)
        }
    }
}

/** Same palette as the reservation screen's day-status badge, keyed on our own [FoodState]. */
@Composable
private fun FoodStateChip(state: FoodState) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.surface.luminance() < 0.5f
    val (container, content) = when (state) {
        FoodState.RECEIVED ->
            if (dark) Color(0xFF1F4D24) to Color(0xFFC8E6C9) else Color(0xFFC8E6C9) to Color(0xFF1B5E20)
        FoodState.NOT_RECEIVED -> scheme.errorContainer to scheme.onErrorContainer
        FoodState.RESERVED -> scheme.primaryContainer to scheme.onPrimaryContainer
        FoodState.ON_SALE -> scheme.tertiaryContainer to scheme.onTertiaryContainer
    }
    Surface(color = container, contentColor = content, shape = CircleShape) {
        MultiScriptText(
            state.label,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

/** Marks a meal that so far only came from the Buy Food page. */
@Composable
private fun BoughtTag() {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = CircleShape
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Handshake, contentDescription = null, modifier = Modifier.size(12.dp))
            MultiScriptText("خرید غذا", style = MaterialTheme.typography.labelSmall)
        }
    }
}

// ---------------------------------------------------------------------------------------
// Empty state
// ---------------------------------------------------------------------------------------

@Composable
private fun EmptyHistory() {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Default.History,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(64.dp).alpha(0.6f)
        )
        Spacer(Modifier.size(16.dp))
        Text("No food history yet", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.size(8.dp))
        Text(
            "Your reservations are saved here automatically when you open Reserve Food " +
                "while your login is remembered on this device (or the history ID set under " +
                "the Settings reset button matches the account).",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}
