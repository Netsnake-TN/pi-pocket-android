package dev.pocketpi.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

@Composable
internal fun StartupBadge(color: Color, ink: Color, modifier: Modifier = Modifier) {
    Box(modifier.size(128.dp), contentAlignment = Alignment.Center) {
        Icon(
            painterResource(dev.pocketpi.R.drawable.startup_badge),
            contentDescription = null,
            tint = color,
            modifier = Modifier.matchParentSize(),
        )
        Icon(
            painterResource(dev.pocketpi.R.drawable.ic_pi_glyph),
            contentDescription = null,
            tint = ink,
            modifier = Modifier.size(128.dp * 1.14f),
        )
    }
}
