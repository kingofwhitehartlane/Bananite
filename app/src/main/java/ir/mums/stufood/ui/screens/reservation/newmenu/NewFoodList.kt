package ir.mums.stufood.ui.screens.reservation.newmenu

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RateReview
import androidx.compose.material.icons.filled.RemoveCircle
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import ir.mums.stufood.data.reservation.NewDay
import ir.mums.stufood.data.reservation.NewFood
import ir.mums.stufood.ui.components.HapticType
import ir.mums.stufood.ui.components.MultiScriptText
import ir.mums.stufood.util.Money

@Composable
internal fun NewFoodList(
    day: NewDay,
    options: List<NewFood>,
    selectable: Boolean,
    onSelect: (NewFood) -> Unit,
    onCancel: (NewFood) -> Unit,
    onRequestExchange: ((NewFood) -> Unit)? = null,
    onCancelExchange: ((NewFood) -> Unit)? = null,
    /** False while a request for this day is in flight: the exchange buttons are disabled. */
    actionsEnabled: Boolean = true,
    /** bsid of the food that can be commented on ("ثبت نظر"); 0 when none. */
    commentBsid: Long = 0L,
    onComment: (() -> Unit)? = null,
    haptic: (HapticType) -> Unit
) {
    if (options.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        options.forEachIndexed { index, option ->
            // Divider only BETWEEN foods (no dangling line under the last one).
            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            NewFoodRow(
                day = day,
                option = option,
                selectable = selectable,
                onSelect = onSelect,
                onCancel = onCancel,
                onRequestExchange = onRequestExchange,
                onCancelExchange = onCancelExchange,
                canComment = onComment != null && commentBsid > 0 && option.bsid == commentBsid,
                onComment = onComment,
                actionsEnabled = actionsEnabled,
                haptic = haptic
            )
        }
    }
}

@Composable
private fun NewFoodRow(
    day: NewDay,
    option: NewFood,
    selectable: Boolean,
    actionsEnabled: Boolean,
    onSelect: (NewFood) -> Unit,
    onCancel: (NewFood) -> Unit,
    onRequestExchange: ((NewFood) -> Unit)?,
    onCancelExchange: ((NewFood) -> Unit)?,
    canComment: Boolean,
    onComment: (() -> Unit)?,
    haptic: (HapticType) -> Unit
) {
    // A food can only be picked while the site allows reserving the day, and never once it was received.
    val interactive = selectable && day.canReserve && !option.received
    val scheme = MaterialTheme.colorScheme

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .let {
                if (interactive) {
                    // ONE click target for the whole row (the radio itself is display-only), so the
                    // haptic, the ripple and the accessibility role are the same wherever you tap.
                    it.selectable(
                        selected = option.selected,
                        role = Role.RadioButton,
                        onClick = {
                            // Tapping the already-reserved food is a no-op (no needless postback).
                            if (!option.selected) {
                                haptic(HapticType.TICK)
                                onSelect(option)
                            }
                        }
                    )
                } else it
            }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = option.selected,
            onClick = null,
            enabled = interactive,
            colors = RadioButtonDefaults.colors(
                // A locked/past reservation must still read clearly as "this is yours".
                disabledSelectedColor = scheme.primary.copy(alpha = 0.7f)
            )
        )
        Column(modifier = Modifier.weight(1f)) {
            MultiScriptText(option.name, style = MaterialTheme.typography.bodyMedium)
            option.priceRial?.let { rial ->
                MultiScriptText(
                    Money.formatRialAsToman(rial),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }
        }

        // ---- Comment ("ثبت نظر"): only for the received food the site allows a comment on ----
        if (canComment && onComment != null) {
            IconButton(
                onClick = {
                    haptic(HapticType.CLICK)
                    onComment()
                },
                enabled = actionsEnabled
            ) {
                Icon(
                    Icons.Default.RateReview,
                    contentDescription = "ثبت نظر",
                    tint = scheme.primary
                )
            }
        }

        // ---- Cancel reservation outright (only when the site allows it) ----
        if (option.selected && day.canCancel && !option.received && option.bsid > 0) {
            IconButton(onClick = {
                haptic(HapticType.HEAVY)
                onCancel(option)
            }) {
                Icon(
                    Icons.Default.RemoveCircle,
                    contentDescription = "کنسل رزرو",
                    tint = scheme.error
                )
            }
        }

        // ---- Food exchange: offer it ("درخواست تبادل با دانشجویان"), or
        // withdraw an already-placed offer ("انصراف از تبادل غذا") ----
        if (option.selected && option.allowSell && onRequestExchange != null) {
            IconButton(
                onClick = {
                    haptic(HapticType.CLICK)
                    onRequestExchange(option)
                },
                enabled = actionsEnabled
            ) {
                Icon(
                    Icons.Default.SwapHoriz,
                    contentDescription = "درخواست تبادل با دانشجویان",
                    tint = scheme.primary
                )
            }
        }
        if (option.selected && option.cancelSell && onCancelExchange != null) {
            IconButton(
                onClick = {
                    haptic(HapticType.CLICK)
                    onCancelExchange(option)
                },
                enabled = actionsEnabled
            ) {
                Icon(
                    Icons.Default.SwapHoriz,
                    contentDescription = "انصراف از تبادل غذا",
                    tint = scheme.error
                )
            }
        }
    }
}