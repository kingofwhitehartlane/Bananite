package ir.mums.stufood.ui.screens.reservation.newmenu

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import ir.mums.stufood.data.reservation.NewDayHeader
import ir.mums.stufood.ui.components.MultiScriptText

/**
 * Status pill in a day card's header. Keyed on the [NewDayHeader] the site sent (not on its
 * label text) and themed per state, so it also looks right in dark themes.
 */
@Composable
internal fun NewStatusBadgeChip(header: NewDayHeader, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.surface.luminance() < 0.5f

    val (targetContainer, targetContent) = when (header) {
        NewDayHeader.NOT_RECEIVED -> scheme.errorContainer to scheme.onErrorContainer
        NewDayHeader.RECEIVED ->
            if (dark) Color(0xFF1F4D24) to Color(0xFFC8E6C9) else Color(0xFFC8E6C9) to Color(0xFF1B5E20)
        // Toned down: a faint tint of the Material primary container instead of the full-strength colour.
        NewDayHeader.CAN_CHANGE ->
            scheme.primaryContainer.copy(alpha = 0.35f) to scheme.onPrimaryContainer.copy(alpha = 0.8f)
        NewDayHeader.DAY_SALE,
        NewDayHeader.ONLINE_DAY_SALE -> scheme.secondaryContainer to scheme.onSecondaryContainer
        NewDayHeader.ONLINE_DAY_SALE_WAITING -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        NewDayHeader.NO_RESERVE,
        NewDayHeader.NO_CHANGE -> scheme.surfaceVariant to scheme.onSurfaceVariant
    }
    val container by animateColorAsState(targetContainer, tween(250), label = "badgeContainer")
    val content by animateColorAsState(targetContent, tween(250), label = "badgeContent")

    Surface(
        color = container,
        contentColor = content,
        shape = CircleShape,
        modifier = modifier
    ) {
        AnimatedContent(targetState = header.label, label = "badgeText") { t ->
            MultiScriptText(
                text = t,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
    }
}
