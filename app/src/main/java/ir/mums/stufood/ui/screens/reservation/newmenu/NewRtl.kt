package ir.mums.stufood.ui.screens.reservation.newmenu

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

/**
 * Lays [content] out right-to-left. Used for everything that shows the site's (always Persian)
 * food data in the NEW menu: day cards and the confirmation dialogs. The rest of the screen
 * (app chrome, credit header, meal/week controls) keeps the app's own direction.
 */
@Composable
internal fun NewRtl(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl, content = content)
}
