package com.tubelimiter.app.ui.preview

import android.content.res.Configuration
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.tooling.preview.Preview
import com.tubelimiter.app.ui.components.CollapsingTopBar
import com.tubelimiter.app.ui.theme.TubeLimiterTheme

/**
 * Galaxy S24 at its default FHD+ resolution: 1080x2340px at 480dpi, i.e. 360x780dp.
 * Android Studio has no built-in S24 profile, so this spells the screen out.
 */
const val GALAXY_S24 = "spec:width=360dp,height=780dp,dpi=480,cutout=punch_hole,navigation=gesture"

/**
 * Light, dark (AMOLED), and the system's largest font scale (200%), all on an S24 frame with
 * the status and navigation bars drawn so edge-to-edge insets show up in the preview.
 */
@Preview(name = "S24 · Light", device = GALAXY_S24, showSystemUi = true)
@Preview(
    name = "S24 · Dark",
    device = GALAXY_S24,
    showSystemUi = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES or Configuration.UI_MODE_TYPE_NORMAL,
)
@Preview(name = "S24 · Font 200%", device = GALAXY_S24, showSystemUi = true, fontScale = 2f)
annotation class S24Previews

/**
 * A screen inside the same collapsing-title Scaffold the app uses, for previews only. The
 * bottom navigation bar lives in MainActivity and is left out here.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreviewShell(title: String, content: @Composable (Modifier) -> Unit) {
    TubeLimiterTheme {
        val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
        Scaffold(
            modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
            containerColor = MaterialTheme.colorScheme.surface,
            topBar = { CollapsingTopBar(title, scrollBehavior) },
        ) { padding ->
            content(
                Modifier
                    .padding(padding)
                    .consumeWindowInsets(padding),
            )
        }
    }
}
