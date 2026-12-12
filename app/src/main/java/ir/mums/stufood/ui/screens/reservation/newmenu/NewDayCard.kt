package ir.mums.stufood.ui.screens.reservation.newmenu

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ir.mums.stufood.data.reservation.NewDayHeader
import ir.mums.stufood.ui.components.DropdownField
import ir.mums.stufood.ui.components.HapticType
import ir.mums.stufood.ui.components.LoadingDots
import ir.mums.stufood.ui.components.MultiScriptText

@Composable
internal fun NewDayCard(
    day: NewDayUi,
    enabled: Boolean,
    isBusy: Boolean,
    mealSelected: Boolean,
    vm: NewReservationViewModel,
    bounceParams: NewBounceParams,
    haptic: (HapticType) -> Unit
) {
    // Food cards show the site's (always Persian) data, so they are laid out right-to-left:
    // date + lock on the right, status badge on the left, radios on the right.
    NewRtl {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(
                animationSpec = spring(
                    dampingRatio = bounceParams.dayCardDamping,
                    stiffness = bounceParams.dayCardStiffness
                )
            ),
        elevation = CardDefaults.cardElevation(4.dp),
        // Today's card is outlined so it can be found at a glance.
        border = if (day.isToday) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // ---- Header: date (+ lock icon, + "today" chip) at the start, status badge
            // (or a busy spinner while this specific day is mid-postback) at the end ----
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MultiScriptText("${day.day.dayName} ${day.day.date}", style = MaterialTheme.typography.titleMedium)
                    if (day.day.isPast || !day.day.canReserve) {
                        Icon(
                            Icons.Default.Lock,
                            contentDescription = "قفل شده",
                            // Past days are simply over: neutral. Only a missed cutoff is "error".
                            tint = if (day.day.isPast) MaterialTheme.colorScheme.onSurfaceVariant
                            else MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    if (day.isToday) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            shape = CircleShape
                        ) {
                            MultiScriptText(
                                "امروز",
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                if (isBusy) {
                    LoadingDots(dotSize = 5.dp)
                } else {
                    day.day.header?.let { header ->
                        NewStatusBadgeChip(header = header)
                    }
                }
            }

            // Reacts to whatever comes back from the server: when this day's data
            // changes (new status, new options, etc.) the old content fades+shrinks
            // out and the new content springs in, resizing the card as it goes — but
            // only when it's genuinely the same day being updated. If a different day
            // now occupies this slot (page reload / week nav / meal change), the outer
            // entrance stagger already animates its arrival, so this snaps instantly
            // instead of piling a second animation on top of it.
            AnimatedContent(
                targetState = day,
                transitionSpec = {
                    val sameDay = initialState.index == targetState.index &&
                        initialState.day.date == targetState.day.date

                    if (sameDay) {
                        // Reusable soft spring spec for both scale and size change
                        val softSpring = spring<Float>(
                            dampingRatio = bounceParams.contentDamping, 
                            stiffness = bounceParams.contentStiffness
                        )

                        (fadeIn(tween(220, delayMillis = 90)) + 
                        scaleIn(
                            animationSpec = softSpring,
                            initialScale = bounceParams.scaleInInitial
                        ))
                            .togetherWith(fadeOut(tween(90)))
                            .using(
                                SizeTransform(clip = false) { _, _ ->
                                    spring(
                                        dampingRatio = bounceParams.contentDamping, 
                                        stiffness = bounceParams.contentStiffness
                                    )
                                }
                            )
                    } else {
                        EnterTransition.None
                            .togetherWith(ExitTransition.None)
                            .using(SizeTransform(clip = false) { _, _ -> snap() })
                    }
                },
                label = "dayCardContent"
            ) { animatedDay ->
                NewDayBody(
                    ui = animatedDay,
                    enabled = enabled,
                    mealSelected = mealSelected,
                    vm = vm,
                    haptic = haptic
                )
            }
        }
    }
    }
}

/** The part of a day card that changes with the server's data (what the old menu switches on `DayStatus` for). */
@Composable
private fun NewDayBody(
    ui: NewDayUi,
    enabled: Boolean,
    mealSelected: Boolean,
    vm: NewReservationViewModel,
    haptic: (HapticType) -> Unit
) {
    val d = ui.day
    val received = d.header == NewDayHeader.RECEIVED || d.header == NewDayHeader.NOT_RECEIVED

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            // Day sale: the site's own menu text replaces the food list.
            d.hasDaySale -> MultiScriptText(
                text = d.daySale,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary
            )

            // Past day, or a food that was already received / not received: read-only list.
            d.isPast || received -> NewFoodList(
                day = d,
                options = ui.foods,
                selectable = false,
                onSelect = {},
                onCancel = {},
                onRequestExchange = { vm.openExchange(ui.index, it) },
                onCancelExchange = { vm.requestCancelExchange(ui.index, it) },
                haptic = haptic
            )

            // Nothing can be done on this day and nothing is reserved.
            !d.canReserve && !d.canChangeSelf && !d.hasReservation -> Unit

            // The site offers no cafeteria for this day.
            ui.selfId == 0 && d.selfOptions.isEmpty() -> Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                MultiScriptText(
                    "غذایی برای این روز تعریف نشده است",
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            // No cafeteria picked yet.
            ui.selfId == 0 -> if (mealSelected) {
                DropdownField(
                    label = "انتخاب سلف",
                    options = selfChoices(ui),
                    selectedValue = "0",
                    enabled = enabled && ui.canPickSelf,
                    onSelected = { vm.changeSelf(ui.index, it.toIntOrNull() ?: 0) },
                    haptic = haptic
                )
            }

            // Cafeteria picked: pick / change / cancel the food.
            else -> if (mealSelected) {
                if (d.selfOptions.isNotEmpty()) {
                    DropdownField(
                        label = "سلف انتخاب شده",
                        options = selfChoices(ui),
                        selectedValue = ui.selfId.toString(),
                        enabled = enabled && ui.canPickSelf,
                        onSelected = { vm.changeSelf(ui.index, it.toIntOrNull() ?: 0) },
                        haptic = haptic
                    )
                }
                if (ui.subSelfOptions.isNotEmpty()) {
                    val subChoices = remember(ui.subSelfOptions) {
                        listOf("تحویل در سلف" to "0") + ui.subSelfOptions.map { it.name to it.id.toString() }
                    }
                    DropdownField(
                        label = "زیرسلف",
                        options = subChoices,
                        selectedValue = ui.subSelfId.toString(),
                        enabled = enabled && d.canChangeSelf,
                        onSelected = { vm.changeSubSelf(ui.index, it.toIntOrNull() ?: 0) },
                        haptic = haptic
                    )
                }

                when (ui.foodsPhase) {
                    FoodsPhase.LOADING, FoodsPhase.NEEDS_SELF -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        LoadingDots(dotSize = 5.dp)
                        MultiScriptText("در حال دریافت غذاها…", style = MaterialTheme.typography.bodySmall)
                    }

                    FoodsPhase.FAILED -> Row(verticalAlignment = Alignment.CenterVertically) {
                        MultiScriptText(
                            "خطا در دریافت غذاها.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = {
                            haptic(HapticType.CLICK)
                            vm.retryDay(ui.index)
                        }) { MultiScriptText("تلاش مجدد") }
                    }

                    FoodsPhase.LOADED -> if (ui.foods.isEmpty()) {
                        MultiScriptText(
                            "برای این سلف و زیرسلف غذایی ثبت نشده است.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        NewFoodList(
                            day = d,
                            options = ui.foods,
                            selectable = enabled,
                            onSelect = { vm.reserve(ui.index, it) },
                            onCancel = { vm.requestCancelReservation(ui.index, it) },
                            onRequestExchange = { vm.openExchange(ui.index, it) },
                            onCancelExchange = { vm.requestCancelExchange(ui.index, it) },
                            actionsEnabled = enabled,
                            haptic = haptic
                        )
                    }
                }
            }
        }

        NewDayFooter(ui = ui, enabled = enabled, vm = vm, haptic = haptic)
    }
}

/** Deliver / reject / comment: only the new site offers these; shown only when the site allows them. */
@Composable
private fun NewDayFooter(ui: NewDayUi, enabled: Boolean, vm: NewReservationViewModel, haptic: (HapticType) -> Unit) {
    val d = ui.day
    val showDeliver = d.hasReservation && d.allowDelivery
    val showReject = d.allowNotDelivery
    val showComment = vm.commentBsid(ui) > 0
    if (!showDeliver && !showReject && !showComment) return

    // Equal-height buttons even if one label wraps to two lines.
    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (showDeliver) {
            OutlinedButton(
                onClick = { haptic(HapticType.CLICK); vm.requestDeliver(ui.index) },
                enabled = enabled,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                contentPadding = PaddingValues(horizontal = 8.dp)
            ) { FooterLabel("تحویل غذا") }
        }
        if (showReject) {
            OutlinedButton(
                onClick = { haptic(HapticType.CLICK); vm.requestRejectDelivery(ui.index) },
                enabled = enabled,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                contentPadding = PaddingValues(horizontal = 8.dp)
            ) { FooterLabel("عدم تحویل غذا") }
        }
        if (showComment) {
            OutlinedButton(
                onClick = { haptic(HapticType.CLICK); vm.openComment(ui.index) },
                enabled = enabled,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                contentPadding = PaddingValues(horizontal = 8.dp)
            ) { FooterLabel("ثبت نظر") }
        }
    }
}

@Composable
private fun FooterLabel(text: String) =
    MultiScriptText(text, style = LocalTextStyle.current.copy(textAlign = TextAlign.Center))

@Composable
private fun selfChoices(ui: NewDayUi): List<Pair<String, String>> =
    remember(ui.day.selfOptions) {
        listOf("انتخاب سلف" to "0") + ui.day.selfOptions.map { it.name to it.id.toString() }
    }


