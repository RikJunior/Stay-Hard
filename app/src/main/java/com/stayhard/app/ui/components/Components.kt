package com.stayhard.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.stayhard.app.ui.theme.Dimens

@Composable
fun ShCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val inner: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(Dimens.CardPadding), content = content)
    }
    if (onClick != null) {
        Surface(
            onClick = onClick, modifier = modifier, shape = MaterialTheme.shapes.large,
            color = colors.surfaceContainer, border = BorderStroke(1.dp, colors.outline), content = inner,
        )
    } else {
        Surface(
            modifier = modifier, shape = MaterialTheme.shapes.large,
            color = colors.surfaceContainer, border = BorderStroke(1.dp, colors.outline), content = inner,
        )
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    ShCard(modifier) {
        SectionLabel(label)
        Text(value, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
fun ShProgress(fraction: Float, modifier: Modifier = Modifier) {
    val f = fraction.coerceIn(0f, 1f)
    Box(
        modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
            .background(MaterialTheme.colorScheme.outline),
    ) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(f).background(MaterialTheme.colorScheme.primary))
    }
}

@Composable
fun ScreenContainer(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Dimens.ScreenPadding)
            .padding(top = Dimens.Gap, bottom = Dimens.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(Dimens.Gap),
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        content()
    }
}
