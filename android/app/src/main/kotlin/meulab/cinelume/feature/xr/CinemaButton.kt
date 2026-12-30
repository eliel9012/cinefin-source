package meulab.cinelume.feature.xr

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Theaters
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.xr.compose.platform.SpatialConfiguration
import meulab.cinelume.R

/** True on headsets and glasses that can show spatial content. */
fun isCinemaAvailable(context: Context): Boolean = SpatialConfiguration.hasXrSpatialFeature(context)

/** The way into [CinemaSpace], with the room's credit under it. Draws nothing on phones and tablets. */
@Composable
fun CinemaButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    if (!remember(context) { isCinemaAvailable(context) }) return
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Button(onClick) {
            Icon(Icons.Filled.Theaters, null, Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.xr_cinema))
        }
        CinemaCredit()
    }
}

/** CC BY 4.0 attribution for the room model; also belongs on the app's credits screen. */
@Composable
fun CinemaCredit(modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.xr_credit),
        modifier,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
