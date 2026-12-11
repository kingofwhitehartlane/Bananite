package ir.mums.stufood.ui.screens.reservation.newmenu

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.RemoveCircle
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ir.mums.stufood.ui.components.MultiScriptText
import ir.mums.stufood.ui.components.HapticType
import ir.mums.stufood.data.reservation.NewFood
import ir.mums.stufood.util.Money

import ir.mums.stufood.data.reservation.NewDay

@Composable
internal fun NewFoodList(
    day: NewDay,
    options: List<NewFood>,
    selectable: Boolean,
    onSelect: (NewFood) -> Unit,
    onCancel: (NewFood) -> Unit,
    onRequestExchange: ((NewFood) -> Unit)? = null,
    onCancelExchange: ((NewFood) -> Unit)? = null,
    /** False while a request for this day is in flight: the exchange buttons are greyed out. */
    actionsEnabled: Boolean = true,
    haptic: (HapticType) -> Unit
) {
    if (options.isEmpty()) return
    // A food can only be picked while the site allows reserving the day, and never once it was received.
    fun NewFood.isDisabled() = !day.canReserve || received
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { option ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .let {
                        if (selectable && !option.isDisabled()) {
                            it.selectable(selected = option.selected, onClick = { onSelect(option) })
                        } else it
                    }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = option.selected,
                    onClick = if (selectable && !option.isDisabled()) { 
                        { 
                            haptic(HapticType.TICK)
                            onSelect(option) 
                        } 
                    } else null,
                    enabled = selectable && !option.isDisabled()
                )
                Column(modifier = Modifier.weight(1f)) {
                    MultiScriptText(option.name, style = MaterialTheme.typography.bodyMedium)
                    option.priceRial?.let { rial ->
                        val it = Money.formatRialAsToman(rial)
                        MultiScriptText(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }

                    // ---- Food exchange. Like the site, the server's two flags alone decide which
                    // button shows: allowSellFood -> offer it ("تبادل غذا"); cancelSellFood -> an
                    // offer is already placed, so show that and let the user withdraw it. ----
                    if (option.cancelSell && onCancelExchange != null) {
                        Row(
                            modifier = Modifier.padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            NewStatusBadgeChip(text = "در انتظار تبادل")
                            TextButton(
                                onClick = {
                                    haptic(HapticType.HEAVY)
                                    onCancelExchange(option)
                                },
                                enabled = actionsEnabled,
                                contentPadding = PaddingValues(horizontal = 8.dp),
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                MultiScriptText("انصراف از تبادل", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    } else if (option.allowSell && onRequestExchange != null) {
                        TextButton(
                            onClick = {
                                haptic(HapticType.CLICK)
                                onRequestExchange(option)
                            },
                            enabled = actionsEnabled,
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            MultiScriptText("تبادل غذا", style = MaterialTheme.typography.labelLarge)
                        }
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
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
            HorizontalDivider()
        }
    }
}
