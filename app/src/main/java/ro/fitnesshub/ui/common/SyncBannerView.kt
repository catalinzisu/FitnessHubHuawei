package ro.fitnesshub.ui.common

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import ro.fitnesshub.R
import ro.fitnesshub.sync.SyncBanner

/** The offline / server-unavailable message at the top of Settings, with Retry. Draws nothing when all is well. */
@Composable
fun SyncBannerView(viewModel: SyncBannerViewModel = viewModel(factory = SyncBannerViewModel.Factory)) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val text = when (state.banner) {
        SyncBanner.None -> return
        SyncBanner.Offline -> R.string.banner_offline
        SyncBanner.ServerUnavailable -> R.string.banner_server_unavailable
        SyncBanner.SyncProblem -> R.string.banner_sync_problem
    }
    val offline = state.banner == SyncBanner.Offline
    Surface(
        color = if (offline) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer,
        // TalkBack reads the new text when the banner appears or changes.
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        ) {
            Icon(
                if (offline) Icons.Filled.Info else Icons.Filled.Warning,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Text(
                stringResource(text),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
            )
            // Offline: nothing to retry, the sync starts by itself when the network is back.
            if (!offline) {
                if (state.retrying) {
                    CircularProgressIndicator(modifier = Modifier.padding(12.dp).size(20.dp), strokeWidth = 2.dp)
                } else {
                    TextButton(onClick = viewModel::retry) { Text(stringResource(R.string.banner_retry)) }
                }
            }
        }
    }
}
