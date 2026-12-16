package no.highres.streamtv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import no.highres.streamtv.R
import no.highres.streamtv.core.subtitle.OnlineSubtitle
import no.highres.streamtv.data.Progress
import no.highres.streamtv.data.RecentLink
import no.highres.streamtv.playback.languageName
import no.highres.streamtv.ui.FindProblem
import no.highres.streamtv.ui.FindState
import no.highres.streamtv.ui.clock
import no.highres.streamtv.ui.components.PrimaryButton
import no.highres.streamtv.ui.components.SecondaryButton
import no.highres.streamtv.ui.components.tap
import no.highres.streamtv.ui.theme.Icons
import no.highres.streamtv.ui.theme.Radius
import no.highres.streamtv.ui.theme.Space
import no.highres.streamtv.ui.theme.Theme
import no.highres.streamtv.ui.theme.Type

/** "Find subtitles online": results from OpenSubtitles, best first; one tap downloads and selects. */
@Composable
fun FindSheetContent(
    st: FindState,
    signedInAs: String?,
    onDownload: (OnlineSubtitle) -> Unit,
    onSignIn: (String, String) -> Unit,
    onCancelSignIn: () -> Unit,
    onSignOut: () -> Unit,
) {
    val c = Theme.colors
    Column(verticalArrangement = Arrangement.spacedBy(Space.s1)) {
        Text(stringResource(R.string.find_title), style = Type.title, color = c.text)
        Text(st.target.title + (st.target.season?.let { s -> " · S$s E${st.target.episode ?: ""}" } ?: st.target.year?.let { " · $it" } ?: ""), style = Type.small, color = c.muted)
    }

    if (st.needsSignIn != null) {
        SignInForm(st, onSignIn, onCancelSignIn)
        return
    }

    st.problem?.let { p ->
        val text = when (p) {
            FindProblem.NO_KEY -> stringResource(R.string.find_no_key)
            FindProblem.NETWORK -> stringResource(R.string.find_network)
            FindProblem.BAD_LOGIN -> stringResource(R.string.find_bad_login)
            FindProblem.QUOTA -> st.quotaReset?.let { stringResource(R.string.find_quota_reset, it) } ?: stringResource(R.string.find_quota)
        }
        Text(text, style = Type.small, color = c.warning)
    }

    when {
        st.searching -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s3)) {
            CircularProgressIndicator(Modifier.size(20.dp), color = c.accent, strokeWidth = 2.dp)
            Text(stringResource(R.string.find_searching), style = Type.body, color = c.muted)
        }
        st.results.isEmpty() && st.problem == null -> Text(stringResource(R.string.find_none), style = Type.body, color = c.muted)
        st.results.isNotEmpty() -> {
            val shape = RoundedCornerShape(Radius.lg)
            Column(Modifier.fillMaxWidth().clip(shape).background(c.surface).border(1.dp, c.border, shape)) {
                st.results.take(MAX_RESULTS).forEach { r -> ResultRow(r, st.downloadingId == r.fileId, st.downloadingId == null) { onDownload(r) } }
            }
        }
    }

    if (signedInAs != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.find_signed_in_as, signedInAs), style = Type.caption, color = c.muted, modifier = Modifier.weight(1f))
            Text(
                stringResource(R.string.find_sign_out), style = Type.caption.copy(fontWeight = FontWeight.SemiBold), color = c.accent,
                modifier = Modifier.tap(onClick = onSignOut).padding(Space.s2),
            )
        }
    }
}

@Composable
private fun ResultRow(r: OnlineSubtitle, downloading: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val c = Theme.colors
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).tap(enabled = enabled, onClick = onClick).padding(horizontal = 14.dp, vertical = Space.s2),
            horizontalArrangement = Arrangement.spacedBy(Space.s3), verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(Space.s2), verticalAlignment = Alignment.CenterVertically) {
                    Text(languageName(r.language) ?: r.language ?: "?", style = Type.bodyStrong, color = c.text)
                    if (r.hashMatch) {
                        val shape = RoundedCornerShape(Radius.sm)
                        Text(
                            stringResource(R.string.find_exact), style = Type.caption.copy(fontWeight = FontWeight.SemiBold), color = c.onAccent,
                            modifier = Modifier.clip(shape).background(c.accent).padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                }
                Text(r.release, style = Type.caption, color = c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(stringResource(R.string.find_downloads, r.downloads), style = Type.mono, color = c.muted)
            }
            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                if (downloading) CircularProgressIndicator(Modifier.size(20.dp), color = c.accent, strokeWidth = 2.dp)
            }
        }
        HorizontalDivider(color = c.border, thickness = 1.dp)
    }
}

@Composable
private fun SignInForm(st: FindState, onSignIn: (String, String) -> Unit, onCancel: () -> Unit) {
    val c = Theme.colors
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(Space.s3)) {
        Text(stringResource(R.string.find_sign_in_title), style = Type.heading, color = c.text)
        Text(stringResource(R.string.find_sign_in_body), style = Type.small, color = c.muted)
        if (st.problem == FindProblem.BAD_LOGIN) Text(stringResource(R.string.find_bad_login), style = Type.small, color = c.warning)
        if (st.problem == FindProblem.NETWORK) Text(stringResource(R.string.find_network), style = Type.small, color = c.warning)
        Field(user, { user = it }, stringResource(R.string.find_username), KeyboardType.Text)
        Field(pass, { pass = it }, stringResource(R.string.find_password), KeyboardType.Password, secret = true) { if (user.isNotBlank() && pass.isNotEmpty()) onSignIn(user, pass) }
        PrimaryButton(stringResource(R.string.find_sign_in), { onSignIn(user, pass) }, Modifier.fillMaxWidth(), enabled = !st.signingIn && user.isNotBlank() && pass.isNotEmpty())
        SecondaryButton(stringResource(R.string.find_cancel), null, onCancel, Modifier.fillMaxWidth())
    }
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, label: String, type: KeyboardType, secret: Boolean = false, onDone: (() -> Unit)? = null) {
    val c = Theme.colors
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(),
        label = { Text(label, style = Type.small) },
        singleLine = true,
        textStyle = Type.body.copy(color = c.text),
        visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = if (onDone != null) ImeAction.Done else ImeAction.Next, autoCorrectEnabled = false),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        shape = RoundedCornerShape(Radius.md),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = c.accent, unfocusedBorderColor = c.border, focusedLabelColor = c.accent, unfocusedLabelColor = c.muted,
            cursorColor = c.accent, focusedTextColor = c.text, unfocusedTextColor = c.text,
        ),
    )
}

/** "Play a link": paste an address, or pick one of the last five with where it was left. */
@Composable
fun LinkSheetContent(recent: List<RecentLink>, progress: Map<String, Progress>, onPlay: (String) -> Unit, onRecent: (RecentLink) -> Unit) {
    val c = Theme.colors
    val clipboard = LocalClipboardManager.current
    var text by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(Space.s1)) {
        Text(stringResource(R.string.link_title), style = Type.title, color = c.text)
        Text(stringResource(R.string.link_body), style = Type.small, color = c.muted)
    }
    Field(text, { text = it }, stringResource(R.string.link_hint), KeyboardType.Uri) { if (text.isNotBlank()) onPlay(text) }
    Row(horizontalArrangement = Arrangement.spacedBy(Space.s3)) {
        SecondaryButton(stringResource(R.string.link_paste), null, { clipboard.getText()?.text?.let { text = it.trim() } }, Modifier.weight(1f))
        PrimaryButton(stringResource(R.string.link_play), { onPlay(text) }, Modifier.weight(1f), icon = Icons.Play, enabled = text.isNotBlank())
    }
    if (recent.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.link_recent), style = Type.small.copy(fontWeight = FontWeight.SemiBold), color = c.muted)
            val shape = RoundedCornerShape(Radius.lg)
            Column(Modifier.fillMaxWidth().clip(shape).background(c.surface).border(1.dp, c.border, shape)) {
                recent.forEach { r ->
                    val p = progress[r.url]?.takeIf { it.isStarted }
                    Column {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 52.dp).tap(onClick = { onRecent(r) }).padding(horizontal = 14.dp, vertical = Space.s2),
                            horizontalArrangement = Arrangement.spacedBy(Space.s3), verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Link, null, Modifier.size(18.dp), tint = c.muted)
                            Column(Modifier.weight(1f)) {
                                Text(r.title, style = Type.bodyStrong, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    p?.let { stringResource(R.string.link_resume_at, clock(it.positionSec)) } ?: r.url,
                                    style = Type.caption, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        HorizontalDivider(color = c.border, thickness = 1.dp)
                    }
                }
            }
        }
    }
}

private const val MAX_RESULTS = 30
