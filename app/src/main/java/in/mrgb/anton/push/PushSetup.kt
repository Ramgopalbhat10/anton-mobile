package `in`.mrgb.anton.push

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable

/** Turning notifications on: Android's permission first, then the distributor app the phone uses, which names itself in `pi`. */
@Composable
fun rememberPushSetup(onDistributor: (String) -> Unit, onNote: (String) -> Unit): () -> Unit {
    val link = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        @Suppress("DEPRECATION")
        val from = result.data?.getParcelableExtra<PendingIntent>("pi")?.creatorPackage
        if (result.resultCode == Activity.RESULT_OK && from != null) onDistributor(from)
        else onNote("The notification app didn't answer. Open it once, then try again.")
    }
    val pick = {
        try {
            link.launch(Intent(Intent.ACTION_VIEW, Uri.parse("unifiedpush://link")))
        } catch (e: ActivityNotFoundException) {
            onNote("Install the ntfy app first. Anton's notifications arrive through it.")
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) pick() else onNote("Allow notifications for Anton in Android's settings, then try again.")
    }
    return { if (Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS) else pick() }
}
