package ir.mums.stufood.ui.screens.reservation.newmenu

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection

/**
 * Bounciness levels for the reservation screen's springs. "medium" is byte-for-byte
 * what every spring on this screen used before this setting existed — it's the
 * default and nothing changes for users who don't touch the slider.
 */
internal data class NewBounceParams(
    val dayCardDamping: Float,
    val dayCardStiffness: Float,
    val contentDamping: Float,
    val contentStiffness: Float,
    val settleDamping: Float,
    val settleStiffness: Float,
    val scaleInInitial: Float
)

internal fun newBounceParamsFor(level: String): NewBounceParams = when (level) {
    "none" -> NewBounceParams( // NEW: Zero bounce/scale physics
        dayCardDamping = Spring.DampingRatioNoBouncy,
        dayCardStiffness = Spring.StiffnessMedium,
        contentDamping = Spring.DampingRatioNoBouncy,
        contentStiffness = Spring.StiffnessMedium,
        settleDamping = Spring.DampingRatioNoBouncy,
        settleStiffness = Spring.StiffnessMedium,
        scaleInInitial = 1f // 1f means no scale-in animation
    )
    "low" -> NewBounceParams(
        dayCardDamping = 0.9f,
        dayCardStiffness = Spring.StiffnessMediumLow,
        contentDamping = Spring.DampingRatioNoBouncy,
        contentStiffness = Spring.StiffnessMedium,
        settleDamping = Spring.DampingRatioNoBouncy,
        settleStiffness = Spring.StiffnessMedium,
        scaleInInitial = 0.98f
    )
    "high" -> NewBounceParams(
        dayCardDamping = Spring.DampingRatioHighBouncy,
        dayCardStiffness = Spring.StiffnessMediumLow,
        contentDamping = Spring.DampingRatioHighBouncy,
        contentStiffness = Spring.StiffnessLow,
        settleDamping = Spring.DampingRatioLowBouncy,
        settleStiffness = Spring.StiffnessMedium,
        scaleInInitial = 0.90f
    )
    else -> NewBounceParams( // "medium" — unchanged from today
        dayCardDamping = Spring.DampingRatioMediumBouncy,
        dayCardStiffness = Spring.StiffnessLow,
        contentDamping = Spring.DampingRatioLowBouncy,
        contentStiffness = Spring.StiffnessMediumLow,
        settleDamping = Spring.DampingRatioNoBouncy,
        settleStiffness = Spring.StiffnessMediumLow,
        scaleInInitial = 0.95f
    )
}

/**
 * Reservation screen.
 *
 * Days, their state, and the week-nav buttons are all read fresh from whatever the
 * server just sent — none of it is assumed to be a fixed shape, since the site
 * adds/removes days and locks/unlocks them (cutoffs, already-reserved, admin
 * changes, published/unpublished menus, etc.) on its own schedule.
 *
 * Animation notes:
 * - The credit header lives OUTSIDE the scrollable list (a sibling above it, not the
 *   list's first item). A [NestedScrollConnection] collapses it in `onPreScroll`
 *   (before the list itself moves) and only expands it back in `onPostScroll` — i.e.
 *   only once the list has been scrolled all the way back to its own top and has
 *   nothing left to give back. That's what keeps the top-bar pill from fading on
 *   every little upward wobble deep in the list: it can only react right at the edge
 *   where the big card would become visible again. While actively dragging it can sit
 *   at any partial collapse; the moment the drag/scroll ends — whether or not that
 *   happens to be a fling — a `LaunchedEffect` watching `scrollState.isScrollInProgress`
 *   snaps it the rest of the way to whichever end is closer, so it can never come to
 *   rest half-collapsed. `onPreFling` still gives it a head start on that snap the
 *   instant a fling begins (so it doesn't wait for the fling to fully finish), but the
 *   `isScrollInProgress` effect is what guarantees it always actually lands on a hard
 *   edge, fling or not.
 * - [ReservationScreen] always renders the day list through the *same* call to
 *   [ReservationContent], with `page`/`dimmed` as plain parameters that change value
 *   — never two different branches of a `when`. Two different branches are two
 *   different composition slots, so switching between them tears down and rebuilds
 *   the whole subtree (losing every day card's animation state and replaying its
 *   entrance transition). Keeping one call site means a loading transition just
 *   updates parameters in place; nothing remounts, so nothing flashes.
 * - Each day card's inner content is wrapped in an AnimatedContent keyed on the whole
 *   [DayInfo]. Its transitionSpec checks whether it's still the *same* day (same
 *   date/index — a per-day action just updated its content, so the nice fade+scale+
 *   resize plays) or a *different* day now occupying this slot (page reload, week
 *   nav, meal change bringing in a fresh set of days — the outer entrance stagger
 *   already animates that arrival, so this skips its own transition entirely rather
 *   than stacking a second animation on top of it).
 *
 * Food exchange ("تبادل غذا"): a checked-but-locked diet option can offer
 * `exchangeFieldName` (show "درخواست تبادل با دانشجویان") or, once a request has
 * already been placed, `cancelExchangeFieldName` (show "انصراف از تبادل غذا") — see
 * [DietList]. Opening the dialog shows [ExchangeDialogSheet]; withdrawing a pending
 * request goes through a confirm [AlertDialog] first, same pattern as cancelling a
 * plain reservation.
 */
