package ir.mums.stufood.ui.screens.reservation.newmenu

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import ir.mums.stufood.ui.components.MultiScriptText

@Composable
internal fun NewStatusBadgeChip(text: String, modifier: Modifier = Modifier) {
    val notReceivedLabel = "دریافت نکرده"
    val receivedLabel = "دریافت کرده"

    val (targetContainer, targetContent) = when (text) {
        notReceivedLabel -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        receivedLabel -> Color(0xFFC8E6C9) to Color(0xFF1B5E20)
        else -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }
    val container by animateColorAsState(targetContainer, label = "badgeContainer")
    val content by animateColorAsState(targetContent, label = "badgeContent")

    Surface(
        color = container,
        contentColor = content,
        shape = MaterialTheme.shapes.extraSmall,
        modifier = modifier
    ) {
        AnimatedContent(targetState = text, label = "badgeText") { t ->
            MultiScriptText(
                text = t,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}
