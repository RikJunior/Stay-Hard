package com.stayhard.app.ui.screens

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.stayhard.app.domain.model.SeasonPresets
import com.stayhard.app.domain.model.SeasonProgress
import com.stayhard.app.domain.model.phaseOn
import com.stayhard.app.domain.model.progressOn
import com.stayhard.app.ui.components.ScreenContainer
import com.stayhard.app.ui.components.SectionLabel
import com.stayhard.app.ui.components.ShCard
import com.stayhard.app.ui.components.ShProgress
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun OverviewScreen() {
    val today = remember { LocalDate.now() }
    val season = remember { SeasonPresets.winterArc2026() }
    val progress = season.progressOn(today)
    val dateFmt = remember { DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.forLanguageTag("ru")) }

    ScreenContainer("Overview") {
        ShCard(Modifier.fillMaxWidth()) {
            SectionLabel(season.name)
            Spacer(Modifier.height(8.dp))
            when (progress) {
                is SeasonProgress.NotStarted -> {
                    val d = progress.daysUntilStart
                    Text(
                        if (d == 1L) "Старт завтра" else "Старт через $d дн.",
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        "${season.startDate.format(dateFmt)} — ${season.endDate.format(dateFmt)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                is SeasonProgress.Active -> {
                    Text("День ${progress.dayNumber} из ${progress.totalDays}", style = MaterialTheme.typography.titleLarge)
                    season.phaseOn(today)?.let {
                        Text(
                            it.title.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    ShProgress(progress.fraction)
                }
                is SeasonProgress.Finished -> Text("Сезон завершён", style = MaterialTheme.typography.titleLarge)
            }
        }
        ShCard(Modifier.fillMaxWidth()) {
            SectionLabel("Сегодня")
            Spacer(Modifier.height(8.dp))
            Text(
                "Плана на день, привычек и тренировок пока нет: эти модули появятся на этапах 4–6. Данных здесь не выдумываю.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
