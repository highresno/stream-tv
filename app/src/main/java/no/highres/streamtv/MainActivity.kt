package no.highres.streamtv

import android.Manifest
import android.content.Intent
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

    private val pickSubtitle = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.addPickedSubtitle(it) }
    }
    private val askPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { checkAccess() }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            StreamTheme {
                App(vm, hasAccess.value, onGrantAccess = ::requestAccess, onPickSubtitle = {
                    pickSubtitle.launch(arrayOf("application/x-subrip", "text/vtt", "text/plain", "application/octet-stream", "*/*"))
                })
            }
        }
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
        super.onStop()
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
