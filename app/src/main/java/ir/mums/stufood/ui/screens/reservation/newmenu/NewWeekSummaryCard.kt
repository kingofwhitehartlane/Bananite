package ir.mums.stufood.ui.screens.reservation.newmenu

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import ir.mums.stufood.ui.components.LoadingDots
import ir.mums.stufood.ui.components.MultiScriptText

/** "خلاصه رزروهای هفته": what is reserved for each day of the shown week. */
@Composable
internal fun NewWeekSummaryCard(summary: SummaryState) {
    // The table is the site's (always Persian) data, so like the day cards it is laid out
    // right-to-left: titles and text start at the right edge.
    NewRtl {
    Card(modifier = Modifier.fillMaxWidth(), elevation = CardDefaults.cardElevation(4.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp).animateContentSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MultiScriptText(
                "خلاصه رزروهای هفته",
                style = MaterialTheme.typography.titleMedium.rtl(),
                modifier = Modifier.fillMaxWidth()
            )
            HorizontalDivider()
            when (summary) {
                SummaryState.Loading -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LoadingDots(dotSize = 5.dp)
                    MultiScriptText("در حال دریافت خلاصه رزروها…", style = MaterialTheme.typography.bodySmall)
                }

                SummaryState.Failed -> MultiScriptText(
                    "خطا در دریافت خلاصه رزروهای هفته.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )

                is SummaryState.Loaded -> if (summary.items.isEmpty()) {
                    MultiScriptText(
                        "خلاصه‌ای برای نمایش وجود ندارد.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    summary.items.forEachIndexed { index, item ->
                        if (index > 0) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                        }
                        Column(modifier = Modifier.fillMaxWidth()) {
                            MultiScriptText(
                                "${item.dayName} ${item.date}",
                                style = MaterialTheme.typography.titleSmall.rtl(),
                                modifier = Modifier.fillMaxWidth()
                            )
                            val reserved = item.dietName.isNotBlank()
                            MultiScriptText(
                                if (reserved) item.dietName else "رزرو نشده",
                                modifier = Modifier.fillMaxWidth(),
                                style = MaterialTheme.typography.bodyMedium.rtl(),
                                // "Nothing reserved" reads as secondary, reserved food as primary.
                                color = if (reserved) MaterialTheme.colorScheme.onSurface
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            item.selfName?.let {
                                MultiScriptText(
                                    "سلف: $it",
                                    modifier = Modifier.fillMaxWidth(),
                                    style = MaterialTheme.typography.bodySmall.rtl(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

/** Persian text: right-to-left reading order, starting at the right edge, whatever the app's own direction. */
private fun TextStyle.rtl(): TextStyle =
    copy(textDirection = TextDirection.Rtl, textAlign = TextAlign.Start)