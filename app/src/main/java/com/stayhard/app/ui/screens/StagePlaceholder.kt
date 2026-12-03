package com.stayhard.app.ui.screens

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.stayhard.app.ui.components.ScreenContainer
import com.stayhard.app.ui.components.SectionLabel
import com.stayhard.app.ui.components.ShCard

/** Honest marker for sections not built yet. Removed as each stage lands. */
@Composable
fun StagePlaceholder(title: String, stage: Int, description: String) {
    ScreenContainer(title) {
        ShCard(Modifier.fillMaxWidth()) {
            SectionLabel("Не реализовано · этап $stage")
            Spacer(Modifier.height(8.dp))
            Text(
                description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
