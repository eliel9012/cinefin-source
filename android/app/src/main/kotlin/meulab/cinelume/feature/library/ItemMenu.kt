package meulab.cinelume.feature.library

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.RemoveDone
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import kotlinx.coroutines.launch
import meulab.cinelume.LocalApp
import meulab.cinelume.R
import meulab.cinelume.core.Item
import meulab.cinelume.ui.theme.Space

private val playable = setOf("Movie", "Series", "Season", "Episode", "Video", "MusicVideo", "BoxSet")

/** The long-press menu of a card: watched state (video only) and favourite. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ItemMenu(item: Item, onDismiss: () -> Unit) {
    val app = LocalApp.current
    val api = app.api ?: return
    val context = LocalContext.current
    val failure = stringResource(R.string.common_error_generic)

    // Runs on the app scope so that closing the sheet does not cancel the request.
    fun apply(change: suspend () -> Unit) {
        onDismiss()
        app.scope.launch {
            attempt(app, api) { change() }
                .onSuccess { app.libraryChanged() }
                .onFailure { Toast.makeText(context.applicationContext, failure, Toast.LENGTH_SHORT).show() }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = Space.sm)) {
            Text(
                if (item.type == "Episode") listOfNotNull(item.seriesName, item.name).joinToString(" · ") else item.name,
                Modifier.padding(horizontal = Space.lg, vertical = Space.sm), style = MaterialTheme.typography.titleMedium,
            )
            if (item.type in playable) {
                val played = item.userData.played
                Action(
                    stringResource(if (played) R.string.library_mark_unwatched else R.string.library_mark_watched),
                    if (played) Icons.Rounded.RemoveDone else Icons.Rounded.CheckCircle,
                ) { apply { api.setPlayed(item.id, !played) } }
            }
            val favorite = item.userData.favorite
            Action(
                stringResource(if (favorite) R.string.library_favorite_remove else R.string.library_favorite_add),
                if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            ) { apply { api.setFavorite(item.id, !favorite) } }
        }
    }
}

@Composable
private fun Action(label: String, icon: ImageVector, onClick: () -> Unit) = ListItem(
    headlineContent = { Text(label) },
    leadingContent = { Icon(icon, null) },
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    modifier = Modifier.clickable(role = Role.Button, onClick = onClick),
)
