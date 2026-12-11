package ir.mums.stufood.ui.screens.reservation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import ir.mums.stufood.ui.screens.legacy.ReservationScreen as LegacyReservationScreen
import ir.mums.stufood.ui.screens.reservation.newmenu.NewReservationScreen

/**
 * What the "Reserve Food" destination shows.
 *
 * Entering the screen always opens the NEW menu. A button at the very bottom of the new
 * menu switches to the OLD one (old site pages and requests). Back from the old menu
 * returns to the new menu; back from the new menu leaves the screen. The choice is
 * deliberately not remembered: coming back later starts on the new menu again.
 *
 * ─── Removing the old menu later ───────────────────────────────────────────────────
 * See docs/REMOVING_LEGACY_RESERVATION.md. In short, everything old lives in
 * `ui/screens/legacy/` and `data/legacy/`; this file is the ONLY place in the UI that
 * references it. Delete the `LegacyReservationScreen` import and the `if (showOldMenu)`
 * branch, and pass `onSwitchToOldMenu = null` (which also hides the button).
 */
@Composable
fun ReservationHost(onBack: () -> Unit) {
    var showOldMenu by rememberSaveable { mutableStateOf(false) }

    // LEGACY-REMOVAL: back inside the old menu goes to the new menu.
    BackHandler(enabled = showOldMenu) { showOldMenu = false }

    Crossfade(targetState = showOldMenu, label = "reservationMenu") { old ->
        if (old) {
            // LEGACY-REMOVAL: delete this branch.
            LegacyReservationScreen(onBack = { showOldMenu = false })
        } else {
            NewReservationScreen(
                onBack = onBack,
                onSwitchToOldMenu = { showOldMenu = true }   // LEGACY-REMOVAL: pass null
            )
        }
    }
}
