package ir.mums.stufood.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Read-only dropdown used by both reservation menus. [options] are (label, value) pairs;
 * the label is drawn with [MultiScriptText] so Persian and Latin text each get their font.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DropdownField(
    label: String,
    options: List<Pair<String, String>>,
    selectedValue: String,
    enabled: Boolean,
    onSelected: (String) -> Unit,
    haptic: (HapticType) -> Unit,
    /** Persian dropdowns (site data like meals and selfs) are always right-to-left; English ones follow the app. */
    forceRtl: Boolean = options.any { opt -> opt.first.any { c -> c in '\u0600'..'\u06FF' } }
) {
    var expanded by remember { mutableStateOf(false) }
    // Fallback to "انتخاب کنید" if the value is "0" but somehow missing from options
    val selectedLabel = options.firstOrNull { it.second == selectedValue }?.first ?: if (selectedValue == "0") "انتخاب کنید" else selectedValue
    
    // ExposedDropdownMenuBox MUST be the direct parent of ExposedDropdownMenu 
    // to provide the correct Composable context and avoid compilation errors.
    CompositionLocalProvider(
        LocalLayoutDirection provides if (forceRtl) LayoutDirection.Rtl else LocalLayoutDirection.current
    ) {
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { if (enabled) expanded = !expanded }
    ) {
        // We use a Box to layer two components on top of each other.
        // This Box also acts as the menu anchor and handles click events.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(MenuAnchorType.PrimaryNotEditable) // Links this box to the dropdown menu positioning
                .clickable(enabled = enabled) { expanded = !expanded } // Makes the whole field clickable
        ) {
            // LAYER 1: The structural OutlinedTextField
            // It handles the border, floating label animation, and trailing icon.
            OutlinedTextField(
                value = selectedLabel, // Passed so the label floats up correctly when text exists
                onValueChange = {},
                readOnly = true,
                enabled = enabled,
                label = { MultiScriptText(label) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                modifier = Modifier.fillMaxWidth(),
                colors = TextFieldDefaults.colors(
                    // We make the default text transparent to prevent visual overlap 
                    // with our custom font layer below.
                    focusedTextColor = Color.Transparent,
                    unfocusedTextColor = Color.Transparent,
                    disabledTextColor = Color.Transparent,
                    errorTextColor = Color.Transparent,
                    // Make container colors transparent for a seamless look with the dialog background
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                    errorContainerColor = Color.Transparent,
                    cursorColor = Color.Transparent
                )
            )

            // LAYER 2: The custom font text overlay
            // This renders the actual text using MultiScriptText, ensuring correct 
            // font switching between Persian (Ganjnameh) and Latin (Montserrat).
            MultiScriptText(
                text = selectedLabel,
                modifier = Modifier
                    .align(Alignment.CenterStart) // Aligns text to the start, matching standard TextField behavior
                    // These padding values closely mimic the default internal padding of an M3 OutlinedTextField
                    .padding(start = 16.dp, end = 48.dp, top = 20.dp, bottom = 8.dp),
                style = MaterialTheme.typography.bodyLarge
            )
        }

        // Changed back from DropdownMenu -> ExposedDropdownMenu, which is what
        // gives it the anchor-matching full width.
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { (optLabel, optValue) ->
                DropdownMenuItem(
                    text = { MultiScriptText(optLabel) },
                    onClick = {
                        haptic(HapticType.CLICK)
                        onSelected(optValue)
                        expanded = false
                    }
                )
            }
        }
    }
    }
}
