package meulab.cinelume.feature.login

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import meulab.cinelume.LocalApp
import meulab.cinelume.R
import meulab.cinelume.core.ServerAddress
import meulab.cinelume.ui.theme.Brand
import meulab.cinelume.ui.theme.Space

@Composable
fun LoginScreen(expired: Boolean, server: String = "") {
    val app = LocalApp.current
    val vm = viewModel { LoginViewModel(app) }
    // After an expired session only the account has to be typed again.
    LaunchedEffect(server) { if (vm.address.isBlank()) vm.address = server }
    val state by vm.state.collectAsStateWithLifecycle()
    BackHandler(state.step != LoginStep.Address) { vm.back() }
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    val background = Brush.verticalGradient(listOf(Brand.Curtain, Brand.Ink))

    Box(Modifier.fillMaxSize().background(background).safeDrawingPadding().imePadding()) {
        if (wide) {
            Row(Modifier.fillMaxSize().padding(horizontal = Space.xxl), Arrangement.spacedBy(Space.xxxl, Alignment.CenterHorizontally)) {
                Intro(Modifier.weight(1f).widthIn(max = 420.dp).fillMaxHeight().verticalScroll(rememberScrollState()).wrapContentHeight(Alignment.CenterVertically))
                Box(Modifier.weight(1f).widthIn(max = 440.dp).fillMaxHeight().verticalScroll(rememberScrollState()).wrapContentHeight(Alignment.CenterVertically)) {
                    Form(vm, state, expired)
                }
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.xl), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(Space.xl))
                Intro(Modifier.fillMaxWidth())
                Spacer(Modifier.height(Space.xxl))
                Box(Modifier.widthIn(max = 440.dp)) { Form(vm, state, expired) }
            }
        }
    }
    if (state.askCleartext) CleartextDialog(vm::acceptCleartext, vm::dismissCleartext)
}

@Composable
private fun Intro(modifier: Modifier) = Column(modifier.padding(vertical = Space.lg), Arrangement.spacedBy(Space.md), Alignment.CenterHorizontally) {
    Text(
        stringResource(R.string.app_name), Modifier.semantics { heading() },
        color = Brand.Amber, fontSize = 40.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp,
    )
    Text(stringResource(R.string.login_intro), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
    Text(stringResource(R.string.login_no_account), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium, color = Brand.Muted)
}

@Composable
private fun loginErrorText(error: LoginError) = when (error) {
    LoginError.BadAddress -> stringResource(R.string.login_error_address)
    LoginError.Unreachable -> stringResource(R.string.common_error_unreachable)
    LoginError.NotJellyfin -> stringResource(R.string.login_error_not_jellyfin)
    LoginError.WrongPassword -> stringResource(R.string.login_error_password)
    LoginError.QuickExpired -> stringResource(R.string.login_error_quick_expired)
    is LoginError.Server -> stringResource(R.string.common_error_server, error.code)
    LoginError.Generic -> stringResource(R.string.common_error_generic)
}

@Composable
private fun Notice(text: String, error: Boolean = true) = Text(
    text, Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
    color = if (error) MaterialTheme.colorScheme.error else Brand.Amber,
    style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
)

@Composable
private fun Form(vm: LoginViewModel, state: LoginState, expired: Boolean) {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(Space.md), Alignment.CenterHorizontally) {
        if (expired && state.error == null) Notice(stringResource(R.string.login_expired), error = false)
        state.error?.let { Notice(loginErrorText(it)) }
        when (state.step) {
            LoginStep.Address -> AddressStep(vm, state)
            LoginStep.Account -> AccountStep(vm, state)
            LoginStep.QuickConnect -> QuickStep(vm, state)
        }
    }
}

@Composable
private fun PrimaryButton(label: String, busy: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = enabled && !busy) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(Space.sm))
        }
        Text(label, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun AddressStep(vm: LoginViewModel, state: LoginState) {
    OutlinedTextField(
        vm.address, { vm.address = it }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(stringResource(R.string.login_server_address)) },
        supportingText = { Text(stringResource(R.string.login_server_hint)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
        keyboardActions = KeyboardActions(onGo = { if (vm.address.isNotBlank() && !state.busy) vm.connect() }),
    )
    PrimaryButton(
        stringResource(if (state.busy) R.string.login_connecting else R.string.login_connect),
        state.busy, vm.address.isNotBlank(), vm::connect,
    )
}

@Composable
private fun AccountStep(vm: LoginViewModel, state: LoginState) {
    var show by rememberSaveable { mutableStateOf(false) }
    Text(state.info?.name ?: state.server.orEmpty(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    Text(state.server.orEmpty(), style = MaterialTheme.typography.bodySmall, color = Brand.Muted, textAlign = TextAlign.Center)
    if (state.server != null && ServerAddress.isCleartext(state.server)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.LockOpen, null, tint = Brand.Amber)
            Text(stringResource(R.string.login_cleartext_note), color = Brand.Amber, style = MaterialTheme.typography.bodySmall)
        }
    }
    OutlinedTextField(
        vm.user, { vm.user = it }, Modifier.fillMaxWidth().semantics { contentType = ContentType.Username }, singleLine = true,
        label = { Text(stringResource(R.string.login_username)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next, autoCorrectEnabled = false),
    )
    OutlinedTextField(
        vm.password, { vm.password = it }, Modifier.fillMaxWidth().semantics { contentType = ContentType.Password }, singleLine = true,
        label = { Text(stringResource(R.string.login_password)) },
        visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go, autoCorrectEnabled = false),
        keyboardActions = KeyboardActions(onGo = { vm.signIn() }),
        trailingIcon = {
            IconButton({ show = !show }) {
                Icon(
                    if (show) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                    stringResource(if (show) R.string.login_hide_password else R.string.login_show_password),
                )
            }
        },
    )
    PrimaryButton(
        stringResource(if (state.busy) R.string.login_signing_in else R.string.login_sign_in),
        state.busy, vm.user.isNotBlank(), vm::signIn,
    )
    if (state.quickAvailable) {
        OutlinedButton(vm::startQuickConnect, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = !state.busy) {
            Text(stringResource(R.string.login_quick_connect))
        }
    }
    TextButton(vm::back, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.login_change_server)) }
}

@Composable
private fun QuickStep(vm: LoginViewModel, state: LoginState) {
    val code = state.quickCode
    if (code != null) {
        Text(stringResource(R.string.login_quick_instructions), textAlign = TextAlign.Center)
        val spoken = stringResource(R.string.login_code_label, code.toList().joinToString(" "))
        Text(
            code, Modifier.padding(vertical = Space.lg).semantics { contentDescription = spoken },
            fontSize = 48.sp, fontWeight = FontWeight.Black, letterSpacing = 8.sp, color = Brand.Amber, textAlign = TextAlign.Center,
        )
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(stringResource(R.string.login_quick_waiting), color = Brand.Muted)
    } else if (state.busy) {
        CircularProgressIndicator()
    } else {
        PrimaryButton(stringResource(R.string.common_try_again), busy = false, enabled = true, onClick = vm::startQuickConnect)
    }
    TextButton(vm::back, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.common_cancel)) }
}

@Composable
private fun CleartextDialog(onSend: () -> Unit, onDismiss: () -> Unit) {
    var accepted by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.LockOpen, null) },
        title = { Text(stringResource(R.string.login_cleartext_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(Space.md)) {
                Text(stringResource(R.string.login_cleartext_body))
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(accepted, role = Role.Checkbox) { accepted = it },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(accepted, null)
                    Spacer(Modifier.width(Space.md))
                    Text(stringResource(R.string.login_cleartext_accept))
                }
            }
        },
        confirmButton = { TextButton(onSend, enabled = accepted) { Text(stringResource(R.string.login_cleartext_send)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}
