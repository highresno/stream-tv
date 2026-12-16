package no.highres.streamtv

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.res.Configuration
import android.util.Rational
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import no.highres.streamtv.playback.PhoneState
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import no.highres.streamtv.ui.App
import no.highres.streamtv.ui.MainViewModel
import no.highres.streamtv.ui.theme.StreamTheme
import no.highres.streamtv.update.UpdatedReceiver

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    private val hasAccess = mutableStateOf(false)
    private val inPip = mutableStateOf(false)

    private val pickSubtitle = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.addPickedSubtitle(it) }
    }
    private val askPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { checkAccess() }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            StreamTheme {
                App(vm, hasAccess.value, inPip.value, onGrantAccess = ::requestAccess, onPickSubtitle = {
                    pickSubtitle.launch(arrayOf("application/x-subrip", "text/vtt", "text/plain", "application/octet-stream", "*/*"))
                })
            }
        }
        if (savedInstanceState == null) handleOpenWith(intent)
        lifecycleScope.launch { vm.phone.collect { updatePipParams(it) } }
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            askPermission.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
        }
    }

    override fun onStart() {
        super.onStart()
        vm.startDiscovery()
        checkAccess()
        (application as StreamTvApp).updater.startPolling()
        UpdatedReceiver.clear(this)
    }

    override fun onStop() {
        vm.stopDiscovery()
        (application as StreamTvApp).updater.stopPolling()
        // Entering picture-in-picture only pauses the activity; stopping means the app (or the PiP window) went away.
        vm.pausePhone()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleOpenWith(intent)
    }

    /** "Open with" from a file manager or another app. */
    private fun handleOpenWith(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_VIEW -> intent.data?.let { vm.openExternal(it) }
            // A link shared from a browser or chat ("Share → Stream TV").
            Intent.ACTION_SEND -> intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.let { vm.playLink(it) }
        }
    }

    // Picture-in-picture: the phone player shrinks to a window when the user leaves the app.
    private fun pipParams(st: PhoneState?): PictureInPictureParams {
        val aspect = (st?.aspect ?: 16f / 9f).coerceIn(1f / 2.39f, 2.39f)
        val b = PictureInPictureParams.Builder().setAspectRatio(Rational((aspect * 1000).toInt(), 1000))
        if (Build.VERSION.SDK_INT >= 31) b.setAutoEnterEnabled(st?.playing == true).setSeamlessResizeEnabled(true)
        return b.build()
    }

    private fun updatePipParams(st: PhoneState?) {
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        runCatching { setPictureInPictureParams(pipParams(st)) }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val st = vm.phone.value
        if (Build.VERSION.SDK_INT < 31 && st?.playing == true && packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            runCatching { enterPictureInPictureMode(pipParams(st)) }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip.value = isInPictureInPictureMode
    }

    private fun checkAccess() {
        val ok = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        val changed = ok != hasAccess.value
        hasAccess.value = ok
        if (ok && (changed || vm.library.value.loading)) vm.refreshLibrary()
    }

    private fun requestAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            runCatching {
                startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
            }.onFailure { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
        } else {
            askPermission.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE))
        }
    }
}
