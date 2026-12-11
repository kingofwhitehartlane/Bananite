package ir.mums.stufood.ui.screens.reservation.newmenu

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material3.Text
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
import ir.mums.stufood.data.reservation.WeekMath
import ir.mums.stufood.ui.components.DropdownField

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

    Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (dimmed && status != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LoadingDots(dotSize = 5.dp)
                MultiScriptText(status, style = MaterialTheme.typography.bodySmall)
            }
        }

        // ---- Meal + week navigation ----
        Card(modifier = Modifier.fillMaxWidth(), elevation = CardDefaults.cardElevation(4.dp)) {
            Column(modifier = Modifier.padding(16.dp).animateContentSize()) {
                Text("Meal & week", style = MaterialTheme.typography.titleLarge)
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
                        Text(text = "Previous week", maxLines = 1, softWrap = false)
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
                        Text(text = "Next week", maxLines = 1, softWrap = false)
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Default.ChevronRight, contentDescription = null)
                    }
                }
                Text(
                    WeekMath.jalaliRangeLabel(state.weekStart),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
                )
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

        // ---- Per-day cards ----
        val mealSelected = state.mealId != 0
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
