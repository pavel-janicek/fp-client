package com.fpclient.android.una

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One GATT connection to a bonded UNA Watch, set up for the File Transfer Service: connect,
 * larger MTU, discover, read Version, enable notifications on Raw Transfer. Android allows one
 * outstanding GATT operation at a time, so every operation waits for its callback.
 *
 * The caller holds BLUETOOTH_CONNECT (Android 12+) before [open]; [UnaWatchSync] checks it.
 */
@SuppressLint("MissingPermission")
class UnaBleLink private constructor(private val context: Context, private val device: BluetoothDevice) : UnaFtsTransport {

    private var gatt: BluetoothGatt? = null
    private var raw: BluetoothGattCharacteristic? = null
    private val notifications = Channel<ByteArray>(Channel.UNLIMITED)
    private val opLock = Mutex()
    @Volatile private var pending: CompletableDeferred<Any?>? = null
    @Volatile private var connected = CompletableDeferred<Boolean>()
    @Volatile private var lost = false

    override var protocolVersion: Int = 4
        private set

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                connected.complete(true)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                lost = true
                connected.complete(false)
                pending?.complete(null)
                notifications.close()
            }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) { pending?.complete(mtu) }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            pending?.complete(status == BluetoothGatt.GATT_SUCCESS)
        }

        @Deprecated("Called on every Android version; the value is copied at once")
        override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            @Suppress("DEPRECATION")
            pending?.complete(if (status == BluetoothGatt.GATT_SUCCESS) characteristic.value?.copyOf() else null)
        }

        override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            pending?.complete(if (status == BluetoothGatt.GATT_SUCCESS) value.copyOf() else null)
        }

        override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            pending?.complete(status == BluetoothGatt.GATT_SUCCESS)
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            pending?.complete(status == BluetoothGatt.GATT_SUCCESS)
        }

        // Android 13+ calls both overloads (the old one for compatibility), so only this one is
        // used, and the value is copied before the next notification can overwrite it.
        @Deprecated("Called on every Android version; the value is copied at once")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            if (characteristic.uuid == UnaFts.RAW_TRANSFER) characteristic.value?.copyOf()?.let { notifications.trySend(it) }
        }
    }

    /** Runs one GATT operation and waits for its callback; null on timeout or disconnect. */
    private suspend fun op(start: (BluetoothGatt) -> Boolean, timeoutMs: Long = 10_000): Any? = opLock.withLock {
        val g = gatt ?: return null
        if (lost) return null
        val done = CompletableDeferred<Any?>()
        pending = done
        if (!start(g)) { pending = null; return null }
        withTimeoutOrNull(timeoutMs) { done.await() }.also { pending = null }
    }

    private suspend fun setUp(): String? {
        gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        if (withTimeoutOrNull(20_000) { connected.await() } != true) return "The watch is not in reach or Bluetooth is busy"
        op({ it.requestMtu(247) }) // best effort: a smaller MTU only means smaller chunks
        if (op({ it.discoverServices() }, 20_000) != true) return "The watch did not list its Bluetooth services"
        val service = gatt?.getService(UnaFts.SERVICE) ?: return "This device has no UNA file transfer service"
        val rawCharacteristic = service.getCharacteristic(UnaFts.RAW_TRANSFER) ?: return "This device has no UNA file transfer service"
        raw = rawCharacteristic
        service.getCharacteristic(UnaFts.VERSION)?.let { versionCharacteristic ->
            val bytes = op({ it.readCharacteristic(versionCharacteristic) }) as? ByteArray
            if (bytes != null && bytes.size >= 4) {
                protocolVersion = (bytes[0].toInt() and 0xFF) or ((bytes[1].toInt() and 0xFF) shl 8) or
                    ((bytes[2].toInt() and 0xFF) shl 16) or ((bytes[3].toInt() and 0xFF) shl 24)
            } else if (bytes == null) {
                return "The watch refused the connection. Pair it in Android's Bluetooth settings first"
            }
        }
        gatt?.setCharacteristicNotification(rawCharacteristic, true)
        val cccd = rawCharacteristic.getDescriptor(UnaFts.CCCD) ?: return "The watch's file transfer cannot notify"
        val enabled = op({ g ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                @Suppress("DEPRECATION")
                g.writeDescriptor(cccd)
            }
        })
        if (enabled != true) return "The watch refused the connection. Pair it in Android's Bluetooth settings first"
        return null
    }

    override suspend fun send(request: ByteArray) {
        val characteristic = raw ?: throw UnaFtsException("Not connected to the watch")
        val written = op({ g ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeCharacteristic(characteristic, request, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) ==
                    BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                @Suppress("DEPRECATION")
                characteristic.value = request
                @Suppress("DEPRECATION")
                g.writeCharacteristic(characteristic)
            }
        })
        if (written != true) throw UnaFtsException(if (lost) "The watch disconnected" else "Could not send a request to the watch")
    }

    override suspend fun receive(timeoutMs: Long): ByteArray? {
        if (lost && notifications.isEmpty) throw UnaFtsException("The watch disconnected")
        return withTimeoutOrNull(timeoutMs) { notifications.receiveCatching().getOrNull() }
    }

    override fun drain() {
        while (notifications.tryReceive().isSuccess) Unit
    }

    override fun close() {
        lost = true
        gatt?.disconnect()
        gatt?.close()
        gatt = null
        notifications.close()
    }

    companion object {
        /** Connects to [device]; the error message for the user on failure. */
        suspend fun open(context: Context, device: BluetoothDevice): Result<UnaBleLink> {
            val link = UnaBleLink(context.applicationContext, device)
            val error = link.setUp()
            return if (error == null) Result.success(link) else { link.close(); Result.failure(UnaFtsException(error)) }
        }
    }
}
