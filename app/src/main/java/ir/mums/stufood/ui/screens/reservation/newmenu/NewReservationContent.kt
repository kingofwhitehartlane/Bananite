package ir.mums.stufood.ui.screens.reservation.newmenu

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.alpha
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ir.mums.stufood.ui.components.LoadingDots
import ir.mums.stufood.ui.components.MultiScriptText
import ir.mums.stufood.ui.components.HapticType
import androidx.compose.material.icons.filled.History
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import ir.mums.stufood.data.reservation.WeekMath
import ir.mums.stufood.ui.components.DropdownField
import ir.mums.stufood.ui.theme.AppFontFamily

@Composable
internal fun NewReservationContent(
    state: NewReservationUiState,
    dimmed: Boolean,
    busyDayIndex: Int?,
    status: String?,
    vm: NewReservationViewModel,
    bounceParams: NewBounceParams,
    haptic: (HapticType) -> Unit,
    onSwitchToOldMenu: (() -> Unit)?
) {
    // Any postback in flight — page-wide or single-day — disables the day-level
    // controls so two postbacks can never race each other, even though only the
    // specific busy day shows a visible spinner.
    val controlsEnabled = !dimmed && busyDayIndex == null

    // Keeps the last status text on screen while the status line animates out.
    var lastStatus by remember { mutableStateOf("") }
    LaunchedEffect(status) { if (status != null) lastStatus = status }

    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        // Status line slides in/out instead of popping and shoving the cards down.
        AnimatedVisibility(
            visible = dimmed && status != null,
            enter = fadeIn(tween(180)) + expandVertically(tween(220)),
            exit = fadeOut(tween(120)) + shrinkVertically(tween(180))
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LoadingDots(dotSize = 5.dp)
                MultiScriptText(status ?: lastStatus, style = MaterialTheme.typography.bodySmall)
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // ---- Meal + week navigation ----
        Card(modifier = Modifier.fillMaxWidth(), elevation = CardDefaults.cardElevation(4.dp)) {
            Column(modifier = Modifier.padding(16.dp).animateContentSize()) {
                // Title on the left, the week range in a thin grey pill on the right (always, any locale).
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "Meal & week",
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        // The range slides in the direction you navigated.
                        Surface(
                            shape = CircleShape,
                            color = Color.Transparent,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            AnimatedContent(
                                targetState = state.weekStart,
                                transitionSpec = {
                                    val dir = if (targetState.isAfter(initialState)) 1 else -1
                                    (slideInHorizontally(tween(260)) { w -> w * dir / 3 } + fadeIn(tween(260)))
                                        .togetherWith(slideOutHorizontally(tween(260)) { w -> -w * dir / 3 } + fadeOut(tween(120)))
                                },
                                label = "weekRange"
                            ) { weekStart ->
                                Text(
                                    WeekMath.jalaliRangeLabel(weekStart),
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = AppFontFamily),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                )
                            }
                    }
                }
                }
                Spacer(Modifier.height(12.dp))

                if (state.meals.isNotEmpty()) {
                    val mealOptions = remember(state.meals) { state.meals.map { it.name to it.id.toString() } }
                    DropdownField(
                        label = "Meal",
                        options = mealOptions,
                        selectedValue = state.mealId.toString(),
                        enabled = controlsEnabled,
                        onSelected = { id -> id.toIntOrNull()?.let(vm::selectMeal) },
                        haptic = haptic
                    )
                    Spacer(Modifier.height(12.dp))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { 
                            haptic(HapticType.CLICK)
                            vm.previousWeek() 
                        },
                        enabled = controlsEnabled,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Icon(Icons.Default.ChevronLeft, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text(text = "Previous week", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }

                    OutlinedButton(
                        onClick = { 
                            haptic(HapticType.CLICK)
                            vm.nextWeek() 
                        },
                        enabled = controlsEnabled,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Text(text = "Next week", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Default.ChevronRight, contentDescription = null)
                    }
                }
                AnimatedVisibility(
                    visible = !state.isCurrentWeek,
                    enter = fadeIn(tween(180)) + expandVertically(tween(220)),
                    exit = fadeOut(tween(120)) + shrinkVertically(tween(180))
                ) {
                    Column {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                haptic(HapticType.CLICK)
                                vm.currentWeek()
                            },
                            enabled = controlsEnabled,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.CalendarToday, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Jump to today")
                        }
                    }
                }
            }
        }

        // ---- Per-day cards ----
        val mealSelected = state.mealId != 0
        val listAlpha by animateFloatAsState(if (dimmed) 0.55f else 1f, tween(200), label = "listDim")
        Column(modifier = Modifier.alpha(listAlpha), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            state.days.forEachIndexed { index, day ->
                val entryState = remember(day.index, day.day.date) {
                    MutableTransitionState(false).apply { targetState = true }
                }
                AnimatedVisibility(
                    visibleState = entryState,
                    enter = fadeIn(tween(320, delayMillis = index * 50)) +
                        slideInVertically(tween(320, delayMillis = index * 50)) { h -> h / 6 }
                ) {
                    NewDayCard(
                        day = day,
                        enabled = controlsEnabled,
                        isBusy = busyDayIndex == day.index,
                        mealSelected = mealSelected,
                        vm = vm,
                        bounceParams = bounceParams,
                        haptic = haptic
                    )
                }
            }
            if (state.days.isEmpty()) {
                Text(
                    "No days found on this page.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }

        // ---- Week summary (new menu only) ----
        if (state.days.isNotEmpty()) {
            NewWeekSummaryCard(state.summary)
        }

        // ---- Switch to the old menu: the very last thing on the page ----
        if (onSwitchToOldMenu != null) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        haptic(HapticType.CLICK)
                        onSwitchToOldMenu()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Switch to the old reservation menu")
                }
                Text(
                    "Uses the old site pages and requests.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        }
    }
}
