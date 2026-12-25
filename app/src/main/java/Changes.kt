package io.github.loque036.mirilla

import androidx.activity.compose.BackHandler
import androidx.annotation.ArrayRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

class Release(val version: String, val day: String, @param:ArrayRes val changes: Int)

/** Every version of the app, the latest first. A test checks that the current one is here. */
val releases = listOf(
    Release("0.3.0", "25/12/2026", R.array.changes_0_3_0),
    Release("0.2.1", "25/12/2026", R.array.changes_0_2_1),
    Release("0.2.0", "25/12/2026", R.array.changes_0_2_0),
    Release("0.1.0", "24/12/2026", R.array.changes_0_1_0),
)

@Composable
fun ChangesScreen(onBack: () -> Unit) {
    BackHandler { onBack() }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        FilledTonalIconButton(onBack, Modifier.padding(start = 12.dp, top = 8.dp).testTag("changes-back")) { Icon(Icons.Back, stringResource(R.string.back)) }
        LazyColumn(Modifier.fillMaxSize().navigationBarsPadding().testTag("changes-list"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item { Text(stringResource(R.string.changes), Modifier.padding(start = 4.dp), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold) }
            items(releases) { release ->
                Surface(Modifier.widthIn(max = 720.dp).fillMaxWidth(), RoundedCornerShape(28.dp), MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.padding(20.dp), Arrangement.spacedBy(10.dp)) {
                        Text(release.version, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(release.day, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                        stringArrayResource(release.changes).forEach { change ->
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("•", color = MaterialTheme.colorScheme.primary)
                                Text(change, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
            }
        }
    }
}
