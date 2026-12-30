package com.fpclient.android.ui.settings

import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.fpclient.android.AppContainer
import com.fpclient.android.data.network.ApiResult
import com.fpclient.android.garmin.GarminConnectStatus
import com.fpclient.android.suunto.SuuntoWorker
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private const val SUUNTO_RELAY_PRIVACY_URL = "https://connect.paveljanicek.cz/privacy"
private const val SUUNTO_URL = "https://www.suunto.com"

/**
 * "Suunto" card (FP Client 4.6.0, experimental): links the user's Suunto account through the
 * relay, which receives Suunto's workout notifications and queues each FIT for this phone.
 *
 * Suunto API agreement, as this card applies it:
 *  - 5(k): explicit consent before linking (the checkbox);
 *  - 5(h),(i): a link to suunto.com; "Compatible with Suunto" and the official logo come with
 *    the go-live assets, until then the card is for testers only and says so;
 *  - 8.3: no wording that implies partnership or endorsement;
 *  - 7.1(k): the Suunto username never reaches the phone, FitPub or a description.
 */
@Composable
internal fun SuuntoCard(container: AppContainer, onOpenNotifications: () -> Unit) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val store = container.suuntoStore
    val sync = container.suuntoSync
    val mailbox by store.mailbox.collectAsState()
    val status by store.status.collectAsState()
    val push by container.pushSubscriptionStore.subscription.collectAsState()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var consent by rememberSaveable { mutableStateOf(false) }
    var confirmDisconnect by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(mailbox?.id) {
        if (mailbox != null) sync.refreshStatus()
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column {
                Text("Suunto (experimental)", style = MaterialTheme.typography.titleSmall)
                Text(
                    suuntoSummary(mailbox != null, status),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                "For testers only. Suunto support is so experimental for now that FP Client " +
                    "can't even call itself \"compatible with Suunto\" yet.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "suunto.com",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable { uriHandler.openUri(SUUNTO_URL) },
            )

            val linked = mailbox != null && status.linked
            if (linked) {
                if (status.linkedAtEpochMs > 0) {
                    Text(
                        "Importing workouts synced to Suunto since ${importSince(status.linkedAtEpochMs)}.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                status.lastError?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                if (push?.instantEnabled != true) {
                    Text(
                        "Instant delivery is off, so a workout can take 15 minutes or longer to arrive. " +
                            "To get it within seconds, turn on mailbox push and then " +
                            "\"Deliver instantly through ntfy\" in Settings → Notifications.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedButton(onClick = onOpenNotifications, modifier = Modifier.fillMaxWidth()) {
                        Text("Open notification settings")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            SuuntoWorker.enqueue(context)
                            message = "Checking for new Suunto workouts…"
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("Sync now") }
                    OutlinedButton(
                        onClick = { confirmDisconnect = true },
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                    ) { Text("Disconnect") }
                }
            } else {
                Text(
                    "Workouts from your Suunto watch reach FitPub automatically once they sync to the " +
                        "Suunto app, through FP Client's relay, with your default visibility (Settings → Privacy). " +
                        "Only workouts synced after you connect are imported. Your FitPub login never leaves this phone.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { consent = !consent },
                ) {
                    Checkbox(checked = consent, onCheckedChange = { consent = it })
                    Text(
                        "I agree that FP Client's relay receives my Suunto workouts and passes them to my " +
                            "FitPub account, where they carry a \"Suunto [watch model]\" note.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text(
                    "How the relay handles your data",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable { uriHandler.openUri(SUUNTO_RELAY_PRIVACY_URL) },
                )
                Button(
                    onClick = {
                        busy = true
                        message = null
                        scope.launch {
                            when (val result = sync.connect()) {
                                is ApiResult.Success -> {
                                    SuuntoWorker.schedulePeriodic(context)
                                    CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(result.data))
                                }
                                is ApiResult.Error -> message = result.message ?: "The Suunto relay could not be reached."
                            }
                            busy = false
                        }
                    },
                    enabled = consent && !busy,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Connect Suunto") }
            }
            message?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    if (confirmDisconnect) {
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            title = { Text("Disconnect Suunto?") },
            text = {
                Text(
                    "New Suunto workouts will stop reaching FitPub. The relay forgets your Suunto access, " +
                        "tells Suunto, and deletes anything still waiting. Workouts already on FitPub stay.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDisconnect = false
                    busy = true
                    scope.launch {
                        val result = sync.disconnect()
                        message = if (result is ApiResult.Error) {
                            result.message ?: "The Suunto relay could not be reached."
                        } else {
                            "Suunto disconnected"
                        }
                        SuuntoWorker.schedulePeriodic(context)
                        busy = false
                    }
                }) { Text("Disconnect") }
            },
            dismissButton = { TextButton(onClick = { confirmDisconnect = false }) { Text("Cancel") } },
        )
    }
}

private fun suuntoSummary(hasMailbox: Boolean, status: GarminConnectStatus): String = when {
    hasMailbox && status.linked -> buildString {
        append("Connected")
        if (status.waitingFiles > 0) append(" · ${status.waitingFiles} waiting")
        if (status.lastSyncEpochMs > 0) {
            append(" · last check ")
            append(DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(status.lastSyncEpochMs)))
        }
    }
    status.linkLost == "replaced" -> "Your Suunto account was connected on another device."
    status.linkLost == "relink" -> "Suunto ended the connection. Connect again to resume imports."
    else -> "Import workouts from your Suunto watch"
}
