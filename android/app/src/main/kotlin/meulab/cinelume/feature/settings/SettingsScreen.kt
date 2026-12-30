package meulab.cinelume.feature.settings

import android.content.Intent
import android.os.Build
import android.provider.Settings.ACTION_APP_LOCALE_SETTINGS
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import meulab.cinelume.BuildConfig
import meulab.cinelume.LocalApp
import meulab.cinelume.R
import meulab.cinelume.ui.components.ErrorBox
import meulab.cinelume.ui.components.Load
import meulab.cinelume.ui.theme.Brand
import meulab.cinelume.ui.theme.Radius
import meulab.cinelume.ui.theme.Space
import meulab.cinelume.ui.theme.metrics

private const val SITE = "https://meulab.fun/cinelume"
private const val PRIVACY = "$SITE/privacy"
private const val SUPPORT = "$SITE/support"
private const val SOURCE = "https://github.com/eliel9012/cinefin-source"

private enum class Picker { Wifi, Mobile, Audio, Subtitle, Download }

@Composable
fun SettingsScreen(nav: NavController) {
    val app = LocalApp.current
    val vm = viewModel { SettingsViewModel(app) }
    val settings by app.currentSettings.collectAsStateWithLifecycle()
    val libraries by vm.libraries.collectAsStateWithLifecycle()
    val session = app.api?.session ?: return
    val locale = LocalConfiguration.current.locales[0]
    val context = LocalContext.current
    val uris = LocalUriHandler.current
    val snackbar = remember { SnackbarHostState() }
    var linkFailed by remember { mutableIntStateOf(0) }
    var picker by remember { mutableStateOf<Picker?>(null) }
    var confirmSignOut by remember { mutableStateOf(false) }
    var notices by remember { mutableStateOf(false) }

    val linkError = stringResource(R.string.settings_link_failed)
    LaunchedEffect(linkFailed) { if (linkFailed > 0) snackbar.showSnackbar(linkError) }
    val open: (String) -> Unit = { url -> runCatching { uris.openUri(url) }.onFailure { linkFailed++ } }

    @Composable
    fun quality(rate: Int) = if (rate == 0) stringResource(R.string.settings_original)
    else stringResource(R.string.settings_mbps, mbps(rate, locale))

    @Composable
    fun language(code: String) = if (code.isEmpty()) stringResource(R.string.settings_server_default) else languageName(code, locale)

    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = metrics().page), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(bottom = Space.xxl), Arrangement.spacedBy(Space.sm)) {
                Row(Modifier.padding(vertical = Space.sm), verticalAlignment = Alignment.CenterVertically) {
                    if (nav.previousBackStackEntry != null) {
                        IconButton({ nav.popBackStack() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back)) }
                    }
                    Text(
                        stringResource(R.string.common_settings), Modifier.semantics { heading() },
                        style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                    )
                }

                Section(stringResource(R.string.settings_account)) {
                    Entry(stringResource(R.string.settings_server), "${session.serverName}\n${session.server}")
                    Entry(stringResource(R.string.settings_user), session.userName)
                    Entry(stringResource(R.string.settings_sign_out), color = MaterialTheme.colorScheme.error) { confirmSignOut = true }
                }

                Section(stringResource(R.string.settings_playback)) {
                    Entry(stringResource(R.string.settings_quality_wifi), quality(settings.maxBitrateWifi)) { picker = Picker.Wifi }
                    Entry(stringResource(R.string.settings_quality_mobile), quality(settings.maxBitrateMobile)) { picker = Picker.Mobile }
                    Toggle(stringResource(R.string.settings_auto_next), settings.autoPlayNext) { on -> vm.update { it.copy(autoPlayNext = on) } }
                    Toggle(stringResource(R.string.settings_auto_intro), settings.skipIntroAutomatically) { on -> vm.update { it.copy(skipIntroAutomatically = on) } }
                    Entry(stringResource(R.string.settings_audio_language), language(settings.audioLanguage)) { picker = Picker.Audio }
                    Toggle(stringResource(R.string.settings_subtitles_on), settings.subtitlesOn) { on -> vm.update { it.copy(subtitlesOn = on) } }
                    Entry(stringResource(R.string.settings_subtitle_language), language(settings.subtitleLanguage)) { picker = Picker.Subtitle }
                    SubtitleSize(settings.subtitleScale) { scale -> vm.update { it.copy(subtitleScale = scale) } }
                }

                Section(stringResource(R.string.settings_downloads)) {
                    Toggle(stringResource(R.string.settings_download_wifi), settings.downloadOnlyOnWifi) { on -> vm.update { it.copy(downloadOnlyOnWifi = on) } }
                    Entry(stringResource(R.string.settings_download_quality), quality(settings.downloadBitrate)) { picker = Picker.Download }
                }

                Section(stringResource(R.string.settings_visible_libraries)) {
                    when (val l = libraries) {
                        Load.Busy -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(Space.lg))
                        is Load.Failed -> ErrorBox(l.error, vm::loadLibraries, Modifier.fillMaxWidth())
                        is Load.Ready -> if (l.value.isEmpty()) Entry(stringResource(R.string.settings_no_libraries)) else l.value.forEach { library ->
                            Toggle(library.name, library.id !in settings.hiddenLibraries) { vm.setLibraryVisible(library.id, it) }
                        }
                    }
                }

                Section(stringResource(R.string.settings_about)) {
                    // Android has a per-app language screen from 13 on; before that the app follows the system.
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        Entry(stringResource(R.string.settings_language), stringResource(R.string.settings_language_summary)) {
                            runCatching {
                                context.startActivity(Intent(ACTION_APP_LOCALE_SETTINGS, "package:${context.packageName}".toUri()))
                            }.onFailure { linkFailed++ }
                        }
                    }
                    Entry(stringResource(R.string.settings_version), BuildConfig.VERSION_NAME)
                    Link(stringResource(R.string.settings_privacy)) { open(PRIVACY) }
                    Link(stringResource(R.string.settings_support)) { open(SUPPORT) }
                    Link(stringResource(R.string.settings_website)) { open(SITE) }
                    Link(stringResource(R.string.settings_source)) { open(SOURCE) }
                    Entry(stringResource(R.string.settings_notices)) { notices = true }
                    Text(stringResource(R.string.settings_credits), Modifier.padding(Space.lg), style = MaterialTheme.typography.bodySmall, color = Brand.Muted)
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }

    picker?.let { which ->
        val close = { picker = null }
        when (which) {
            Picker.Wifi, Picker.Mobile, Picker.Download -> {
                val (title, current) = when (which) {
                    Picker.Wifi -> R.string.settings_quality_wifi to settings.maxBitrateWifi
                    Picker.Mobile -> R.string.settings_quality_mobile to settings.maxBitrateMobile
                    else -> R.string.settings_download_quality to settings.downloadBitrate
                }
                Choice(stringResource(title), qualityOptions.map { it to quality(it) }, current, close) { rate ->
                    vm.update {
                        when (which) {
                            Picker.Wifi -> it.copy(maxBitrateWifi = rate)
                            Picker.Mobile -> it.copy(maxBitrateMobile = rate)
                            else -> it.copy(downloadBitrate = rate)
                        }
                    }
                }
            }
            Picker.Audio, Picker.Subtitle -> {
                val audio = which == Picker.Audio
                Choice(
                    stringResource(if (audio) R.string.settings_audio_language else R.string.settings_subtitle_language),
                    (listOf("") + languageOptions.map { it.first }).map { it to language(it) },
                    if (audio) settings.audioLanguage else settings.subtitleLanguage,
                    close,
                ) { code -> vm.update { if (audio) it.copy(audioLanguage = code) else it.copy(subtitleLanguage = code) } }
            }
        }
    }

    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text(stringResource(R.string.settings_sign_out_title)) },
            text = { Text(stringResource(R.string.settings_sign_out_body)) },
            confirmButton = {
                TextButton({ confirmSignOut = false; vm.signOut() }) {
                    Text(stringResource(R.string.settings_sign_out), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton({ confirmSignOut = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }

    if (notices) {
        AlertDialog(
            onDismissRequest = { notices = false },
            title = { Text(stringResource(R.string.settings_notices)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(Space.md)) {
                    openSourceNotices.forEach { (name, licence) ->
                        Column {
                            Text(name)
                            Text(licence, style = MaterialTheme.typography.bodySmall, color = Brand.Muted)
                        }
                    }
                }
            },
            confirmButton = { TextButton({ notices = false }) { Text(stringResource(R.string.common_close)) } },
        )
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(
        title, Modifier.padding(start = Space.lg, top = Space.md).semantics { heading() },
        color = Brand.Amber, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
    )
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(Brand.Surface), content = content)
}

@Composable
private fun Entry(title: String, value: String? = null, color: Color = Color.Unspecified, onClick: (() -> Unit)? = null) {
    val click = if (onClick == null) Modifier.semantics(mergeDescendants = true) {} else Modifier.clickable(onClick = onClick)
    Column(Modifier.fillMaxWidth().then(click).heightIn(min = 56.dp).padding(horizontal = Space.lg, vertical = Space.md), Arrangement.Center) {
        Text(title, color = color)
        if (value != null) Text(value, style = MaterialTheme.typography.bodySmall, color = Brand.Muted)
    }
}

@Composable
private fun Link(title: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 56.dp).padding(horizontal = Space.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = Brand.Muted)
    }
}

@Composable
private fun Toggle(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).heightIn(min = 56.dp)
            .padding(horizontal = Space.lg, vertical = Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f).padding(end = Space.md))
        Switch(checked, null)
    }
}

@Composable
private fun SubtitleSize(stored: Float, onCommit: (Float) -> Unit) {
    var scale by remember(stored) { mutableFloatStateOf(stored) }
    val title = stringResource(R.string.settings_subtitle_size)
    Column(Modifier.padding(horizontal = Space.lg, vertical = Space.md)) {
        Text(title)
        Box(Modifier.fillMaxWidth().padding(top = Space.sm).clip(RoundedCornerShape(Radius.chip)).background(Brand.Curtain).heightIn(min = 96.dp).padding(Space.md), Alignment.BottomCenter) {
            Text(
                stringResource(R.string.settings_subtitle_preview),
                Modifier.background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = Space.sm),
                fontSize = 16.sp * scale, lineHeight = 22.sp * scale, textAlign = TextAlign.Center,
            )
        }
        Slider(
            scale, { scale = it }, Modifier.semantics { contentDescription = title },
            onValueChangeFinished = { onCommit(scale) }, valueRange = 0.6f..1.8f, steps = 11,
        )
    }
}

@Composable
private fun <T> Choice(title: String, options: List<Pair<T, String>>, selected: T, onDismiss: () -> Unit, onSelect: (T) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                options.forEach { (value, label) ->
                    Row(
                        Modifier.fillMaxWidth().selectable(value == selected, role = Role.RadioButton) { onSelect(value); onDismiss() }.heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(value == selected, null)
                        Spacer(Modifier.width(Space.md))
                        Text(label)
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}
