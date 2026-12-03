package com.stayhard.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.stayhard.app.data.settings.ThemeMode
import com.stayhard.app.ui.components.ScreenContainer
import com.stayhard.app.ui.components.SectionLabel
import com.stayhard.app.ui.components.ShCard

private val upcoming = listOf(
    "Journal" to 7,
    "Goals" to 7,
    "Cookie Jar / Shit Jar" to 7,
    "Accountability Mirror" to 7,
    "After Action Reports" to 7,
    "Excuse Tracker" to 7,
    "Personal Records" to 7,
    "Weekly Review" to 7,
    "Five Rings / Dokkōdō" to 7,
    "Seasons & Baseline" to 5,
    "Backup & Restore (JSON)" to 9,
)

@Composable
fun MoreScreen(themeMode: ThemeMode, onThemeModeChange: (ThemeMode) -> Unit) {
    ScreenContainer("More") {
        ShCard(Modifier.fillMaxWidth()) {
            SectionLabel("Тема")
            Spacer(Modifier.height(12.dp))
            val modes = ThemeMode.entries
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                modes.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = mode == themeMode,
                        onClick = { onThemeModeChange(mode) },
                        shape = SegmentedButtonDefaults.itemShape(index, modes.size),
                    ) {
                        Text(
                            when (mode) {
                                ThemeMode.DARK -> "Dark"
                                ThemeMode.LIGHT -> "Light"
                                ThemeMode.SYSTEM -> "System"
                            },
                        )
                    }
                }
            }
        }
        ShCard(Modifier.fillMaxWidth()) {
            SectionLabel("Ещё не реализовано")
            Spacer(Modifier.height(8.dp))
            upcoming.forEach { (name, stage) ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(name, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "этап $stage",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
