package ir.mums.stufood.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import ir.mums.stufood.service.AutoSearchBridge
import ir.mums.stufood.ui.components.AutoSearchSetupDialog
import ir.mums.stufood.ui.components.rememberNotificationSetup
import android.media.AudioAttributes
import android.media.Ringtone
import android.os.SystemClock
import android.media.RingtoneManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import ir.mums.stufood.ui.components.HapticType
import ir.mums.stufood.ui.components.JalaliDateField
import ir.mums.stufood.ui.components.PickerFieldHeight
import ir.mums.stufood.ui.components.LoadingDots
import ir.mums.stufood.ui.components.MultiScriptText
import ir.mums.stufood.ui.components.rememberHapticFeedback
import ir.mums.stufood.ui.theme.LowCreditRed
import ir.mums.stufood.ui.theme.OnLowCreditRed
import ir.mums.stufood.util.LowCredit

// Kept so a playing ringtone isn't garbage-collected (which can cut the sound short).
private var activeRingtone: Ringtone? = null

private fun playNotificationSound(context: Context) {
    runCatching {
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val ringtone = RingtoneManager.getRingtone(context.applicationContext, uri) ?: return
        ringtone.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        activeRingtone?.stop()
        activeRingtone = ringtone
        ringtone.play()
    }
}

/** Stops a playing alert sound (used by the notification's "Stop & close"). */
internal fun stopNotificationSound() {
    runCatching { activeRingtone?.stop() }
    activeRingtone = null
}

private fun Context.findActivity(): Activity? {
    var c = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}

/** "Later" on the first-time popup: stay quiet until the app is restarted. */
private var setupPromptSnoozed = false

/** Same look as the reservation menu's pill; dots while the balance is on its way. */
@Composable
private fun CreditPill(credit: String?, loading: Boolean) {
    if (credit == null && !loading) return
    val low = LowCredit.isLow(credit)
    val content = if (low) OnLowCreditRed else MaterialTheme.colorScheme.onPrimaryContainer
    Surface(
        modifier = Modifier.padding(end = 12.dp),
        shape = RoundedCornerShape(12.dp),
        color = if (low) LowCreditRed else MaterialTheme.colorScheme.primaryContainer
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp).height(20.dp),
            contentAlignment = Alignment.Center
        ) {
            if (loading) LoadingDots(dotSize = 5.dp, color = content)
            else Text(
                text = credit.orEmpty(),
                style = MaterialTheme.typography.titleSmall,
                color = content
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BuyFoodScreen(
    onBack: () -> Unit,
    onOpenNotificationSettings: () -> Unit = {},
    vm: BuyFoodViewModel = viewModel()
) {
    val context = LocalContext.current
    val view = LocalView.current

    // All toggles are OFF every time this menu is opened and again when it's left.
    LaunchedEffect(Unit) {
        vm.resetToggles()
        vm.load()
    }
    DisposableEffect(Unit) { onDispose { vm.resetToggles() } }

    val state by vm.state.collectAsState()
    val error by vm.error.collectAsState()
    val purchaseResult by vm.purchaseResult.collectAsState()
    val hapticEnabled by vm.hapticFeedbackEnabled.collectAsState()
    val haptic = rememberHapticFeedback(enabled = hapticEnabled)
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(error) {
        error?.let {
            snackbar.showSnackbar(it.message)
            vm.clearError() 
        }
    }

    // Phone's default notification sound when food shows up.
    LaunchedEffect(Unit) {
        vm.foodAvailable.collect {
            haptic(HapticType.SUCCESS)
            playNotificationSound(context)
        }
    }

    // Success buzz when the site confirms a purchase.
    LaunchedEffect(purchaseResult) {
        if (purchaseResult?.success == true) haptic(HapticType.SUCCESS)
    }

    // Settings > Notifications > Buy food
    val runInBackground by vm.runInBackground.collectAsState()
    val liveNotifications by vm.liveNotifications.collectAsState()
    val setupPromptDone by vm.setupPromptDone.collectAsState()
    val foodFoundSound by vm.foodFoundSound.collectAsState()
    val setup = rememberNotificationSetup()
    var showSetupPrompt by remember { mutableStateOf(false) }
    val disableAllAnimations by vm.disableAllAnimations.collectAsState()

    // Legacy behaviour: without "Run in the background" the screen is kept on while auto-searching,
    // exactly like before. With it on, AutoSearchService + wake lock keep the loop alive instead.
    val keepScreenOn = state.autoRefresh && !runInBackground
    DisposableEffect(keepScreenOn) {
        view.keepScreenOn = keepScreenOn
        onDispose { view.keepScreenOn = false }
    }

    // "Stop & close" button in the notification: stop everything, silence it, close the app.
    val activity = remember(context) { context.findActivity() }
    LaunchedEffect(Unit) {
        AutoSearchBridge.commands.collect {
            vm.resetToggles()
            stopNotificationSound()
            activity?.finishAndRemoveTask()
        }
    }

    // A normal notification (food found / purchase result) is always sent, so make sure it can show.
    val startAuto: () -> Unit = {
        if (setup.notificationsGranted) vm.setAutoRefresh(true)
        else setup.run(background = false, live = false) { vm.setAutoRefresh(true) }
    }

    // First time auto-search is switched on: offer to run it in the background (never turns on Live).
    if (showSetupPrompt) {
        AutoSearchSetupDialog(
            onEnableNow = {
                showSetupPrompt = false
                vm.completeSetupPrompt()
                vm.setRunInBackground(true)
                // Ask for the permissions, then start (explicit flag: the saved value may lag a moment).
                setup.run(background = true, live = false) {
                    vm.setAutoRefresh(true, background = true, live = liveNotifications)
                }
            },
            onOpenSettings = {
                showSetupPrompt = false
                vm.completeSetupPrompt()
                onOpenNotificationSettings()
            },
            onLater = {
                showSetupPrompt = false
                setupPromptSnoozed = true
                startAuto()
            },
            onNeverAgain = {
                showSetupPrompt = false
                vm.completeSetupPrompt()
                startAuto()
            }
        )
    }

    // Countdown ring around the auto-refresh toggle. Driven by the real clock (not an
    // animation spec) so it always matches the actual cooldown exactly.
    val ringProgress = remember { mutableFloatStateOf(0f) }
    val ringProvider = remember<() -> Float> { { ringProgress.floatValue } }
    LaunchedEffect(state.refreshTick, state.autoRefresh, state.cycleStartedAt) {
        if (!state.autoRefresh) {
            ringProgress.floatValue = 0f
            return@LaunchedEffect
        }
        val interval = state.autoIntervalMs
        while (true) {
            val elapsed = SystemClock.elapsedRealtime() - state.cycleStartedAt
            ringProgress.floatValue =
                if (interval <= 0L) 1f else (elapsed.toFloat() / interval).coerceIn(0f, 1f)
            if (ringProgress.floatValue >= 1f) break
            withFrameNanos { }
        }
    }

    // ---- Long-press settings dialog: interval slider + auto-buy toggle ----
    var showIntervalDialog by remember { mutableStateOf(false) }
    var showFoodDialog by remember { mutableStateOf(false) }
    if (showFoodDialog) {
        AutoBuyFoodsDialog(
            picker = state.foodPicker,
            date = state.date,
            animate = !disableAllAnimations,
            onToggle = { i, on -> haptic(HapticType.TICK); vm.setFoodEnabled(i, on) },
            onMove = { i, d -> haptic(HapticType.TICK); vm.moveFood(i, d) },
            onReload = { haptic(HapticType.CLICK); vm.loadAutoBuyFoods(force = true) },
            onDismiss = { showFoodDialog = false }
        )
    }
    if (showIntervalDialog) {
        AlertDialog(
            onDismissRequest = { showIntervalDialog = false },
            title = { Text("Auto-refresh settings") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "${state.autoIntervalMs / 1000} seconds between searches",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Slider(
                        value = state.autoIntervalMs / 1000f,
                        onValueChange = {
                            haptic(HapticType.TICK)
                            vm.setAutoInterval((it.roundToInt() * 1000).toLong())
                        },
                        onValueChangeFinished = { vm.saveAutoInterval() },
                        valueRange = 0f..30f,
                        steps = 29
                    )
                    Text(
                        "Keep an eye on that setting, since it will send requests back to back.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Auto-buy", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "When a new food appears, instantly buy the first one in the " +
                                    "list. No confirmation. Resets when you leave this screen.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.autoBuy,
                            onCheckedChange = {
                                haptic(HapticType.TICK)
                                vm.setAutoBuy(it)
                            }
                        )
                    }

                    val picked = state.foodPicker.foods
                    OutlinedButton(
                        onClick = {
                            haptic(HapticType.CLICK)
                            vm.loadAutoBuyFoods()
                            showFoodDialog = true
                        },
                        enabled = state.autoBuy,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            if (picked.isEmpty()) "Choose foods to auto-buy"
                            else "Choose foods (${picked.count { it.enabled }}/${picked.size} on)"
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showIntervalDialog = false }) { Text("Done") } }
        )
    }

    // ---- Result popup: the site's own verdict on the purchase ----
    purchaseResult?.let { r ->
        AlertDialog(
            onDismissRequest = vm::dismissPurchaseResult,
            icon = {
                Icon(
                    imageVector = if (r.success) Icons.Default.CheckCircle else Icons.Default.Warning,
                    contentDescription = null,
                    tint = if (r.success) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.error
                )
            },
            title = { Text(if (r.success) "Purchase successful" else "Purchase not confirmed") },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (r.success) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                            r.foodName?.let {
                                MultiScriptText(
                                    it,
                                    modifier = Modifier.fillMaxWidth(),
                                    style = MaterialTheme.typography.titleMedium.copy(textAlign = TextAlign.Center)
                                )
                            }
                            r.price?.let {
                                MultiScriptText(
                                    it,
                                    modifier = Modifier.fillMaxWidth(),
                                    style = MaterialTheme.typography.bodyLarge.copy(textAlign = TextAlign.Center)
                                )
                            }
                        }
                    } else {
                        r.message?.let {
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                                MultiScriptText(it, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                        if (r.message == null) {
                            Text(
                                "The site didn't confirm the purchase. Search again to check whether it went through.",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    haptic(HapticType.CLICK)
                    vm.dismissPurchaseResult()
                }) { Text("OK") }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Buy Food") },
                navigationIcon = {
                    IconButton(onClick = { haptic(HapticType.CLICK); onBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = { CreditPill(credit = state.credit, loading = state.creditLoading) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        val page = state.page
        if (page == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                if (state.loading) LoadingDots()
                else Button(onClick = { vm.load(force = true) }) { Text("Retry") }
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ---- Filters: date (half) + meal (half) on one row ----
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                JalaliDateField(
                    value = state.date,
                    onValueChange = vm::setDate,
                    modifier = Modifier.weight(1f),
                    label = "Date",
                    haptic = haptic
                )

                var expanded by remember { mutableStateOf(false) }
                val mealLabel = page.mealOptions.firstOrNull { it.second == state.meal }?.first.orEmpty()
                // "همه وعده ها" (all meals) is selected: outline the box in red until a real meal is picked.
                val allMealsSelected = state.meal == "-1" ||
                    mealLabel.replace(" ", "").replace("\u200c", "").contains("همهوعده")
                // Built the same way as JalaliDateField (read-only OutlinedTextField with a
                // transparent click overlay) so both boxes are guaranteed the same height.
                Column(modifier = Modifier.weight(1f)) {
                    // The meal list comes from the site (Persian): always right-to-left.
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Box {
                        OutlinedTextField(
                            value = mealLabel,
                            onValueChange = {},
                            readOnly = true,
                            singleLine = true,
                            isError = allMealsSelected,
                            label = { Text("Meal") },
                            textStyle = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.sp),
                            trailingIcon = { Icon(Icons.Default.ArrowDropDown, contentDescription = null) },
                            // Same fixed height as the date box; the font can't change it.
                            modifier = Modifier.fillMaxWidth().height(PickerFieldHeight)
                        )
                        Box(
                            Modifier
                                .matchParentSize()
                                .clickable {
                                    haptic(HapticType.CLICK)
                                    expanded = true
                                }
                        )
                        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            page.mealOptions.forEach { (label, value) ->
                                DropdownMenuItem(
                                    text = { MultiScriptText(label) },
                                    onClick = {
                                        haptic(HapticType.TICK)
                                        vm.setMeal(value)
                                        expanded = false
                                    }
                                )
                            }
                        }
                    }
                    // Error text lives OUTSIDE the box so it can never change its height.
                    if (state.mealError) {
                        MultiScriptText(
                            "وعده را انتخاب نمایید",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(start = 16.dp, top = 4.dp)
                        )
                    }
                    }
                }
            }

            // ---- Search | auto-refresh (magnifier) | sound (bell) ----
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = { haptic(HapticType.CLICK); vm.search() },
                    enabled = !state.busy,
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    if (state.busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else Text("Search")
                }

                CircleToggle(
                    checked = state.autoRefresh,
                    onCheckedChange = { on ->
                        haptic(HapticType.TICK)
                        val firstTime = on && !setupPromptDone && !setupPromptSnoozed &&
                            !runInBackground && !liveNotifications
                        when {
                            firstTime -> showSetupPrompt = true
                            on -> startAuto()
                            else -> vm.setAutoRefresh(false)
                        }
                    },
                    icon = Icons.Default.Search,
                    description = "Auto refresh",
                    ringProgress = if (state.autoRefresh) ringProvider else null,
                    onLongClick = {
                        haptic(HapticType.HEAVY)
                        showIntervalDialog = true
                    }
                )

                CircleToggle(
                    checked = foodFoundSound,
                    onCheckedChange = {
                        haptic(HapticType.TICK)
                        vm.setSoundEnabled(it)
                    },
                    icon = Icons.Default.Notifications,
                    description = "Sound when food is available"
                )
            }

            // Food cards are right-to-left; section titles/hints stay as they were.
            // ---- Foods you can buy (grdFoods) ----
            SectionTitle("Available to purchase")
            if (page.availableFoods.isEmpty()) EmptyHint()
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    page.availableFoods.forEach { row ->
                        Card(Modifier.fillMaxWidth()) {
                            // RTL: the first child sits on the right, the last on the LEFT.
                            // So the texts come first and the Buy button ends up on the
                            // left, in front of the texts instead of below them.
                            Row(
                                Modifier.fillMaxWidth().padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Column(
                                    Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    MultiScriptText(row.food, style = MaterialTheme.typography.titleMedium)
                                    MultiScriptText(
                                        listOf(row.meal, row.menu, row.self).filter { it.isNotBlank() }
                                            .joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (row.receive != null) {
                                    Button(
                                        // No confirmation: the request is sent immediately.
                                        onClick = { haptic(HapticType.CLICK); vm.receive(row) },
                                        enabled = !state.busy
                                    ) { Text("Buy") }
                                }
                            }
                        }
                    }
                }
            }

            // ---- Waiting list (grdAll) ----
            SectionTitle("Waiting to be sold")
            if (page.waitingFoods.isEmpty()) EmptyHint()
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    page.waitingFoods.forEach { row ->
                        Card(
                            Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer
                            )
                        ) {
                            Row(
                                Modifier.padding(16.dp).fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    MultiScriptText(row.food, style = MaterialTheme.typography.titleSmall)
                                    MultiScriptText(
                                        "${row.date} · ${row.day} · ${row.meal} · ${row.self}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                row.stock?.let {
                                    Text("×$it", style = MaterialTheme.typography.titleMedium)
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/**
 * Circular on/off button: coloured when on, greyed out when off. Supports long-press
 * via [onLongClick]. When [ringProgress] is non-null a thin ring fills around it
 * (used as the auto-refresh countdown).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CircleToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: ImageVector,
    description: String,
    modifier: Modifier = Modifier,
    ringProgress: (() -> Float)? = null,
    onLongClick: (() -> Unit)? = null
) {
    val container = if (checked) MaterialTheme.colorScheme.primary
    else MaterialTheme.colorScheme.surfaceVariant
    val content = if (checked) MaterialTheme.colorScheme.onPrimary
    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)

    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(container)
            .combinedClickable(
                role = Role.Switch,
                onClick = { onCheckedChange(!checked) },
                onLongClick = onLongClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = description, tint = content)
        if (ringProgress != null) {
            CircularProgressIndicator(
                progress = ringProgress,
                modifier = Modifier.size(42.dp),
                strokeWidth = 2.5.dp,
                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.9f),
                trackColor = Color.Transparent
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String) =
    Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)

@Composable
private fun EmptyHint() = Text(
    "Nothing to show right now.",
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant
)

/**
 * The day's foods as radial toggles. Top = first choice. Only foods that
 * are switched on are announced and auto-bought.
 */
@Composable
private fun AutoBuyFoodsDialog(
    picker: BuyFoodViewModel.FoodPickerState,
    date: String,
    animate: Boolean,
    onToggle: (Int, Boolean) -> Unit,
    onMove: (Int, Int) -> Unit,
    onReload: () -> Unit,
    onDismiss: () -> Unit
) {
    // Already reserved: the site doesn't allow a purchase, nothing was changed.
    picker.reservedFood?.let { reserved ->
        AlertDialog(
            onDismissRequest = onDismiss,
            icon = { Icon(Icons.Default.Info, contentDescription = null) },
            title = { Text("You already have a reservation") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        MultiScriptText(
                            reserved,
                            modifier = Modifier.fillMaxWidth(),
                            style = MaterialTheme.typography.titleMedium.copy(textAlign = TextAlign.Center)
                        )
                    }
                    Text(
                        "The site doesn't allow buying a meal you've reserved, so nothing was changed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } }
        )
        return
    }

    var flashKey by remember { mutableStateOf<String?>(null) }
    var flashTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(flashKey, flashTick) {
        if (flashKey != null) { delay(700); flashKey = null }
    }

    val keys = remember(picker.foods) {
        val seen = mutableMapOf<String, Int>()
        picker.foods.map { f ->
            val base = "${f.name}|${f.priceRial}"
            val n = (seen[base] ?: 0) + 1
            seen[base] = n
            "$base#$n"
        }
    }

    // 25% smaller than titleSmall
    val nameStyle = MaterialTheme.typography.titleSmall.let {
        it.copy(fontSize = it.fontSize * 0.75f, lineHeight = it.lineHeight * 0.75f)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Foods for $date") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    picker.loading -> Box(
                        Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center
                    ) { LoadingDots() }

                    picker.foods.isEmpty() -> Text(
                        picker.message ?: "No foods found.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (picker.message != null) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurface
                    )

                    else -> {
                        picker.selfUsed?.let {
                            MultiScriptText(it, style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary)
                        }
                        Text(
                            "Only foods that are switched on are announced and bought. " +
                                "If several are available at once, the highest one in the list wins.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                                itemsIndexed(picker.foods, key = { i, _ -> keys[i] }) { i, food ->
                                    val flash = flashKey == keys[i]
                                    val bg by animateColorAsState(
                                        if (flash) MaterialTheme.colorScheme.primaryContainer
                                        else Color.Transparent,
                                        animationSpec = tween(if (animate) 300 else 0),
                                        label = "foodFlash"
                                    )
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .animateItem(
                                                fadeInSpec = null,
                                                fadeOutSpec = null,
                                                placementSpec = if (animate)
                                                    spring(dampingRatio = 0.8f, stiffness = 400f)
                                                else null
                                            )
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(bg),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        RadioButton(
                                            selected = food.enabled,
                                            onClick = { onToggle(i, !food.enabled) }
                                        )
                                        Column(Modifier.weight(1f)) {
                                            MultiScriptText(
                                                food.name,
                                                style = nameStyle,                       // smaller font
                                                color = if (food.enabled) MaterialTheme.colorScheme.onSurface
                                                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                            )
                                            val sub = listOfNotNull(
                                                if (food.half) "نیم پرس" else null,
                                                food.priceToman
                                            ).joinToString(" · ")
                                            if (sub.isNotEmpty()) {
                                                MultiScriptText(
                                                    sub,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = { flashKey = keys[i]; flashTick++; onMove(i, -1) },
                                            enabled = i > 0
                                        ) { Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Move up") }
                                        IconButton(
                                            onClick = { flashKey = keys[i]; flashTick++; onMove(i, 1) },
                                            enabled = i < picker.foods.lastIndex
                                        ) { Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Move down") }
                                    }
                                }
                            }
                        }
                        if (picker.foods.none { it.enabled }) {
                            Text(
                                "Nothing is switched on, so auto-buy won't buy anything.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = onReload, enabled = !picker.loading) { Text("Reload") } },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}
