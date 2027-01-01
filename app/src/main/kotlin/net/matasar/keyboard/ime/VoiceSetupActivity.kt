package net.matasar.keyboard.ime

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.net.toUri
import net.matasar.keyboard.R

class VoiceSetupActivity : ComponentActivity() {
    private var pending = false

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("pending", pending)
        super.onSaveInstanceState(outState)
    }

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        pending = false
        if (granted) finish() else {
            AlertDialog.Builder(this).setMessage(R.string.voice_permission)
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()))
                }.setNegativeButton(android.R.string.cancel, null).setOnDismissListener { finish() }.show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The permission launcher restores its pending result after rotation.
        pending = savedInstanceState?.getBoolean("pending") == true
        if (pending) return
        if (micGranted) finish() else {
            pending = true
            permission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
}
