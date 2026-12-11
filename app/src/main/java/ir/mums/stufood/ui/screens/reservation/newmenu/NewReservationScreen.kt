package ir.mums.stufood.ui.screens.reservation.newmenu

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import ir.mums.stufood.ui.components.LoadingDots
import ir.mums.stufood.ui.components.MultiScriptText
import ir.mums.stufood.ui.components.HapticType
import ir.mums.stufood.ui.components.rememberHapticFeedback
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.material3.Button

private val CreditCollapseRange = 76.dp

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
fun NewReservationScreen(
    onBack: () -> Unit,
    /** Null hides the "switch to the old menu" button (used once the old menu is removed). */
    onSwitchToOldMenu: (() -> Unit)?,
    vm: NewReservationViewModel = viewModel()
) {
    val state by vm.state.collectAsState()
    val refreshing by vm.refreshing.collectAsState()
    val status by vm.statusText.collectAsState()
    val confirmation by vm.confirmation.collectAsState()
    val comment by vm.comment.collectAsState()
    val exchangeDialog by vm.exchangeDialog.collectAsState()
    val busyDayIndex = state.busyDays.firstOrNull()
    val bounciness by vm.effectiveBounciness.collectAsState()
    val bounceParams = remember(bounciness) { newBounceParamsFor(bounciness) }
    val creditTransitionType by vm.effectiveCreditTransitionType.collectAsState()
    val morphMode = creditTransitionType == "morph"
    val snackbarHost = remember { SnackbarHostState() }

    val hapticEnabled by vm.hapticFeedbackEnabled.collectAsState(initial = true)
    val haptic = rememberHapticFeedback(enabled = hapticEnabled)

    LaunchedEffect(Unit) { vm.messages.collect { snackbarHost.showSnackbar(it) } }
    LaunchedEffect(Unit) { vm.load() }

    // Anything page-wide in flight (first load, pull-to-refresh, week / meal change) dims the
    // controls and shows the status line, exactly like the old menu's "Working" state.
    val ready = state.phase == PagePhase.READY
    val dimmed = ready && (refreshing || state.weekPhase == WeekPhase.LOADING)
    val working = dimmed || state.phase == PagePhase.LOADING

    // --- HAPTIC LOADING HEARTBEAT & SUCCESS PULSE ---
    LaunchedEffect(working) {
        if (working) {
            // 1. Initial acknowledgment
            haptic(HapticType.TICK)

            // 2. Heartbeat if it takes a while
            delay(1500)
            while (true) {
                haptic(HapticType.TICK)
                delay(1500)
            }
        } else if (ready) {
            // 3. Success pulse when data arrives
            haptic(HapticType.SUCCESS)
        }
    }

    val scrollState = rememberScrollState()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val collapseRangePx = with(density) { CreditCollapseRange.toPx() }

    var collapsedPx by remember { mutableStateOf(0f) }
    val collapseFraction by remember { derivedStateOf { (collapsedPx / collapseRangePx).coerceIn(0f, 1f) } }
    // NEW — only ever true once fully settled at the collapsed edge (see settleToNearestEdge()),
    // so this can never land on a half-morphed frame no matter how the drag/fling behaves.
    val creditCollapsedForMorph by remember { derivedStateOf { collapseFraction >= 1f } }
    val settleScope = rememberCoroutineScope()
    var settleJob: Job? by remember { mutableStateOf(null) }

    fun settleToNearestEdge() {
        if (collapsedPx > 0f && collapsedPx < collapseRangePx) {
            val target = if (collapsedPx > collapseRangePx / 2f) collapseRangePx else 0f
            settleJob = settleScope.launch {
                animate(
                    initialValue = collapsedPx,
                    targetValue = target,
                    animationSpec = spring(
                        dampingRatio = bounceParams.settleDamping,
                        stiffness = bounceParams.settleStiffness
                    )
                ) { value, _ -> collapsedPx = value }
            }
        }
    }

    val nestedScrollConnection = remember {
        object : NestedScrollConnection {
            // Collapsing: intercepted BEFORE the list moves, so the list stays at its
            // own offset 0 for as long as there's still header left to collapse.
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                settleJob?.cancel() // a new drag always takes over from any in-progress settle
                val delta = available.y
                if (delta >= 0f) return Offset.Zero // upward drag: let the list have first go (see onPostScroll)
                if (collapsedPx >= collapseRangePx) return Offset.Zero
                val target = (collapsedPx - delta).coerceIn(0f, collapseRangePx)
                val consumed = target - collapsedPx
                collapsedPx = target
                return Offset(0f, -consumed)
            }

            // Expanding: only the LEFTOVER after the list already consumed everything
            // it could — i.e. only once the list is already at its own top.
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                settleJob?.cancel() // a new drag always takes over from any in-progress settle
                val leftover = available.y
                if (leftover <= 0f) return Offset.Zero
                if (collapsedPx <= 0f) return Offset.Zero
                val target = (collapsedPx - leftover).coerceIn(0f, collapseRangePx)
                val consumed2 = target - collapsedPx
                collapsedPx = target
                return Offset(0f, -consumed2)
            }

            // Gives the snap a head start the instant a fling begins, rather than
            // waiting for the fling to fully settle. This doesn't consume any of the
            // fling velocity, so the list's own momentum scroll is unaffected. The
            // `isScrollInProgress` effect below is the one that actually *guarantees*
            // the header always ends up on a hard edge — this is just an optimization
            // so it doesn't look laggy on a fast fling.
            override suspend fun onPreFling(available: Velocity): Velocity {
                settleToNearestEdge()
                return Velocity.Zero
            }
        }
    }

    // Belt-and-suspenders for "no middle ground": whenever the list's own scroll
    // gesture ends — drag released with no fling, fling finished, programmatic
    // scroll, anything — and the header was left mid-collapse, snap it the rest of
    // the way. onPreFling only fires for flings with enough velocity; a slow,
    // deliberate drag-and-release can end without ever triggering it, which is
    // exactly the "stuck half-faded" case this closes.
    LaunchedEffect(scrollState.isScrollInProgress) {
        if (!scrollState.isScrollInProgress) {
            settleToNearestEdge()
        }
    }

    (confirmation as? PendingConfirmation.CancelReservation)?.let {
        AlertDialog(
            onDismissRequest = vm::dismissConfirmation,
            title = { MultiScriptText("کنسل رزرو") },
            text = { MultiScriptText("آیا از کنسل کردن غذا اطمینان دارید؟") },
            confirmButton = {
                TextButton(onClick = {
                    haptic(HapticType.HEAVY)
                    vm.confirm()
                }) { MultiScriptText("بله") }
            },
            dismissButton = {
                TextButton(onClick = {
                    haptic(HapticType.CLICK)
                    vm.dismissConfirmation()
                }) { MultiScriptText("خیر") }
            }
        )
    }

    (confirmation as? PendingConfirmation.CancelExchange)?.let {
        AlertDialog(
            onDismissRequest = vm::dismissConfirmation,
            title = { MultiScriptText("لغو درخواست تبادل") }, 
            text = { MultiScriptText("آیا از انصراف از تبادل این وعده اطمینان دارید؟") },
            confirmButton = {
                TextButton(onClick = {
                    haptic(HapticType.HEAVY)
                    vm.confirm()
                }) { MultiScriptText("بله") }
            },
            dismissButton = {
                TextButton(onClick = {
                    haptic(HapticType.CLICK)
                    vm.dismissConfirmation()
                }) { MultiScriptText("خیر") }
            }
        )
    }

    (confirmation as? PendingConfirmation.Deliver)?.let {
        NewDeliveryConfirmDialog(
            title = "تحویل غذا",
            text = "آیا تحویل غذای رزروشده برای این روز را تأیید می‌کنید؟",
            onConfirm = vm::confirm,
            onDismiss = vm::dismissConfirmation,
            haptic = haptic
        )
    }

    (confirmation as? PendingConfirmation.RejectDelivery)?.let {
        NewDeliveryConfirmDialog(
            title = "عدم تحویل غذا",
            text = "آیا عدم تحویل غذای رزروشده برای این روز را تأیید می‌کنید؟",
            onConfirm = vm::confirm,
            onDismiss = vm::dismissConfirmation,
            haptic = haptic
        )
    }

    exchangeDialog?.let { dialogState ->
        NewExchangeDialogSheet(state = dialogState, vm = vm, haptic = haptic)
    }

    comment?.let { draft ->
        NewCommentDialog(
            draft = draft,
            subjects = state.commentSubjects,
            onChange = { title, subject, text -> vm.updateComment(title, subject, text) },
            onSubmit = vm::submitComment,
            onDismiss = vm::dismissComment,
            haptic = haptic
        )
    }

    val currentCredit = state.credit

    SharedTransitionLayout {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Reserve Food") },
                navigationIcon = {
                    IconButton(onClick = {
                        haptic(HapticType.CLICK)
                        onBack()
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    currentCredit?.let { credit ->
                        if (morphMode) {
                            // NEW — the pill only appears once fully collapsed; sharedBounds
                            // morphs it out of the header card below.
                            AnimatedVisibility(
                                visible = creditCollapsedForMorph,
                                enter = fadeIn(tween(200)) + scaleIn(initialScale = 0.6f),
                                exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.6f)
                            ) {
                                Surface(
                                    modifier = Modifier
                                        .sharedBounds(
                                            rememberSharedContentState(key = "creditBalanceBounds"),
                                            animatedVisibilityScope = this
                                        )
                                        .padding(end = 12.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Text(
                                        text = credit,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        } else {
                            // UNCHANGED — original fade pill.
                            Surface(
                                modifier = Modifier
                                    .alpha(collapseFraction)
                                    .padding(end = 12.dp),
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = credit,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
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
        PullToRefreshBox(
            isRefreshing = dimmed,
            onRefresh = { 
                haptic(HapticType.CLICK)
                vm.load() 
            },
            modifier = Modifier.fillMaxSize().padding(padding)
        ) {
            if (state.phase != PagePhase.READY) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (state.phase == PagePhase.FAILED) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text("Couldn't load the reservation page.", style = MaterialTheme.typography.bodyLarge)
                            Button(onClick = {
                                haptic(HapticType.CLICK)
                                vm.load()
                            }) { Text("Try again") }
                            if (onSwitchToOldMenu != null) {
                                OutlinedButton(onClick = {
                                    haptic(HapticType.CLICK)
                                    onSwitchToOldMenu()
                                }) { Text("Use the old reservation menu") }
                            }
                        }
                    } else {
                        Row(
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LoadingDots()
                            Spacer(Modifier.width(12.dp))
                            Text("Loading…", style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(nestedScrollConnection)
                ) {
                    // ---- Collapsing credit header: a sibling ABOVE the scrollable
                    // list, not part of its content — this is what lets the nested
                    // scroll connection gate expand/collapse on the list's own top,
                    // instead of the header's height fighting with the list's own
                    // scroll offset. ----
                    state.credit?.let { credit ->
                        if (morphMode) {
                            // NEW — header only shows while NOT fully collapsed; sharedBounds
                            // morphs it into the toolbar pill above.
                            AnimatedVisibility(
                                visible = !creditCollapsedForMorph,
                                enter = fadeIn(tween(200)) + expandVertically(tween(220)),
                                exit = fadeOut(tween(120)) + shrinkVertically(tween(220))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 8.dp)
                                ) {
                                    Card(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .sharedBounds(
                                                rememberSharedContentState(key = "creditBalanceBounds"),
                                                animatedVisibilityScope = this@AnimatedVisibility
                                            ),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(18.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                "Credit Balance",
                                                style = MaterialTheme.typography.titleMedium,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                            Text(
                                                credit,
                                                style = MaterialTheme.typography.headlineSmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            // UNCHANGED — original fade/collapse header, byte-for-byte.
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = if (collapseFraction < 1f) 8.dp else 0.dp)
                                    .height(CreditCollapseRange * (1f - collapseFraction))
                                    .clipToBounds()
                            ) {
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .wrapContentHeight(unbounded = true, align = Alignment.Top)
                                        .alpha(1f - collapseFraction),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(18.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "Credit Balance",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                        AnimatedContent(
                                            targetState = credit,
                                            transitionSpec = {
                                                (slideInVertically(tween(220)) { h -> h / 2 } + fadeIn())
                                                    .togetherWith(slideOutVertically(tween(220)) { h -> -h / 2 } + fadeOut())
                                            },
                                            label = "creditRollCard"
                                        ) { c ->
                                            Text(
                                                c,
                                                style = MaterialTheme.typography.headlineSmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // ---- Scrollable body: meal/week card + day cards. One single
                    // call site regardless of dimmed/busy state — see the doc comment
                    // at the top of this file for why that matters. ----
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(scrollState)
                    ) {
                        NewReservationContent(
                            state = state,
                            dimmed = dimmed,
                            busyDayIndex = if (dimmed) null else busyDayIndex,
                            status = status,
                            vm = vm,
                            bounceParams = bounceParams,
                            haptic = haptic,
                            onSwitchToOldMenu = onSwitchToOldMenu
                        )
                    }
                }
            }
        }
    }
    }
}
