package com.fpclient.android.ui.settings

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.fpclient.android.AppContainer
import com.fpclient.android.una.UnaWatchDevice
import com.fpclient.android.una.UnaWatchStatus
import com.fpclient.android.una.UnaWatchWorker
import java.text.DateFormat
import java.util.Date

/**
 * "UNA Watch" card (PLAN "UNA Watch import over Bluetooth", steps 1-3): choose a watch bonded in
 * Android's Bluetooth settings, then "Sync now" reads its new workouts over Bluetooth and
 * uploads them to FitPub. Manual only; nothing is deleted on the watch.
 */
@Composable
internal fun UnaWatchCard(container: AppContainer) {
    val context = LocalContext.current
    val store = container.unaWatchStore
    val device by store.device.collectAsState()
    val status by store.status.collectAsState()
    var choosing by rememberSaveable { mutableStateOf(false) }
    var confirmForget by rememberSaveable { mutableStateOf(false) }
    var permissionDenied by remember { mutableStateOf(false) }
    var afterPermission by remember { mutableStateOf<(() -> Unit)?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionDenied = !granted
        if (granted) afterPermission?.invoke()
        afterPermission = null
    }

    fun withPermission(action: () -> Unit) {
        val permission = UnaWatchWorker.connectPermission
        if (permission == null || UnaWatchWorker.hasConnectPermission(context)) {
            action()
        } else {
            afterPermission = action
            permissionLauncher.launch(permission)
        }
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("UNA Watch (experimental)", style = MaterialTheme.typography.titleSmall)
            Text(
                summary(device, status),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val current = device
            if (current == null) {
                Text(
                    "Pair your UNA Watch in Android's Bluetooth settings first, then choose it here. " +
                        "\"Sync now\" reads the workouts on the watch over Bluetooth and uploads the new ones " +
                        "to FitPub with your default visibility (Settings → Privacy). Only workouts recorded " +
                        "after you choose the watch are imported — past workouts are not backfilled. " +
                        "Nothing on the watch is changed or deleted.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Button(onClick = { withPermission { choosing = true } }, modifier = Modifier.fillMaxWidth()) {
                    Text("Choose UNA Watch")
                }
            } else {
                if (current.linkedAtEpochMs > 0) {
                    Text(
                        "Importing workouts recorded since ${importSince(current.linkedAtEpochMs)}.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                status.lastError?.takeIf { !status.running }?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { withPermission { UnaWatchWorker.enqueue(context) } },
                        enabled = !status.running,
                        modifier = Modifier.weight(1f),
                    ) { Text("Sync now") }
                    OutlinedButton(
                        onClick = { confirmForget = true },
                        enabled = !status.running,
                        modifier = Modifier.weight(1f),
                    ) { Text("Remove") }
                }
                Text(
                    "Keep the watch near the phone while it syncs.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (permissionDenied) {
                Text(
                    "FP Client needs the \"Nearby devices\" permission to talk to the watch.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }

    if (choosing) {
        val devices = remember { UnaWatchWorker.bondedDevices(context) }
        AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text("Choose your UNA Watch") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (devices.isEmpty()) {
                        Text("No paired Bluetooth devices. Pair the watch in Android's Bluetooth settings, then come back.")
                    }
                    devices.forEach { option ->
                        Text(
                            option.name,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    store.choose(option)
                                    choosing = false
                                }
                                .padding(vertical = 10.dp),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    choosing = false
                    context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                }) { Text("Bluetooth settings") }
            },
            dismissButton = { TextButton(onClick = { choosing = false }) { Text("Cancel") } },
        )
    }

    if (confirmForget) {
        AlertDialog(
            onDismissRequest = { confirmForget = false },
            title = { Text("Remove the UNA Watch?") },
            text = {
                Text(
                    "FP Client forgets the watch and which workouts it already imported. Workouts already " +
                        "on FitPub stay. If you add the watch again, only workouts recorded from then on are imported.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmForget = false
                    store.forget()
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { confirmForget = false }) { Text("Cancel") } },
        )
    }
}

private fun summary(device: UnaWatchDevice?, status: UnaWatchStatus): String = when {
    device == null -> "Import workouts from a UNA Watch over Bluetooth"
    status.running -> "${device.name} · ${status.progress ?: "Syncing…"}"
    status.lastSyncEpochMs > 0 -> buildString {
        append(device.name)
        append(" · last sync ")
        append(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(status.lastSyncEpochMs)))
        if (status.lastError == null) {
            append(if (status.lastImported == 0) " · nothing new" else " · ${status.lastImported} imported")
        }
    }
    else -> "${device.name} · not synced yet"
}
