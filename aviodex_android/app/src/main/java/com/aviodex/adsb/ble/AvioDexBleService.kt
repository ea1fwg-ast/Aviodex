package com.aviodex.adsb.ble

import android.Manifest
import android.annotation.SuppressLint
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import com.aviodex.adsb.data.AvioDexRepository
import com.aviodex.adsb.data.BleConnectionState
import com.aviodex.adsb.data.NetworkGate
import com.aviodex.adsb.data.OfflineAircraftDb
import com.aviodex.adsb.model.AircraftModelCatalog
import com.aviodex.adsb.model.BleEvent
import com.aviodex.adsb.model.BlePacketParser
import com.aviodex.adsb.notify.NotificationHelper
import com.aviodex.adsb.ui.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.UUID

class AvioDexBleService : Service() {

    private lateinit var repository: AvioDexRepository
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var bluetoothAdapter: BluetoothAdapter? = null
    private var gatt: BluetoothGatt? = null
    private var isScanning = false
    private var destroyed = false
    private val rxBuffer = StringBuilder()

    private val bondReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != BluetoothDevice.ACTION_BOND_STATE_CHANGED) return
            val bondState = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE)
            if (bondState == BluetoothDevice.BOND_BONDED) {
                gatt?.let { activeGatt ->
                    if (hasConnectPermission()) {
                        subscribeToTx(activeGatt)
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        repository = AvioDexRepository.getInstance(applicationContext)
        NotificationHelper.createChannels(this)
        if (!hasScanPermission() || !hasConnectPermission()) {
            repository.setConnectionState(BleConnectionState.MISSING_PERMISSION)
            stopSelf()
            return
        }
        try {
            startForeground(
                NotificationHelper.SERVICE_NOTIFICATION_ID,
                NotificationHelper.buildServiceNotification(this, tr("Buscando Heltec V3 (AvioDex-V3)...", "Scanning Heltec V3 (AvioDex-V3)..."))
            )
        } catch (_: Exception) {
            repository.setConnectionState(BleConnectionState.MISSING_PERMISSION)
            stopSelf()
            return
        }
        ContextCompat.registerReceiver(
            this,
            bondReceiver,
            IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        val manager = getSystemService(BluetoothManager::class.java)
        bluetoothAdapter = manager?.adapter
        serviceScope.launch {
            OfflineAircraftDb.preload(applicationContext)
            repository.resolveOfflineBackfill()
        }
        startScanOrConnect()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!isScanning && gatt == null) {
            startScanOrConnect()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        destroyed = true
        try {
            unregisterReceiver(bondReceiver)
        } catch (_: Exception) {
        }
        stopScanSafely()
        closeGattSafely()
        serviceScope.cancel()
        repository.setConnectionState(BleConnectionState.DISCONNECTED)
        super.onDestroy()
    }

    private fun hasScanPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    private fun hasConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    @SuppressLint("MissingPermission")
    private fun startScanOrConnect() {
        if (destroyed) return
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            repository.setConnectionState(BleConnectionState.BLUETOOTH_DISABLED)
            scheduleRetry()
            return
        }
        if (!hasScanPermission() || !hasConnectPermission()) {
            repository.setConnectionState(BleConnectionState.MISSING_PERMISSION)
            return
        }

        val scanner = adapter.bluetoothLeScanner ?: run {
            scheduleRetry()
            return
        }
        val filter = ScanFilter.Builder()
            .setServiceUuid(ParcelUuid(SERVICE_UUID))
            .build()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_POWER)
            .build()

        isScanning = true
        repository.setConnectionState(BleConnectionState.SCANNING)
        scanner.startScan(listOf(filter), settings, scanCallback)
    }

    @SuppressLint("MissingPermission")
    private fun stopScanSafely() {
        if (!isScanning || !hasScanPermission()) return
        isScanning = false
        try {
            bluetoothAdapter?.bluetoothLeScanner?.stopScan(scanCallback)
        } catch (_: Exception) {
        }
    }

    @SuppressLint("MissingPermission")
    private fun closeGattSafely() {
        synchronized(rxBuffer) { rxBuffer.clear() }
        if (!hasConnectPermission()) {
            gatt = null
            return
        }
        try {
            gatt?.disconnect()
            gatt?.close()
        } catch (_: Exception) {
        }
        gatt = null
    }

    private fun scheduleRetry() {
        if (destroyed) return
        mainHandler.postDelayed({
            if (!destroyed && gatt == null && !isScanning) {
                startScanOrConnect()
            }
        }, 4000L)
    }

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            if (destroyed || !hasConnectPermission()) return
            stopScanSafely()
            connectToDevice(result.device)
        }

        override fun onScanFailed(errorCode: Int) {
            isScanning = false
            repository.setConnectionState(BleConnectionState.DISCONNECTED)
            scheduleRetry()
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectToDevice(device: BluetoothDevice) {
        if (!hasConnectPermission()) return
        repository.setConnectionState(BleConnectionState.CONNECTING)
        gatt = device.connectGatt(this, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
    }

    @SuppressLint("MissingPermission")
    private fun subscribeToTx(activeGatt: BluetoothGatt) {
        val service = activeGatt.getService(SERVICE_UUID) ?: return
        val txChar = service.getCharacteristic(TX_CHAR_UUID) ?: return
        activeGatt.setCharacteristicNotification(txChar, true)
        val cccd = txChar.getDescriptor(CCCD_UUID) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activeGatt.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
        } else {
            @Suppress("DEPRECATION")
            cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            @Suppress("DEPRECATION")
            activeGatt.writeDescriptor(cccd)
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                if (!hasConnectPermission()) return
                repository.setConnectionState(BleConnectionState.CONNECTED)
                updateForegroundText(tr("Conectado a Heltec V3", "Connected to Heltec V3"))
                if (!gatt.requestMtu(247)) {
                    gatt.discoverServices()
                }
            } else {
                closeGattSafely()
                repository.setConnectionState(BleConnectionState.DISCONNECTED)
                updateForegroundText(tr("Reconectando con Heltec V3...", "Reconnecting to Heltec V3..."))
                scheduleRetry()
            }
        }

        @SuppressLint("MissingPermission")
        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            if (!hasConnectPermission()) return
            gatt.discoverServices()
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS || !hasConnectPermission()) return
            subscribeToTx(gatt)
        }

        @SuppressLint("MissingPermission")
        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            if (!hasConnectPermission()) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                return
            }
            val service = gatt.getService(SERVICE_UUID) ?: return
            val rxChar = service.getCharacteristic(RX_CHAR_UUID) ?: return
            val cmd = "SYNC".toByteArray(Charsets.UTF_8)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeCharacteristic(rxChar, cmd, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
            } else {
                @Suppress("DEPRECATION")
                rxChar.value = cmd
                @Suppress("DEPRECATION")
                gatt.writeCharacteristic(rxChar)
            }
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            handleIncomingPayload(value)
        }

        @Suppress("DEPRECATION")
        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                characteristic.value?.let { handleIncomingPayload(it) }
            }
        }
    }

    private fun handleIncomingPayload(bytes: ByteArray) {
        if (bytes.isEmpty() || bytes.size > 512) return
        val chunk = bytes.toString(Charsets.UTF_8)
        val lines = mutableListOf<String>()
        synchronized(rxBuffer) {
            rxBuffer.append(chunk)
            if (rxBuffer.length > 1024) {
                rxBuffer.clear()
                return
            }
            while (true) {
                val nl = rxBuffer.indexOf("\n")
                if (nl < 0) break
                val line = rxBuffer.substring(0, nl).trim()
                rxBuffer.delete(0, nl + 1)
                if (line.isNotEmpty()) lines.add(line)
            }
        }
        for (line in lines) {
            val event = BlePacketParser.parse(line.toByteArray(Charsets.UTF_8)) ?: continue
            val catch = repository.onBleEvent(event)
            if (catch != null) {
                val spec = AircraftModelCatalog.lookup(catch.record.typeCode)
                    ?: AircraftModelCatalog.fallbackSpec(
                        catch.record.typeCode,
                        catch.record.modelName,
                        catch.record.manufacturer
                    )
                if (catch.isEmergency) {
                    NotificationHelper.notifyEmergency(this, catch.record)
                }
                if (catch.isWatchlistHit && catch.record.typeCode.isNotEmpty()) {
                    NotificationHelper.notifyWatchlistHit(this, catch.record, spec)
                }
                if (catch.isNewModel) {
                    NotificationHelper.notifyNewModel(this, catch.record, spec, catch.totalModels)
                } else if (catch.isRareSighting) {
                    NotificationHelper.notifyRareSighting(this, catch.record, spec)
                } else if (catch.isNewAircraft) {
                    NotificationHelper.notifyNewAircraft(this, catch.record, catch.totalAircraft)
                }
            }
            if (event is BleEvent.Packet) {
                if (repository.state.value.liveNetworkEnabled) {
                    NetworkGate.enqueueLiveEnrichment(applicationContext, repository, event.icao)
                }
                repository.checkAndConsumeProgressionNotification()?.let { (rank, badges) ->
                    NotificationHelper.notifyProgressionUnlocked(this, rank, badges)
                }
            } else if (event is BleEvent.SyncEnd && repository.state.value.liveNetworkEnabled) {
                serviceScope.launch {
                    NetworkGate.runOneShotSync(
                        applicationContext,
                        repository,
                        maxItems = 25,
                        clearBackoff = false,
                        userInitiated = false
                    )
                }
            }
        }
    }

    private fun updateForegroundText(text: String) {
        val nm = getSystemService(android.app.NotificationManager::class.java) ?: return
        nm.notify(
            NotificationHelper.SERVICE_NOTIFICATION_ID,
            NotificationHelper.buildServiceNotification(this, text)
        )
    }

    companion object {
        val SERVICE_UUID: UUID = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e")
        val RX_CHAR_UUID: UUID = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")
        val TX_CHAR_UUID: UUID = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}
