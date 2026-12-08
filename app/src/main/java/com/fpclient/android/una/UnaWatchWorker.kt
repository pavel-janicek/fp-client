package com.fpclient.android.una

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.fpclient.android.FitPubApplication

/**
 * Runs one UNA Watch sync ([UnaWatchSync]) when the user taps "Sync now". Manual only for now:
 * no background connection and no periodic run (PLAN "UNA Watch import over Bluetooth", step 4
 * comes later).
 */
class UnaWatchWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = FitPubApplication.container(applicationContext)
        container.unaWatchSync.sync { container.activitiesVersion.value += 1 }
        return Result.success()
    }

    companion object {
        private const val WORK = "fitpub_una_watch_now"

        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<UnaWatchWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(WORK, ExistingWorkPolicy.KEEP, request)
        }

        /** The runtime permission a GATT connection needs: BLUETOOTH_CONNECT on Android 12+, none before. */
        val connectPermission: String? =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Manifest.permission.BLUETOOTH_CONNECT else null

        fun hasConnectPermission(context: Context): Boolean = connectPermission == null ||
            ContextCompat.checkSelfPermission(context, connectPermission) == PackageManager.PERMISSION_GRANTED

        /** Opens the File Transfer link to the bonded watch with [address]. */
        suspend fun openLink(context: Context, address: String): kotlin.Result<UnaFtsTransport> {
            if (!hasConnectPermission(context)) {
                return kotlin.Result.failure(UnaFtsException("Allow FP Client to connect to nearby devices"))
            }
            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
                ?: return kotlin.Result.failure(UnaFtsException("This phone has no Bluetooth"))
            if (!adapter.isEnabled) return kotlin.Result.failure(UnaFtsException("Turn Bluetooth on"))
            val device = runCatching { adapter.getRemoteDevice(address) }.getOrNull()
                ?: return kotlin.Result.failure(UnaFtsException("Choose the watch again"))
            return UnaBleLink.open(context, device)
        }

        /** Devices bonded in Android's Bluetooth settings, UNA watches first. Needs [hasConnectPermission]. */
        @android.annotation.SuppressLint("MissingPermission")
        fun bondedDevices(context: Context): List<UnaWatchDevice> {
            if (!hasConnectPermission(context)) return emptyList()
            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return emptyList()
            return runCatching { adapter.bondedDevices.orEmpty() }.getOrDefault(emptySet())
                .map { UnaWatchDevice(it.address, it.name?.ifBlank { null } ?: it.address) }
                .sortedWith(compareByDescending<UnaWatchDevice> { it.name.contains("UNA", ignoreCase = true) }.thenBy { it.name })
        }
    }
}
