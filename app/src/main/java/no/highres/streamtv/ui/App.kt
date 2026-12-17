package no.highres.streamtv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import no.highres.streamtv.R
import no.highres.streamtv.data.Episode
import no.highres.streamtv.ui.components.PrimaryButton
import no.highres.streamtv.ui.components.Sheet
import no.highres.streamtv.ui.components.Toast
import no.highres.streamtv.ui.screens.FilmSheetContent
import no.highres.streamtv.ui.screens.FindSheetContent
import no.highres.streamtv.ui.screens.LinkSheetContent
import no.highres.streamtv.ui.components.SyncPanel
import no.highres.streamtv.ui.screens.LibraryScreen
import no.highres.streamtv.ui.screens.MiniPlayer
import no.highres.streamtv.ui.screens.PairSheetContent
import no.highres.streamtv.ui.screens.PlaybackProblemContent
import no.highres.streamtv.ui.screens.PhonePlayerActions
import no.highres.streamtv.ui.screens.PhonePlayerScreen
import no.highres.streamtv.ui.screens.PlayerScreen
import no.highres.streamtv.ui.components.UpNextCard
import no.highres.streamtv.ui.screens.SeriesScreen
import no.highres.streamtv.ui.screens.TvSheetContent
import no.highres.streamtv.ui.theme.Motion
import no.highres.streamtv.ui.theme.Space
import no.highres.streamtv.ui.theme.Theme
import no.highres.streamtv.ui.theme.Type
import no.highres.streamtv.ui.update.UpdateButton
import no.highres.streamtv.ui.update.UpdateMessages
import no.highres.streamtv.ui.update.UpdatePopover

@Composable
fun App(vm: MainViewModel, hasFileAccess: Boolean, inPip: Boolean, onGrantAccess: () -> Unit, onPickSubtitle: () -> Unit) {
    val c = Theme.colors
    val library by vm.library.collectAsState()
    val progress by vm.progress.collectAsState()
    val tvs by vm.tvs.collectAsState()
    val np by vm.nowPlaying.collectAsState()
    val playbackProblem by vm.playbackProblem.collectAsState()
    val screen by vm.screen.collectAsState()
    val film by vm.film.collectAsState()
    val tvSheet by vm.tvSheet.collectAsState()
    val pair by vm.pair.collectAsState()
    val playerOpen by vm.playerOpen.collectAsState()
    val toast by vm.toast.collectAsState()
    val selectedId by vm.selectedTvId.collectAsState()
    val updateUi by vm.updater.ui.collectAsState()
    var updatesOpen by remember { mutableStateOf(false) }
    val openUpdates = { updatesOpen = true; vm.updater.onPopoverOpened() }
    val phone by vm.phone.collectAsState()
    val phonePlayer by vm.phonePlayer.collectAsState()
    val upNext by vm.upNext.collectAsState()
    val subtitleSize by vm.subtitleSize.collectAsState()
    val sync by vm.sync.collectAsState()
    val find by vm.finder.state.collectAsState()
    val linkSheet by vm.linkSheet.collectAsState()
    val recentLinks by vm.recentLinks.collectAsState()
    val phoneSync = sync?.takeIf { !it.onTv }

    val selectedTv = tvs.firstOrNull { it.id == selectedId }
    val onPhone = selectedId == null
    val tvLabel = if (onPhone) stringResource(R.string.this_phone) else selectedTv?.name ?: vm.selectedTvName
    val miniVisible = np != null && !playerOpen
    val bottomPad = if (miniVisible) 84.dp else 0.dp

    val phoneState = phone
    if (inPip && phoneState != null) {
        // Picture-in-picture shows only the video.
        PhonePlayerScreen(phoneState, phonePlayer, true, subtitleSize, upNext, null, phoneActions(vm))
        return
    }

    Box(Modifier.fillMaxSize().background(c.bg)) {
        if (!hasFileAccess) {
            PermissionScreen(onGrantAccess)
        } else {
            when (val s = screen) {
                Screen.Library -> LibraryScreen(
                    library, progress, tvLabel, onPhone, onPhone || selectedTv != null, vm::nextEpisode,
                    onTv = vm::openTvSheet, onRefresh = vm::refreshLibrary, onLink = vm::openLinkSheet, onOpen = vm::openFilm, onShow = vm::openSeries, bottomPadding = bottomPad,
                    corner = { UpdateButton(updateUi, updatesOpen) { if (updatesOpen) updatesOpen = false else openUpdates() } },
                )
                is Screen.Series -> {
                    BackHandler { vm.goLibrary() }
                    val show = library.shows.firstOrNull { it.key == s.showKey }
                    if (show == null) LaunchedEffect(Unit) { vm.goLibrary() } else SeriesScreen(show, progress, vm.nextEpisode(show), vm::goLibrary, { e: Episode -> vm.openFilm(e) }, bottomPad)
                }
            }
        }

        np?.let { cur ->
            AnimatedVisibility(
                miniVisible, modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = Space.s3, vertical = Space.s4),
                enter = fadeIn(tween(Motion.STANDARD)), exit = fadeOut(tween(Motion.MICRO)),
            ) { MiniPlayer(cur, vm::openPlayer, vm::togglePlay) }
        }

        AnimatedVisibility(
            playerOpen && np != null,
            enter = slideInVertically(tween(Motion.PANEL)) { it / 4 } + fadeIn(tween(Motion.PANEL)),
            exit = slideOutVertically(tween(Motion.STANDARD)) { it / 4 } + fadeOut(tween(Motion.STANDARD)),
        ) {
            np?.let { cur ->
                BackHandler { vm.closePlayer() }
                PlayerScreen(
                    cur, cur.subtitle?.let { vm.subtitleLabel(it) } ?: stringResource(R.string.subtitles_off),
                    onClose = vm::closePlayer, onTv = vm::openTvSheet, onToggle = vm::togglePlay, onSkip = vm::skip,
                    onSeek = vm::seekTo, onSubtitle = vm::cycleSubtitle, onStop = vm::stop,
                    onSync = { vm.openSync(onTv = true) }, onFindOnline = vm::findForTv,
                )
            }
        }

        upNext?.takeIf { it.onTv }?.let { u ->
            UpNextCard(
                u, vm::playUpNext, vm::cancelUpNext,
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = Space.s3, vertical = Space.s4),
            )
        }

        phoneState?.let { PhonePlayerScreen(it, phonePlayer, false, subtitleSize, upNext, phoneSync, phoneActions(vm)) }

        Sheet(film != null && !tvSheet, onDismiss = vm::closeFilm) {
            film?.let { f ->
                FilmSheetContent(
                    f, selectedTv?.name, onPhone, vm.resumePosition(f.item), vm::subtitleLabel,
                    onSubtitle = vm::chooseSubtitle, onPickFile = onPickSubtitle, onFindOnline = vm::findForFilm, onPlay = { vm.play(it) },
                )
            }
        }

        Sheet(tvSheet, onDismiss = vm::closeTvSheet) {
            val p = pair
            if (p != null) PairSheetContent(p, vm::pinKey, vm::retryPairing, vm::pairDetailsCopied)
            else TvSheetContent(tvs, selectedId, vm::isPaired, vm::pickTv, vm::pickPhone, showPhone = phoneState == null)
        }

        // The TV remote has no video to keep clear, so its sync panel is a sheet.
        Sheet(sync?.onTv == true && np != null, onDismiss = vm::closeSync) {
            val s = sync
            val cur = np
            if (s != null && cur != null) {
                SyncPanel(
                    s.cues, cur.subtitleOffsetMs, vm::syncPositionMs, vm::setSubtitleOffset, vm::closeSync,
                    note = stringResource(R.string.sync_tv_note),
                )
            }
        }

        Sheet(playbackProblem != null, onDismiss = vm::closePlaybackProblem) {
            playbackProblem?.let { PlaybackProblemContent(it, vm::pairDetailsCopied, vm::closePlaybackProblem) }
        }

        Sheet(linkSheet, onDismiss = vm::closeLinkSheet) {
            LinkSheetContent(recentLinks, progress, vm::playLink, vm::playRecent)
        }

        Sheet(find != null, onDismiss = vm.finder::close) {
            find?.let { f ->
                FindSheetContent(f, vm.finder.signedInAs, vm.finder::download, vm.finder::signIn, vm.finder::cancelSignIn) {
                    vm.finder.signOut()
                    vm.finder.close()
                }
            }
        }

        Toast(toast, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = Space.s5))

        UpdatePopover(updatesOpen, updateUi, vm.updater, onDismiss = { updatesOpen = false })
        UpdateMessages(updateUi, vm.updater, onView = openUpdates)
    }
}

private fun phoneActions(vm: MainViewModel) = PhonePlayerActions(
    onClose = vm::closePhone, onToggle = vm::togglePhone, onSkip = vm::skipPhone, onSeek = vm::seekPhone,
    onSubtitle = vm::phoneSubtitle, onAudio = vm::phoneAudio, onSubtitleSize = vm::setSubtitleSize,
    onContinueOnTv = vm::continueOnTv, onPlayNext = vm::playUpNext, onCancelNext = vm::cancelUpNext,
    onSync = { vm.openSync(onTv = false) }, onFindOnline = vm::findForPhone,
    onSyncOffset = vm::setSubtitleOffset, onSyncDone = vm::closeSync, syncPositionMs = vm::syncPositionMs,
)

@Composable
private fun PermissionScreen(onGrant: () -> Unit) {
    val c = Theme.colors
    Column(
        Modifier.fillMaxSize().statusBarsPadding().padding(Space.s6),
        verticalArrangement = Arrangement.spacedBy(Space.s4, Alignment.CenterVertically),
    ) {
        Text(stringResource(R.string.permission_title), style = Type.titleLg, color = c.text)
        Text(stringResource(R.string.permission_body), style = Type.body, color = c.muted)
        PrimaryButton(stringResource(R.string.permission_button), onGrant, icon = no.highres.streamtv.ui.theme.Icons.Folder)
    }
}
