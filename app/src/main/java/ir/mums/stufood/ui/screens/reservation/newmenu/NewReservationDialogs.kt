package ir.mums.stufood.ui.screens.reservation.newmenu

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import ir.mums.stufood.ui.components.DropdownField
import ir.mums.stufood.ui.components.HapticType
import ir.mums.stufood.ui.components.LoadingDots
import ir.mums.stufood.ui.components.MultiScriptText

/** Yes/no prompt (cancel reservation / cancel exchange / deliver / reject delivery). */
@Composable
internal fun NewDeliveryConfirmDialog(
    title: String,
    text: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    haptic: (HapticType) -> Unit
) {
    // RTL like the exchange and comment dialogs (all of them show Persian text).
    NewRtl {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { MultiScriptText(title) },
            text = { MultiScriptText(text) },
            confirmButton = {
                TextButton(onClick = {
                    haptic(HapticType.HEAVY)
                    onConfirm()
                }) { MultiScriptText("بله") }
            },
            dismissButton = {
                TextButton(onClick = {
                    haptic(HapticType.CLICK)
                    onDismiss()
                }) { MultiScriptText("خیر") }
            }
        )
    }
}

/** "ثبت نظر": title, subject and text for a food that was received today. */
@Composable
internal fun NewCommentDialog(
    draft: CommentDraftState,
    subjects: List<ir.mums.stufood.data.reservation.NewOption>,
    onChange: (title: String?, subjectId: Int?, text: String?) -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit,
    haptic: (HapticType) -> Unit
) {
    val subjectChoices = remember(subjects) {
        listOf("انتخاب نمایید" to "0") + subjects.map { it.name to it.id.toString() }
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { MultiScriptText("ثبت نظر") },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = draft.title,
                        onValueChange = { onChange(it, null, null) },
                        label = { MultiScriptText("عنوان") },
                        singleLine = true,
                        enabled = !draft.busy,
                        modifier = Modifier.fillMaxWidth()
                    )
                    DropdownField(
                        label = "موضوع",
                        options = subjectChoices,
                        selectedValue = draft.subjectId.toString(),
                        enabled = !draft.busy,
                        onSelected = { onChange(null, it.toIntOrNull() ?: 0, null) },
                        haptic = haptic
                    )
                    OutlinedTextField(
                        value = draft.text,
                        onValueChange = { onChange(null, null, it) },
                        label = { MultiScriptText("شرح") },
                        enabled = !draft.busy,
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    draft.error?.let {
                        MultiScriptText(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    if (draft.busy) LoadingDots(dotSize = 5.dp)
                }
            },
            confirmButton = {
                TextButton(onClick = { haptic(HapticType.CLICK); onSubmit() }, enabled = !draft.busy) {
                    MultiScriptText("ثبت")
                }
            },
            dismissButton = {
                TextButton(onClick = { haptic(HapticType.CLICK); onDismiss() }, enabled = !draft.busy) {
                    MultiScriptText("انصراف")
                }
            }
        )
    }
}


