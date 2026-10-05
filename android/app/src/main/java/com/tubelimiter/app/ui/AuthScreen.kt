package com.tubelimiter.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.tubelimiter.app.R
import com.tubelimiter.app.auth.AuthError
import com.tubelimiter.app.auth.AuthMessage
import com.tubelimiter.app.auth.AuthMode
import com.tubelimiter.app.auth.asAuthMessage
import com.tubelimiter.app.auth.text
import com.tubelimiter.app.auth.validateCredentials
import com.tubelimiter.app.ui.components.CollapsingTopBar
import com.tubelimiter.app.ui.components.HelperText
import com.tubelimiter.app.ui.components.InlineBanner
import com.tubelimiter.app.ui.components.ScreenColumn
import com.tubelimiter.app.ui.components.StatusTone
import com.tubelimiter.app.ui.preview.S24Previews
import com.tubelimiter.app.ui.theme.Sizes
import com.tubelimiter.app.ui.theme.Spacing
import com.tubelimiter.app.ui.theme.TubeLimiterTheme

/**
 * The submit button sits in a bottom bar that rides up on top of the keyboard, so it stays
 * reachable while typing instead of hiding under the IME at the end of the form.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuthScreen(
    busy: Boolean,
    /** Server- or validation-side failure to show, or null. Turned into text here, not upstream. */
    error: AuthError?,
    /** String resource for the one-off notice under the fields, or null. */
    noticeRes: Int?,
    onSubmit: (AuthMode, String, String) -> Unit,
    onCancel: () -> Unit,
    onClearMessages: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var mode by remember { mutableStateOf(AuthMode.SIGN_IN) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<AuthMessage?>(null) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    fun submit() {
        val problem = validateCredentials(email, password)
        localError = problem?.asAuthMessage()
        if (problem == null) onSubmit(mode, email, password)
    }

    // System back leaves the form the same way the back arrow and "나중에 하기" do, rather than
    // closing the app from underneath it.
    BackHandler(enabled = !busy, onBack = onCancel)

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            CollapsingTopBar(
                title = stringResource(titleRes(mode)),
                scrollBehavior = scrollBehavior,
                navigationIcon = {
                    IconButton(onClick = onCancel, enabled = !busy) {
                        Icon(
                            painterResource(R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.auth_later),
                        )
                    }
                },
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = Spacing.screenGutter, vertical = Spacing.sm),
                ) {
                    Button(
                        onClick = { submit() },
                        enabled = !busy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = Sizes.buttonHeight),
                    ) {
                        if (busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(Sizes.iconSmall),
                                color = LocalContentColor.current,
                                strokeWidth = Sizes.buttonSpinnerStroke,
                            )
                        } else {
                            Text(stringResource(titleRes(mode)))
                        }
                    }
                    TextButton(
                        onClick = {
                            mode = if (mode == AuthMode.SIGN_IN) AuthMode.SIGN_UP else AuthMode.SIGN_IN
                            localError = null
                            onClearMessages()
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            stringResource(
                                if (mode == AuthMode.SIGN_IN) {
                                    R.string.auth_switch_to_sign_up
                                } else {
                                    R.string.auth_switch_to_sign_in
                                },
                            ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        ScreenColumn(
            Modifier
                .padding(padding)
                .consumeWindowInsets(padding),
        ) {
            HelperText(stringResource(R.string.auth_subtitle))

            OutlinedTextField(
                value = email,
                onValueChange = {
                    email = it
                    localError = null
                    onClearMessages()
                },
                label = { Text(stringResource(R.string.auth_field_email)) },
                singleLine = true,
                enabled = !busy,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Next,
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = password,
                onValueChange = {
                    password = it
                    localError = null
                    onClearMessages()
                },
                label = { Text(stringResource(R.string.auth_field_password)) },
                singleLine = true,
                enabled = !busy,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { if (!busy) submit() }),
                modifier = Modifier.fillMaxWidth(),
            )

            // Polite live regions: TalkBack reads the failure or the notice when it appears,
            // without the user having to go looking for it.
            val shownError = localError?.text(context) ?: error?.text(context)
            if (shownError != null) {
                InlineBanner(
                    message = shownError,
                    icon = R.drawable.ic_warning,
                    tone = StatusTone.CRITICAL,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            if (noticeRes != null) {
                InlineBanner(
                    message = stringResource(noticeRes),
                    icon = R.drawable.ic_info,
                    tone = StatusTone.POSITIVE,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }

            TextButton(onClick = onCancel, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.auth_later))
            }
        }
    }
}

/** The screen's title doubles as its submit-button label, so both read from one place. */
private fun titleRes(mode: AuthMode): Int =
    if (mode == AuthMode.SIGN_IN) R.string.auth_title_sign_in else R.string.auth_title_sign_up

@S24Previews
@Composable
private fun AuthScreenPreview() {
    TubeLimiterTheme {
        AuthScreen(
            busy = false,
            error = null,
            noticeRes = R.string.auth_notice_confirmation_sent,
            onSubmit = { _, _, _ -> },
            onCancel = {},
            onClearMessages = {},
        )
    }
}
