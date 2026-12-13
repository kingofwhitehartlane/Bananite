package ir.mums.stufood.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Handshake
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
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
import ir.mums.stufood.util.normalizePersianDigits
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private val DateColumnWidth = 64.dp
private val StatusColumnWidth = 92.dp

/** Shared-element key for the profile card <-> top-bar name pill morph. */
private const val HistoryProfileKey = "historyProfileBounds"

/**
 * Settings → Food History: every meal the app has saved for the tracked student, as a
 * right-to-left table (the data is the site's, always Persian), grouped by Jalali month,
 * with a dropdown for the meal when more than one is stored.
 *
 * The profile card collapses into a small name pill in the top bar on scroll, using the
 * same nested-scroll + fade/morph pattern as the reservation menus (it follows the same
 * "Credit Balance Transition" animation setting). The "Food history ID" card at the very
 * bottom decides whose history is saved; it is reachable even when nothing is stored yet.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
fun FoodHistoryScreen(
    onBack: () -> Unit,
    vm: FoodHistoryViewModel = viewModel()
) {
    val ui by vm.ui.collectAsState()
    val hapticEnabled by vm.hapticFeedbackEnabled.collectAsState()
    val animate by vm.animationsEnabled.collectAsState()
    val haptic = rememberHapticFeedback(enabled = hapticEnabled)

    val customId by vm.historyCustomUserId.collectAsState()
    val savedLoginId by vm.savedLoginId.collectAsState()
    val transitionType by vm.effectiveCreditTransitionType.collectAsState()
    val bounciness by vm.bounciness.collectAsState()
    val morphMode = transitionType == "morph"

    val snackbarHost = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showIdDialog by remember { mutableStateOf(false) }

    val content = ui as? HistoryUi.Content
    val user = content?.user

    // ---- Collapsing profile header: same mechanics as the reservation screens ----
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    // Natural height of the profile card (including its padding). Measured, not hardcoded,
    // because the card grows with the student's name / credit.
    var headerPx by remember { mutableStateOf(0f) }
    var collapsedPx by remember { mutableStateOf(0f) }
    val collapseFraction by remember {
        derivedStateOf { if (headerPx > 0f) (collapsedPx / headerPx).coerceIn(0f, 1f) else 0f }
    }
    // Only true once fully settled at the collapsed edge, so the morph can never land
    // on a half-morphed frame no matter how the drag/fling behaves.
    val headerCollapsed by remember { derivedStateOf { collapseFraction >= 1f } }

    val settleScope = rememberCoroutineScope()
    var settleJob: Job? by remember { mutableStateOf(null) }
    val settleDamping =
        if (bounciness == "high") Spring.DampingRatioLowBouncy else Spring.DampingRatioNoBouncy
    val settleStiffness =
        if (bounciness == "medium") Spring.StiffnessMediumLow else Spring.StiffnessMedium

    fun settleToNearestEdge() {
        if (headerPx <= 0f) return
        if (collapsedPx > 0f && collapsedPx < headerPx) {
            val target = if (collapsedPx > headerPx / 2f) headerPx else 0f
            settleJob = settleScope.launch {
                animate(
                    initialValue = collapsedPx,
                    targetValue = target,
                    animationSpec = if (animate) {
                        spring(dampingRatio = settleDamping, stiffness = settleStiffness)
                    } else {
                        snap()
                    }
                ) { value, _ -> collapsedPx = value }
            }
        }
    }

    val nestedScrollConnection = remember {
        object : NestedScrollConnection {
            // Collapsing: intercepted BEFORE the list moves, so the list stays at its
            // own offset 0 for as long as there's still header left to collapse.
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                settleJob?.cancel()
                val delta = available.y
                if (delta >= 0f || headerPx <= 0f) return Offset.Zero
                if (collapsedPx >= headerPx) return Offset.Zero
                val target = (collapsedPx - delta).coerceIn(0f, headerPx)
                val consumed = target - collapsedPx
                collapsedPx = target
                return Offset(0f, -consumed)
            }

            // Expanding: only the LEFTOVER after the list already consumed everything
            // it could — i.e. only once the list is already at its own top.
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                settleJob?.cancel()
                val leftover = available.y
                if (leftover <= 0f || headerPx <= 0f) return Offset.Zero
                if (collapsedPx <= 0f) return Offset.Zero
                val target = (collapsedPx - leftover).coerceIn(0f, headerPx)
                val consumed2 = target - collapsedPx
                collapsedPx = target
                return Offset(0f, -consumed2)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                settleToNearestEdge()
                return Velocity.Zero
            }
        }
    }

    // Guarantees the header always lands on a hard edge, fling or not.
    LaunchedEffect(listState.isScrollInProgress) {
        if (!listState.isScrollInProgress) settleToNearestEdge()
    }
    // No profile (empty history): nothing to collapse.
    LaunchedEffect(content == null) {
        if (content == null) {
            collapsedPx = 0f
            headerPx = 0f
        }
    }

    // ---- Custom history ID (moved here from the Settings long-press reset menu) ----
    if (showIdDialog) {
        HistoryIdDialog(
            current = customId,
            haptic = haptic,
            onSave = { id ->
                vm.setHistoryCustomUserId(id)
                showIdDialog = false
                scope.launch { snackbarHost.showSnackbar("Food history will be saved for ID $id") }
            },
            onUseSavedLogin = {
                vm.setHistoryCustomUserId("")
                showIdDialog = false
                scope.launch { snackbarHost.showSnackbar("Food history follows the saved login again") }
            },
            onDismiss = { showIdDialog = false }
        )
    }

    SharedTransitionLayout {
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
                    actions = {
                        if (user != null) {
                            val name = user.name?.takeIf { it.isNotBlank() } ?: "Student"
                            // Name + ID when short enough; only the name when they are too long.
                            val pillId = user.id.takeIf { name.length <= 16 }
                            if (morphMode) {
                                AnimatedVisibility(
                                    visible = headerCollapsed,
                                    enter = fadeIn(tween(200)) + scaleIn(initialScale = 0.6f),
                                    exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.6f)
                                ) {
                                    ProfilePill(
                                        name = name,
                                        id = pillId,
                                        modifier = Modifier
                                            .sharedBounds(
                                                rememberSharedContentState(key = HistoryProfileKey),
                                                animatedVisibilityScope = this
                                            )
                                            .padding(end = 12.dp)
                                    )
                                }
                            } else {
                                ProfilePill(
                                    name = name,
                                    id = pillId,
                                    modifier = Modifier
                                        .alpha(collapseFraction)
                                        .padding(end = 12.dp)
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
            },
            snackbarHost = { SnackbarHost(snackbarHost) }
        ) { padding ->
            val loading = ui is HistoryUi.Loading
            AnimatedContent(
                targetState = loading,
                modifier = Modifier.fillMaxSize().padding(padding),
                transitionSpec = {
                    if (animate) fadeIn(tween(220)) togetherWith fadeOut(tween(120))
                    else EnterTransition.None togetherWith ExitTransition.None
                },
                label = "historyPhase"
            ) { isLoading ->
                if (isLoading) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingDots() }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .nestedScroll(nestedScrollConnection)
                    ) {
                        // ---- Collapsing profile header: a sibling ABOVE the list, so the
                        // nested-scroll connection gates collapse/expand on the list's own
                        // top instead of fighting with its scroll offset. ----
                        if (content != null) {
                            if (morphMode) {
                                AnimatedVisibility(
                                    visible = !headerCollapsed,
                                    enter = fadeIn(tween(200)) + expandVertically(tween(220)),
                                    exit = fadeOut(tween(120)) + shrinkVertically(tween(220))
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            // Max-only: the exit/enter size animations must not
                                            // shrink the measured collapse range.
                                            .onSizeChanged {
                                                if (it.height.toFloat() > headerPx) headerPx = it.height.toFloat()
                                            }
                                            .padding(horizontal = 16.dp, vertical = 8.dp)
                                    ) {
                                        ProfileCard(
                                            user = content.user,
                                            stats = content.stats,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .sharedBounds(
                                                    rememberSharedContentState(key = HistoryProfileKey),
                                                    animatedVisibilityScope = this@AnimatedVisibility
                                                )
                                        )
                                    }
                                }
                            } else {
                                val headerDp = with(density) { headerPx.toDp() }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(
                                            if (headerPx > 0f) Modifier.height(headerDp * (1f - collapseFraction))
                                            else Modifier
                                        )
                                        .clipToBounds()
                                ) {
                                    ProfileCard(
                                        user = content.user,
                                        stats = content.stats,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            // Always measures at full height even while the box
                                            // above shrinks, so the range stays stable.
                                            .wrapContentHeight(unbounded = true, align = Alignment.Top)
                                            .onSizeChanged { headerPx = it.height.toFloat() }
                                            .padding(horizontal = 16.dp, vertical = 8.dp)
                                            .alpha(1f - collapseFraction)
                                    )
                                }
                            }
                        }

                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            if (content != null) {
                                if (content.meals.size > 1) {
                                    item(key = "meal") {
                                        StaggeredEntry(index = 0, animate = animate) {
                                            Card(
                                                modifier = Modifier.fillMaxWidth(),
                                                elevation = CardDefaults.cardElevation(4.dp)
                                            ) {
                                                Column(modifier = Modifier.padding(16.dp)) {
                                                    DropdownField(
                                                        label = "Meal",
                                                        options = content.meals.map { it.name to it.key },
                                                        selectedValue = content.selectedMeal,
                                                        enabled = true,
                                                        onSelected = vm::selectMeal,
                                                        haptic = haptic
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                // The key includes the meal, so switching meals plays the entry animation again.
                                itemsIndexed(
                                    content.months,
                                    key = { _, month -> "${content.selectedMeal}|${month.key}" }
                                ) { index, month ->
                                    StaggeredEntry(index = index + 1, animate = animate) {
                                        MonthCard(month)
                                    }
                                }
                            } else {
                                item(key = "empty") { EmptyHistory() }
                            }

                            // ---- Whose history is saved (always reachable, even when empty) ----
                            item(key = "tracking") {
                                StaggeredEntry(index = 8, animate = animate) {
                                    TrackingCard(
                                        customId = customId,
                                        savedLoginId = savedLoginId,
                                        onClick = {
                                            haptic(HapticType.CLICK)
                                            showIdDialog = true
                                        }
                                    )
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
                }
            }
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
// Header card + top-bar pill
// ---------------------------------------------------------------------------------------

@Composable
private fun ProfileCard(user: FoodHistoryUser?, stats: HistoryStats, modifier: Modifier = Modifier) {
    val onContainer = MaterialTheme.colorScheme.onPrimaryContainer
    Card(
        modifier = modifier,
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

/** The collapsed form of the profile card: the student's name (+ ID when it fits). */
@Composable
private fun ProfilePill(name: String, id: String?, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.widthIn(max = 220.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.primaryContainer
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            MultiScriptText(
                text = name,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (id != null) {
                Text(
                    "ID $id",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f),
                    maxLines = 1,
                    softWrap = false
                )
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
// History tracking (moved here from the Settings long-press reset menu)
// ---------------------------------------------------------------------------------------

@Composable
private fun TrackingCard(
    customId: String,
    savedLoginId: String,
    onClick: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth(), elevation = CardDefaults.cardElevation(4.dp)) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onClick)
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Icon(Icons.Default.Badge, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f)) {
                    Text("Food history ID", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        when {
                            customId.isNotEmpty() -> "Saving history for ID $customId"
                            savedLoginId.isNotEmpty() -> "Following the saved login (ID $savedLoginId)"
                            else -> "No login is saved on this device"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    Icons.Default.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant
            )
            Text(
                "Only this student's meals are saved, and only while they are the one logged in. " +
                    "Leave it unset to follow the account whose login is remembered on this device.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

/**
 * Asks which student id the food history is saved for. Only that student's reservations are
 * stored, so this decides whose menu is kept (empty = the account whose login is remembered).
 */
@Composable
private fun HistoryIdDialog(
    current: String,
    haptic: (HapticType) -> Unit,
    onSave: (String) -> Unit,
    onUseSavedLogin: () -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf(current) }
    val cleaned = normalizePersianDigits(text).trim()
    val valid = cleaned.isNotEmpty() && cleaned.all { it in '0'..'9' }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Badge, contentDescription = null) },
        title = { Text("Food history ID") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "The food history is only saved for this student ID, and only while that " +
                        "student is the one logged in. Leave it unset to follow the account " +
                        "whose login is remembered on this device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { new -> text = new.filter { it.isDigit() }.take(20) },
                    label = { Text("Student ID") },
                    singleLine = true,
                    isError = text.isNotEmpty() && !valid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    haptic(HapticType.SUCCESS)
                    onSave(cleaned)
                }
            ) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (current.isNotEmpty()) {
                    TextButton(onClick = {
                        haptic(HapticType.CLICK)
                        onUseSavedLogin()
                    }) { Text("Use saved login") }
                }
                TextButton(onClick = {
                    haptic(HapticType.CLICK)
                    onDismiss()
                }) { Text("Cancel") }
            }
        }
    )
}

// ---------------------------------------------------------------------------------------
// Empty state
// ---------------------------------------------------------------------------------------

@Composable
private fun EmptyHistory() {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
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
                "while your login is remembered on this device. To keep history for a " +
                "different student, set their ID in the Food history ID card below.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}