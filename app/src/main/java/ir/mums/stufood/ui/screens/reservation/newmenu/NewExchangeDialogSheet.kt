package ir.mums.stufood.ui.screens.reservation.newmenu

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import ir.mums.stufood.ui.components.LoadingDots
import ir.mums.stufood.ui.components.MultiScriptText
import ir.mums.stufood.ui.components.HapticType
import ir.mums.stufood.data.reservation.NewExchangeType
import ir.mums.stufood.ui.components.DropdownField

@Composable
internal fun NewExchangeDialogSheet(
    state: ExchangeDialogState,
    vm: NewReservationViewModel,
    haptic: (HapticType) -> Unit
) {
    val selfChoices = remember(state.selfOptions) {
        listOf("انتخاب سلف" to "0") + state.selfOptions.map { it.name to it.id.toString() }
    }
    val foodChoices = remember(state.foodOptions) {
        listOf("انتخاب غذا" to "0") + state.foodOptions.map { it.name to it.id.toString() }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {

        AlertDialog(
            onDismissRequest = { if (!state.busy) vm.dismissExchange() },
            title = { MultiScriptText("تبادل غذا") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // ---- Exchange type ----
                    state.types.forEach { type ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = state.type == type.code,
                                    enabled = !state.busy,
                                    onClick = { vm.selectExchangeType(type.code) }
                                ),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = state.type == type.code,
                                onClick = { 
                                    haptic(HapticType.TICK)
                                    vm.selectExchangeType(type.code) 
                                },
                                enabled = !state.busy
                            )
                            MultiScriptText(type.label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }

                    MultiScriptText(
                        "آیا از درخواست تبادل/تعویض اطمینان دارید؟ " +
                            "فقط در صورت لغو تبادل/تعویض، امکان دریافت غذای خود را دارید " +
                            "در صورت عدم تبادل/تعویض و عدم دریافت غذا، طبق قوانین جریمه خواهید شد",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // ---- "تعویض غذا": swap for a specific cafeteria + food ----
                    if (state.type == NewExchangeType.SWAP_FOR_FOOD) {
                        DropdownField(
                            label = "سلف", 
                            options = selfChoices,
                            selectedValue = state.selfId.toString(),
                            enabled = !state.busy,
                            onSelected = { vm.selectExchangeSelf(it.toIntOrNull() ?: 0) },
                            haptic = haptic
                        )
                        DropdownField(
                            label = "انتخاب غذا برای معاوضه",
                            options = foodChoices,
                            selectedValue = state.foodChoiceId.toString(),
                            enabled = !state.busy && state.selfId > 0,
                            onSelected = { vm.selectExchangeFood(it.toIntOrNull() ?: 0) },
                            haptic = haptic
                        )
                    }

                    // ---- "تعویض غذا با سایرین": swap with a specific student ----
                    if (state.type == NewExchangeType.SWAP_WITH_STUDENT) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = state.studentNumber,
                                    onValueChange = { if (it.length <= 14) vm.updateExchangeStudentNumber(it) },
                                    label = { MultiScriptText("شماره دانشجوی مقصد") },
                                    singleLine = true,
                                    enabled = !state.busy,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedButton(
                                    onClick = { 
                                        haptic(HapticType.CLICK)
                                        vm.searchExchangeStudent() 
                                    },
                                    enabled = !state.busy && state.studentNumber.isNotBlank(),
                                    contentPadding = PaddingValues(horizontal = 16.dp)
                                ) {
                                    MultiScriptText("جستجو")
                                }
                            }
                            
                            // Display the server's response (e.g., "دانشجوی مقصد غذایی رزرو نکرده است")
                            state.searchMessage?.let {
                                MultiScriptText(
                                    text = it,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            
                            // Static warning text from the original HTML
                            MultiScriptText(
                                text = "در صورت تایید دانشجوی مقصد برای تعویض اختصاصی غذاها با هم تعویض خواهند شد",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }

                    state.error?.let {
                        MultiScriptText(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    if (state.busy) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            LoadingDots(dotSize = 5.dp)
                            MultiScriptText("در حال ارسال…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { 
                    haptic(HapticType.CLICK)
                    vm.confirmExchange() 
                }, enabled = !state.busy) {
                    MultiScriptText("تایید و ثبت درخواست")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    haptic(HapticType.CLICK)
                    vm.dismissExchange()
                }, enabled = !state.busy) {
                    MultiScriptText("انصراف")
                }
            }
        )
    }    
}
