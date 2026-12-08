package com.liveglance.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.liveglance.app.R
import com.liveglance.app.ui.components.EdgeToEdgeBottomScrim
import com.liveglance.app.ui.components.EdgeToEdgeTopScrim
import com.liveglance.app.ui.model.LoadError
import com.liveglance.app.ui.theme.glanceCardBackground
import com.liveglance.app.ui.theme.glancePageBackground

@Composable
fun PredictiveBackDetailScaffold(
    title: String,
    onBack: () -> Unit,
    content: @Composable (PaddingValues) -> Unit
) {
    val layoutDirection = LocalLayoutDirection.current
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val cutoutPadding = WindowInsets.displayCutout.asPaddingValues()
    val listPadding = PaddingValues(
        start = 18.dp + cutoutPadding.calculateStartPadding(layoutDirection),
        end = 18.dp + cutoutPadding.calculateEndPadding(layoutDirection),
        top = statusTop + 72.dp,
        bottom = navBottom + 44.dp
    )
    val pageBackground = glancePageBackground()
    val cardBackground = glanceCardBackground()

    // NavHost 2.10+ drives real-time predictive back via SeekableTransitionState;
    // painting an opaque edge-to-edge background + matching top/bottom fadeout scrims keeps transitions crisp.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(pageBackground)
            .imePadding()
    ) {
        content(listPadding)

        EdgeToEdgeTopScrim(
            extraHeight = 80.dp,
            modifier = Modifier.align(Alignment.TopCenter)
        )

        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Expressive circular tonal back button (48dp a11y target)
            Surface(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onBack),
                shape = CircleShape,
                color = cardBackground,
                contentColor = MaterialTheme.colorScheme.onSurface
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.action_back),
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }

        EdgeToEdgeBottomScrim(
            extraHeight = 44.dp,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}

/** Localized message for a typed [LoadError]. */
@Composable
internal fun LoadError.message(): String = when (this) {
    is LoadError.Http -> stringResource(R.string.error_http, code)
    LoadError.Network -> stringResource(R.string.error_network)
}
