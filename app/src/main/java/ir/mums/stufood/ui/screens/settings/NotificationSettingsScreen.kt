package ir.mums.stufood.ui.screens.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.draw.rotate
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.EventBusy
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import ir.mums.stufood.data.DailyReminderKind
import ir.mums.stufood.service.DailyReminders
import ir.mums.stufood.service.LiveSupport
import ir.mums.stufood.service.WeeklyReminder
import ir.mums.stufood.data.UserPrefs
import ir.mums.stufood.ui.components.HapticType
import ir.mums.stufood.ui.components.MultiScriptText
import ir.mums.stufood.ui.components.WeekdayTimePickerDialog
import ir.mums.stufood.ui.components.NotificationSetup
import ir.mums.stufood.ui.components.rememberHapticFeedback
import ir.mums.stufood.ui.components.rememberNotificationSetup
import ir.mums.stufood.ui.components.DropdownField
import ir.mums.stufood.util.AppLinks
import ir.mums.stufood.util.JalaliCalendar
import java.util.Locale
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * Settings > Notifications. One section for now ("Buy food"); more sections can be added below it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationSettingsScreen(
    onBack: () -> Unit,
    scrollToBuyFood: Boolean = false,
    vm: NotificationSettingsViewModel = viewModel()
) {
    val context = LocalContext.current
    val background by vm.runInBackground.collectAsState()
    val liveSaved by vm.liveNotifications.collectAsState()
    val sound by vm.foodFoundSound.collectAsState()
    val weekEnabled by vm.weekReminderEnabled.collectAsState()
    val weekDay by vm.weekReminderDay.collectAsState()
    val weekHour by vm.weekReminderHour.collectAsState()
    val weekMinute by vm.weekReminderMinute.collectAsState()
    val weekMutedUntil by vm.weekReminderMutedUntil.collectAsState()
    val lowCreditOn by vm.lowCreditEnabled.collectAsState()
    var showWeekPicker by remember { mutableStateOf(false) }
    val hapticEnabled by vm.hapticFeedbackEnabled.collectAsState()
    val haptic = rememberHapticFeedback(enabled = hapticEnabled)
    val setup = rememberNotificationSetup()
    val muteAll by vm.muteAll.collectAsState()
    val animate = !vm.disableAllAnimations.collectAsState().value

    // Buy food is the last section, so "go to it" means scrolling to the end, once.
    val scrollState = rememberScrollState()
    var scrolled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (scrollToBuyFood && !scrolled) {
            delay(350) // let the screen fade in and the saved values arrive
            val end = snapshotFlow { scrollState.maxValue }.first { it in 1 until Int.MAX_VALUE }
            if (vm.disableAllAnimations.value) scrollState.scrollTo(end)
            else scrollState.animateScrollTo(end)
            scrolled = true
        }
    }

    val liveSupport = vm.liveSupport
    val live = liveSaved && liveSupport.supported

    val now = remember(weekMutedUntil, weekDay, weekHour, weekMinute) {
        System.currentTimeMillis()
    }

    val reminderMuted = weekEnabled && weekMutedUntil > now

    val reenableAt = remember(weekMutedUntil, weekDay, weekHour, weekMinute) {
        if (weekMutedUntil > now) {
            WeeklyReminder.nextTriggerMillis(
                day = weekDay,
                hour = weekHour,
                minute = weekMinute,
                fromMillis = weekMutedUntil
            )
        } else {
            0L
        }
    }

    val daysLeft = if (reenableAt > now) {
        TimeUnit.MILLISECONDS.toDays(reenableAt - now).toInt()
    } else {
        0
    }

    val daysLeftLabel = when {
        !reminderMuted -> null
        daysLeft <= 0 -> "less than a day left"
        daysLeft == 1 -> "1 day left"
        else -> "$daysLeft days left"
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Notifications") },
                navigationIcon = {
                    IconButton(onClick = { haptic(HapticType.CLICK); onBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(scrollState)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ---- Mute ----
            MuteCard(vm = vm, muteAll = muteAll, animate = animate, haptic = haptic)

            // ---- Section: Weekly reservation ----
            Text(
                "Weekly reservation",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp)
            )
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                ToggleRow(
                    icon = Icons.Default.EventAvailable,
                    title = "Reservation reminder",
                    subtitle = "A weekly reminder to reserve food for the whole week.",
                    checked = weekEnabled,
                    onCheckedChange = { on ->
                        haptic(HapticType.TICK)
                        vm.setWeekReminderEnabled(on)
                        if (on) setup.run(background = false, live = false) // asks for the permission if missing
                    }
                )
                if (weekEnabled && !setup.notificationsGranted) {
                    StatusLine("Notification permission is off, so the reminder can't show.", "Allow") {
                        setup.run(background = false, live = false)
                    }
                }
                Divider()
                ValueRow(
                    enabled = weekEnabled,
                    icon = Icons.Default.Schedule,
                    title = "Remind me on",
                    value = JalaliCalendar.weekdayNames[weekDay.coerceIn(0, 6)] +
                        String.format(Locale.US, " · %02d:%02d", weekHour, weekMinute),
                    onClick = { haptic(HapticType.CLICK); showWeekPicker = true }
                )
                Divider()

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    DropdownField(
                        label = "Mute reminders",
                        options = listOf(
                            "No mute" to "none",
                            "Mute for 1 week" to "1",
                            "Mute for 2 weeks" to "2",
                            "Mute for 3 weeks" to "3",
                            "Mute for 4 weeks" to "4",
                            "Mute for 5 weeks" to "5"
                        ),
                        selectedValue = if (reminderMuted) "Muted" else "none",
                        enabled = weekEnabled,
                        onSelected = { value ->
                            if (value == "none") {
                                vm.setWeekReminderMutedWeeks(0)
                            } else {
                                value.toIntOrNull()?.let { vm.setWeekReminderMutedWeeks(it) }
                            }
                        },
                        haptic = haptic
                    )
                }

                if (reminderMuted && reenableAt > 0 && daysLeftLabel != null) {
                    InfoLine("Auto-reopens on ${reminderDateLabel(reenableAt)} · $daysLeftLabel.")

                    TextButton(
                        onClick = {
                            haptic(HapticType.CLICK)
                            vm.setWeekReminderMutedWeeks(0)
                        },
                        modifier = Modifier.padding(start = 48.dp, bottom = 8.dp)
                    ) {
                        Text("Unmute now")
                    }
                }
            }

            // ---- Shared: weekends ----
            WeekendCard(vm = vm, haptic = haptic)

            DailyRemindersSection(vm = vm, animate = animate, haptic = haptic, setup = setup)

            // ---- Section: Credit ----
            Text(
                "Credit",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp)
            )
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                ToggleRow(
                    icon = Icons.Default.CreditCard,
                    title = "Low credit alert",
                    subtitle = "When your credit is 50,000T or below: after it reloads, and weekly, " +
                        "one hour before the reservation reminder time.",
                    checked = lowCreditOn,
                    onCheckedChange = { on ->
                        haptic(HapticType.TICK)
                        vm.setLowCreditEnabled(on)
                        if (on) setup.run(background = false, live = false)
                    }
                )
                if (lowCreditOn && !setup.notificationsGranted) {
                    StatusLine("Notification permission is off, so the alert can't show.", "Allow") {
                        setup.run(background = false, live = false)
                    }
                }
            }

            // ---- Section: Buy food ----
            Text(
                "Buy food",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp)
            )
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                // 1) Run in the background
                ToggleRow(
                    icon = Icons.Default.Autorenew,
                    title = "Run in the background",
                    subtitle = "Keep auto-search running when the screen is off or you switch to another app.",
                    checked = background,
                    onCheckedChange = { on ->
                        haptic(HapticType.TICK)
                        vm.setRunInBackground(on)
                        if (on) setup.run(background = true, live = false)
                    }
                )
                if (background) {
                    if (!setup.batteryUnrestricted) {
                        StatusLine("Battery is restricted, so the phone may pause searches.", "Fix") {
                            setup.run(background = true, live = false)
                        }
                    }
                    if (!setup.notificationsGranted) {
                        StatusLine("Notification permission is off, so the \"running\" notification is hidden.", "Allow") {
                            setup.run(background = true, live = false)
                        }
                    }
                }
                Divider()

                // 2) Live notifications (greyed out where the phone can't do it)
                ToggleRow(
                    icon = Icons.Default.NotificationsActive,
                    title = "Live notifications",
                    subtitle = "A live status with a timer and a Stop button on the lock screen, status bar " +
                        "and Now Bar (Android 16+).",
                    checked = live,
                    enabled = liveSupport.supported,
                    onCheckedChange = { on ->
                        haptic(HapticType.TICK)
                        vm.setLiveNotifications(on)
                        if (on) setup.run(background = false, live = true)
                    }
                )
                if (!liveSupport.supported) {
                    InfoLine(liveSupport.reason.orEmpty())
                } else {
                    if (live) LiveStatus(setup)
                    if (LiveSupport.isSamsung()) {
                        InfoLine("Samsung: if it doesn't appear in the Now Bar, turn on \"Live notifications for all apps\" in Developer options.")
                        TextButton(
                            onClick = { haptic(HapticType.CLICK); AppLinks.open(context, AppLinks.LIVE_NOTIFICATIONS_GUIDE) },
                            modifier = Modifier.padding(start = 48.dp)
                        ) { Text("Step-by-step guide") }
                    }
                }
                Divider()

                // 3) Food found sound
                ToggleRow(
                    icon = Icons.Default.Notifications,
                    title = "Food found sound",
                    subtitle = "Play your phone's notification sound when a new food shows up. " +
                        "Turning it off mutes only this sound, nothing else in the app.",
                    checked = sound,
                    onCheckedChange = { on ->
                        haptic(HapticType.TICK)
                        vm.setFoodFoundSound(on)
                    }
                )
            }
            Text(
                if (muteAll) "Mute all is on: no food found or purchase notifications. The food found sound still follows its switch."
                else "Unless you mute all, Bananite sends a normal notification when a food is found " +
                    "or a purchase finishes. With both switches off, auto-search needs the screen on.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }

    if (showWeekPicker) {
        WeekdayTimePickerDialog(
            initialDay = weekDay,
            initialHour = weekHour,
            initialMinute = weekMinute,
            defaultDay = UserPrefs.DEFAULT_WEEK_REMINDER_DAY,
            defaultHour = UserPrefs.DEFAULT_WEEK_REMINDER_HOUR,
            defaultMinute = UserPrefs.DEFAULT_WEEK_REMINDER_MINUTE,
            onConfirm = { d, h, m ->
                vm.setWeekReminderTime(d, h, m)
                showWeekPicker = false
            },
            onDismiss = { showWeekPicker = false },
            haptic = haptic
        )
    }
}

@Composable
private fun MuteCard(
    vm: NotificationSettingsViewModel,
    muteAll: Boolean,
    animate: Boolean,
    haptic: (HapticType) -> Unit
) {
    val mutedUntil by vm.remindersMutedUntil.collectAsState()
    val muted = mutedUntil > System.currentTimeMillis()

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        ToggleRow(
            icon = Icons.Default.NotificationsOff,
            title = "Mute all notifications",
            subtitle = "No reminders, alerts or results. Run in the background and the food found sound " +
                "keep working, with a silent notification while auto-search runs.",
            checked = muteAll,
            onCheckedChange = { haptic(HapticType.TICK); vm.setMuteAll(it) }
        )
        Divider()
        Expandable(
            title = "Mute reminders",
            note = "Muted".takeIf { muted },
            animate = animate,
            haptic = haptic
        ) {
            var unit by rememberSaveable { mutableStateOf(MuteUnit.DAYS) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Pauses the weekly, daily and reserve-ahead reminders.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    MuteUnit.entries.forEachIndexed { index, option ->
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = MuteUnit.entries.size),
                            onClick = {
                                if (unit != option) {
                                    haptic(HapticType.TICK)
                                    unit = option
                                }
                            },
                            selected = unit == option,
                            label = { Text(option.label) }
                        )
                    }
                }
                DropdownField(
                    label = "Mute for",
                    options = listOf("No mute" to "none") + (1..unit.max).map {
                        "$it ${unit.singular}${if (it == 1) "" else "s"}" to "$it"
                    },
                    selectedValue = if (muted) "Muted" else "none",
                    enabled = true,
                    onSelected = { value -> vm.muteReminders(value.toIntOrNull() ?: 0, unit) },
                    haptic = haptic
                )
            }
            if (muted) {
                InfoLine("Muted until ${reminderDateLabel(mutedUntil)}.")
                TextButton(
                    onClick = { haptic(HapticType.CLICK); vm.muteReminders(0, unit) },
                    modifier = Modifier.padding(start = 48.dp, bottom = 8.dp)
                ) { Text("Unmute now") }
            }
        }
    }
}

/** A tappable header that slides its content open and closed. Starts closed. */
@Composable
private fun Expandable(
    title: String,
    note: String?,
    animate: Boolean,
    haptic: (HapticType) -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val turn by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = if (animate) tween(250) else snap(),
        label = "chevron"
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = if (expanded) "Collapse" else "Expand") {
                haptic(HapticType.CLICK)
                expanded = !expanded
            }
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        if (note != null) {
            Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
        Icon(Icons.Default.ExpandMore, contentDescription = null, modifier = Modifier.rotate(turn))
    }
    AnimatedVisibility(
        visible = expanded,
        enter = if (animate) expandVertically(tween(250)) + fadeIn(tween(250)) else EnterTransition.None,
        exit = if (animate) shrinkVertically(tween(200)) + fadeOut(tween(150)) else ExitTransition.None
    ) {
        Column(content = content)
    }
}

@Composable
private fun WeekendCard(vm: NotificationSettingsViewModel, haptic: (HapticType) -> Unit) {
    val nightOn by vm.nightReminderEnabled.collectAsState()
    val dayOn by vm.dayReminderEnabled.collectAsState()
    val aheadOn by vm.aheadReminderEnabled.collectAsState()
    val weekend by vm.excludeWeekend.collectAsState()

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        ToggleRow(
            icon = Icons.Default.EventBusy,
            title = "Exclude weekends",
            subtitle = "Thursday and Friday never get a \"buy food\" or \"reserve ahead\" reminder. Reserved meals are still reminded.",
            enabled = nightOn || dayOn || aheadOn,
            checked = weekend,
            onCheckedChange = { haptic(HapticType.TICK); vm.setExcludeWeekend(it) }
        )
    }
}

@Composable
private fun ValueRow(icon: ImageVector, title: String, value: String, onClick: () -> Unit, enabled: Boolean = true) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(16.dp)
            .alpha(if (enabled) 1f else 0.45f), // greyed out
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            MultiScriptText(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun Divider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant
    )
}

@Composable
private fun LiveStatus(setup: NotificationSetup) {
    if (!setup.notificationsGranted) {
        StatusLine("Notification permission is off.", "Allow") { setup.run(background = false, live = true) }
    }
    if (setup.liveUpdatesSupported && !setup.liveUpdatesAllowed) {
        StatusLine("Live updates are switched off for Bananite.", "Open") { setup.run(background = false, live = true) }
    }
}

@Composable
private fun ToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .alpha(if (enabled) 1f else 0.45f), // greyed out
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
private fun StatusLine(text: String, action: String, onAction: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 56.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )
        TextButton(onClick = onAction) { Text(action) }
    }
}

@Composable
private fun InfoLine(text: String) {
    MultiScriptText(
        text = text,
        modifier = Modifier.fillMaxWidth().padding(start = 56.dp, end = 16.dp, bottom = 12.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

private fun reminderDateLabel(millis: Long): String {
    val zone = ZoneId.of("Asia/Tehran")
    val zdt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(millis), zone)
    val jalali = JalaliCalendar.gregorianToJalali(zdt.year, zdt.monthValue, zdt.dayOfMonth)

    return "${JalaliCalendar.weekdayName(jalali.year, jalali.month, jalali.day)} " +
            "${jalali.format()} · " +
            String.format(Locale.US, "%02d:%02d", zdt.hour, zdt.minute)
}

// ---------------------------------------------------------------------------------------------
// Daily reminders (night before / on the day)
// ---------------------------------------------------------------------------------------------

@Composable
private fun DailyRemindersSection(
    vm: NotificationSettingsViewModel,
    animate: Boolean,
    haptic: (HapticType) -> Unit,
    setup: NotificationSetup
) {
    val nightOn by vm.nightReminderEnabled.collectAsState()
    val nightBuy by vm.nightReminderBuy.collectAsState()
    val nightReserved by vm.nightReminderReserved.collectAsState()
    val dayOn by vm.dayReminderEnabled.collectAsState()
    val dayBuy by vm.dayReminderBuy.collectAsState()
    val dayReserved by vm.dayReminderReserved.collectAsState()
    val muteAll by vm.muteAll.collectAsState()
    val allMutedUntil by vm.remindersMutedUntil.collectAsState()
    val aheadOn by vm.aheadReminderEnabled.collectAsState()
    val onceBuy by vm.dailyRemindOnce.getValue(DailyReminderKind.DAY_BUY).collectAsState()
    val onceReserved by vm.dailyRemindOnce.getValue(DailyReminderKind.DAY_RESERVED).collectAsState()
    val nightMutes = DailyReminderKind.NIGHT.associateWith { vm.dailyMutedUntil.getValue(it).collectAsState().value }
    val dayMutes = DailyReminderKind.DAY.associateWith { vm.dailyMutedUntil.getValue(it).collectAsState().value }

    Text(
        "Daily food reminders",
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp)
    )

    // ---- Night before ----
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        ToggleRow(
            icon = Icons.Default.NightsStay,
            title = "Night-before reminder",
            subtitle = "Every evening: what you reserved for tomorrow, or a nudge to buy food.",
            checked = nightOn,
            onCheckedChange = { on ->
                haptic(HapticType.TICK)
                vm.setNightReminderEnabled(on)
                if (on) setup.run(background = false, live = false)
            }
        )
        if (nightOn && !setup.notificationsGranted) {
            StatusLine("Notification permission is off, so the reminder can't show.", "Allow") {
                setup.run(background = false, live = false)
            }
        }
        Divider()
        Expandable(
            title = "More options",
            note = "Muted".takeIf { nightMutes.any { (kind, until) -> DailyReminders.daysLeft(kind, until) > 0 } },
            animate = animate,
            haptic = haptic
        ) {
            ToggleRow(
                icon = Icons.Default.Restaurant,
                title = "When food is reserved",
                subtitle = "Shows what you reserved and reminds you to go to the self.",
                enabled = nightOn,
                checked = nightReserved,
                onCheckedChange = { haptic(HapticType.TICK); vm.setNightReminderReserved(it) }
            )
            Divider()
            ToggleRow(
                icon = Icons.Default.ShoppingCart,
                title = "When food is not reserved",
                subtitle = "Reminds you to buy food for tomorrow.",
                enabled = nightOn,
                checked = nightBuy,
                onCheckedChange = { haptic(HapticType.TICK); vm.setNightReminderBuy(it) }
            )
            Divider()
            MuteBlock(
                enabled = nightOn,
                kinds = DailyReminderKind.NIGHT,
                mutedUntil = nightMutes,
                onMute = { amount, weeks -> vm.setDailyMute(DailyReminderKind.NIGHT, amount, weeks) },
                haptic = haptic
            )
        }
    }

    // ---- On the day ----
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        ToggleRow(
            icon = Icons.Default.WbSunny,
            title = "On-the-day reminder",
            subtitle = "Morning: buy food if nothing is reserved. Noon: go to the self for what you reserved.",
            checked = dayOn,
            onCheckedChange = { on ->
                haptic(HapticType.TICK)
                vm.setDayReminderEnabled(on)
                if (on) setup.run(background = false, live = false)
            }
        )

        // One-day override from the night notification's "Remind me tomorrow" button.
        val onceKinds = listOfNotNull(
            DailyReminderKind.DAY_BUY.takeIf { DailyReminders.isOverrideUpcoming(it, onceBuy) },
            DailyReminderKind.DAY_RESERVED.takeIf { DailyReminders.isOverrideUpcoming(it, onceReserved) }
        ).filterNot { kind ->
            val day = LocalDate.ofEpochDay(if (kind.buy) onceBuy else onceReserved)
            val fires = day.atTime(kind.fireTime).atZone(ZoneId.of("Asia/Tehran")).toInstant().toEpochMilli()
            muteAll || fires < allMutedUntil
        }
        if (onceKinds.isNotEmpty()) {
            onceKinds.forEach { kind ->
                InfoLine(remindOnceNote(kind, if (kind.buy) onceBuy else onceReserved))
            }
            TextButton(
                onClick = { haptic(HapticType.TICK); vm.cancelDailyRemindOnce(onceKinds) },
                modifier = Modifier.padding(start = 48.dp, bottom = 8.dp)
            ) { Text("Cancel") }
        }

        if (dayOn && !setup.notificationsGranted) {
            StatusLine("Notification permission is off, so the reminder can't show.", "Allow") {
                setup.run(background = false, live = false)
            }
        }
        Divider()
        Expandable(
            title = "More options",
            note = "Muted".takeIf { dayMutes.any { (kind, until) -> DailyReminders.daysLeft(kind, until) > 0 } },
            animate = animate,
            haptic = haptic
        ) {
            ToggleRow(
                icon = Icons.Default.Restaurant,
                title = "When food is reserved",
                subtitle = "At noon: what you reserved today and a reminder to go to the self.",
                enabled = dayOn,
                checked = dayReserved,
                onCheckedChange = { haptic(HapticType.TICK); vm.setDayReminderReserved(it) }
            )
            Divider()
            ToggleRow(
                icon = Icons.Default.ShoppingCart,
                title = "When food is not reserved",
                subtitle = "In the morning: reminds you to buy food for today.",
                enabled = dayOn,
                checked = dayBuy,
                onCheckedChange = { haptic(HapticType.TICK); vm.setDayReminderBuy(it) }
            )
            Divider()
            MuteBlock(
                enabled = dayOn,
                kinds = DailyReminderKind.DAY,
                mutedUntil = dayMutes,
                onMute = { amount, weeks -> vm.setDailyMute(DailyReminderKind.DAY, amount, weeks) },
                haptic = haptic
            )
        }
    }

    // ---- Reserve ahead (2 days before an unreserved day) ----
    Text(
        "Reserve ahead",
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp)
    )
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        ToggleRow(
            icon = Icons.Default.EventAvailable,
            title = "Reserve-ahead reminder",
            subtitle = "At 21:00, two days before a day you haven't reserved (Saturday night for Monday).",
            checked = aheadOn,
            onCheckedChange = { on ->
                haptic(HapticType.TICK)
                vm.setAheadReminderEnabled(on)
                if (on) setup.run(background = false, live = false)
            }
        )
        if (aheadOn && !setup.notificationsGranted) {
            StatusLine("Notification permission is off, so the reminder can't show.", "Allow") {
                setup.run(background = false, live = false)
            }
        }
    }
}

/**
 * Manual mute for one group of reminders: pick Days (1-6) or Weeks (1-5), see the days left.
 * The values are the same ones the notification buttons write, so the two stay in sync.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MuteBlock(
    enabled: Boolean,
    kinds: List<DailyReminderKind>,
    mutedUntil: Map<DailyReminderKind, Long>,
    onMute: (amount: Int, weeks: Boolean) -> Unit,
    haptic: (HapticType) -> Unit
) {
    var weeks by rememberSaveable(kinds) { mutableStateOf(false) }
    val now = remember(mutedUntil) { DailyReminders.now() }
    val left = kinds.associateWith { DailyReminders.daysLeft(it, mutedUntil[it] ?: 0L, now) }
    val anyMuted = left.values.any { it > 0 }

    val amountOptions = buildList {
        add("No mute" to "none")
        if (weeks) (1..5).forEach { add("Mute for $it ${if (it == 1) "week" else "weeks"}" to "$it") }
        else (1..6).forEach { add("Mute for $it ${if (it == 1) "day" else "days"}" to "$it") }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Days | Weeks switch, same style as the Fade | Morph selector in Animations.
        Text(
            "Mute in",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        val unitOptions = listOf("Days" to false, "Weeks" to true)
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            unitOptions.forEachIndexed { index, (label, isWeeks) ->
                SegmentedButton(
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = unitOptions.size),
                    onClick = {
                        if (enabled && weeks != isWeeks) {
                            haptic(HapticType.TICK)
                            weeks = isWeeks
                        }
                    },
                    selected = weeks == isWeeks,
                    enabled = enabled,
                    label = { Text(label) }
                )
            }
        }
        DropdownField(
            label = "Mute reminders",
            options = amountOptions,
            selectedValue = if (anyMuted) "Muted" else "none",
            enabled = enabled,
            onSelected = { value -> onMute(value.toIntOrNull() ?: 0, weeks) },
            haptic = haptic
        )
    }

    // One line per muted kind: the notification button can mute just one of them.
    kinds.filter { (left[it] ?: 0) > 0 }.forEach { kind ->
        val n = left.getValue(kind)
        val what = if (kind.buy) "Buy-food reminder" else "Go-to-self reminder"
        InfoLine("$what muted · ${if (n == 1) "1 day left" else "$n days left"}.")
    }
    if (anyMuted) {
        TextButton(
            onClick = { haptic(HapticType.CLICK); onMute(0, weeks) },
            enabled = enabled,
            modifier = Modifier.padding(start = 48.dp, bottom = 8.dp)
        ) { Text("Unmute now") }
    }
}

/** "This setting is ignored for 1 day: the buy-food reminder will fire tomorrow at 08:00." */
private fun remindOnceNote(kind: DailyReminderKind, epochDay: Long): String {
    val today = DailyReminders.now().toLocalDate().toEpochDay()
    val whenLabel = if (epochDay <= today) "today" else "tomorrow"
    val what = if (kind.buy) "buy-food" else "go-to-self"
    val time = String.format(Locale.US, "%02d:%02d", kind.fireTime.hour, kind.fireTime.minute)
    return "This setting is ignored for 1 day: the $what reminder will fire $whenLabel at $time."
}
