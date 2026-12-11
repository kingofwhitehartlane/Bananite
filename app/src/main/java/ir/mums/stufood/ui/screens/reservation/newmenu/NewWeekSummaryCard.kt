package ir.mums.stufood.ui.screens.reservation.newmenu

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ir.mums.stufood.ui.components.LoadingDots
import ir.mums.stufood.ui.components.MultiScriptText

/** "خلاصه رزروهای هفته": what is reserved for each day of the shown week. */
@Composable
internal fun NewWeekSummaryCard(summary: SummaryState) {
    Card(modifier = Modifier.fillMaxWidth(), elevation = CardDefaults.cardElevation(4.dp)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MultiScriptText("خلاصه رزروهای هفته", style = MaterialTheme.typography.titleMedium)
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
                    summary.items.forEach { item ->
                        Column {
                            MultiScriptText("${item.dayName} ${item.date}", style = MaterialTheme.typography.titleSmall)
                            MultiScriptText(
                                item.dietName.ifBlank { "رزرو نشده" },
                                style = MaterialTheme.typography.bodyMedium
                            )
                            item.selfName?.let {
                                MultiScriptText(
                                    "سلف: $it",
                                    style = MaterialTheme.typography.bodySmall,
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
