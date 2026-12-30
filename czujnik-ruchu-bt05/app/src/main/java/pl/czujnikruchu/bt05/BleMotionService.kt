package pl.czujnikruchu.bt05

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import java.nio.charset.StandardCharsets
import java.util.UUID

@SuppressLint("MissingPermission")
class BleMotionService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var bluetoothAdapter: BluetoothAdapter? = null
    private var bluetoothGatt: BluetoothGatt? = null
    private var isScanning = false
    private var isStopping = false
    private val lineBuffer = StringBuilder()

    private val stopScanRunnable = Runnable {
        if (isScanning) {
            stopScanning()
            if (!MotionState.state.value.isConnected && !isStopping) {
                MotionState.addLog("Nie znaleziono BT05. Ponawiam za 4 s...")
                MotionState.setStatus("Szukam ponownie...", isConnected = false)
                scheduleReconnect(4000L)
            }
        }
    }

    private val reconnectRunnable = Runnable {
        if (!isStopping && !MotionState.state.value.isConnected) {
            startScanning()
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels(this)
        val manager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        bluetoothAdapter = manager.adapter
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopServiceCleanly()
                return START_NOT_STICKY
            }
            ACTION_CLEAR_ALERT -> {
                MotionState.clearAlert()
                cancelAlertNotification(this)
                return START_STICKY
            }
            else -> {
                isStopping = false
                startForegroundCompat("Szukam modułu BT05...")
                MotionState.setStatus("Szukam BT05...", isConnected = false, isServiceRunning = true)
                startScanning()
                return START_STICKY
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isStopping = true
        handler.removeCallbacksAndMessages(null)
        stopScanning()
        closeGatt()
        MotionState.setStatus("Rozłączony", isConnected = false, isServiceRunning = false)
        super.onDestroy()
    }

    private fun stopServiceCleanly() {
        isStopping = true
        handler.removeCallbacksAndMessages(null)
        stopScanning()
        closeGatt()
        MotionState.setStatus("Rozłączony", isConnected = false, isServiceRunning = false)
        MotionState.addLog("Rozłączono przez użytkownika.")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startForegroundCompat(text: String) {
        val notification = buildStatusNotification(text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID_STATUS,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            )
        } else {
            startForeground(NOTIFICATION_ID_STATUS, notification)
        }
    }

    private fun updateStatusNotification(text: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID_STATUS, buildStatusNotification(text))
    }

    private fun buildStatusNotification(text: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, BleMotionService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_STATUS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Czujnik Ruchu BT05")
            .setContentText(text)
            .setContentIntent(openPending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "Rozłącz", stopPending)
            .build()
    }

    private fun startScanning() {
        if (isStopping) return
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            MotionState.setStatus("Włącz Bluetooth!", isConnected = false)
            MotionState.addLog("Bluetooth jest wyłączony.")
            updateStatusNotification("Włącz Bluetooth w telefonie")
            return
        }
        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            MotionState.setStatus("Brak skanera BLE", isConnected = false)
            MotionState.addLog("Telefon nie udostępnia skanera BLE.")
            return
        }

        stopScanning()
        handler.removeCallbacks(reconnectRunnable)
        closeGatt()

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        try {
            scanner.startScan(null, settings, scanCallback)
            isScanning = true
            MotionState.setStatus("Szukam BT05...", isConnected = false)
            MotionState.addLog("Skanowanie BLE...")
            updateStatusNotification("Szukam modułu BT05...")
            handler.postDelayed(stopScanRunnable, SCAN_TIMEOUT_MS)
        } catch (e: SecurityException) {
            MotionState.setStatus("Brak uprawnień Bluetooth", isConnected = false)
            MotionState.addLog("Błąd uprawnień: ${e.message}")
        } catch (e: Exception) {
            MotionState.addLog("Błąd startu skanowania: ${e.message}")
            scheduleReconnect(4000L)
        }
    }

    private fun stopScanning() {
        if (!isScanning) return
        handler.removeCallbacks(stopScanRunnable)
        try {
            bluetoothAdapter?.bluetoothLeScanner?.stopScan(scanCallback)
        } catch (_: Exception) {
        }
        isScanning = false
    }

    private fun scheduleReconnect(delayMs: Long) {
        if (isStopping) return
        handler.removeCallbacks(reconnectRunnable)
        handler.postDelayed(reconnectRunnable, delayMs)
    }

    private fun closeGatt() {
        try {
            bluetoothGatt?.disconnect()
            bluetoothGatt?.close()
        } catch (_: Exception) {
        }
        bluetoothGatt = null
        synchronized(lineBuffer) {
            lineBuffer.clear()
        }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            if (isStopping) return
            val device = result.device ?: return
            val name = try {
                device.name ?: result.scanRecord?.deviceName ?: ""
            } catch (_: SecurityException) {
                ""
            }
            val matchesName = name.contains("BT05", ignoreCase = true) ||
                name.contains("MLT-BT05", ignoreCase = true)
            val matchesService = result.scanRecord?.serviceUuids?.any {
                it.uuid.equals(SERVICE_UUID)
            } == true

            if (matchesName || matchesService) {
                stopScanning()
                val label = name.ifBlank { device.address }
                MotionState.setStatus("Łączenie z $label...", isConnected = false)
                MotionState.addLog("Znaleziono $label (${device.address})")
                updateStatusNotification("Łączenie z $label...")

                try {
                    bluetoothGatt = device.connectGatt(
                        this@BleMotionService,
                        false,
                        gattCallback,
                        android.bluetooth.BluetoothDevice.TRANSPORT_LE
                    )
                } catch (e: SecurityException) {
                    MotionState.addLog("Brak uprawnień do połączenia: ${e.message}")
                }
            }
        }

        override fun onScanFailed(errorCode: Int) {
            isScanning = false
            MotionState.addLog("Błąd skanowania BLE (kod $errorCode)")
            scheduleReconnect(5000L)
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (isStopping) {
                closeGatt()
                return
            }

            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                MotionState.setStatus("Odkrywanie usług BT05...", isConnected = false)
                MotionState.addLog("Połączono z GATT, szukam usługi FFE0...")
                try {
                    gatt.discoverServices()
                } catch (e: SecurityException) {
                    MotionState.addLog("Błąd discoverServices: ${e.message}")
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                closeGatt()
                MotionState.setStatus("Rozłączono — ponawiam...", isConnected = false)
                MotionState.addLog("Utracono połączenie (kod $status). Ponawiam...")
                updateStatusNotification("Rozłączono — próbuję ponownie...")
                scheduleReconnect(3000L)
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                MotionState.addLog("Błąd usług GATT (kod $status)")
                scheduleReconnect(3000L)
                return
            }

            val service = gatt.getService(SERVICE_UUID)
            val characteristic = service?.getCharacteristic(CHAR_UUID)
            if (characteristic == null) {
                MotionState.addLog("Nie znaleziono usługi FFE0 / FFE1 na urządzeniu.")
                updateStatusNotification("Brak usługi FFE0/FFE1")
                return
            }

            try {
                val ok = gatt.setCharacteristicNotification(characteristic, true)
                val descriptor = characteristic.getDescriptor(CCCD_UUID)
                if (descriptor != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        gatt.writeDescriptor(
                            descriptor,
                            BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                        )
                    } else {
                        @Suppress("DEPRECATION")
                        descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                        @Suppress("DEPRECATION")
                        gatt.writeDescriptor(descriptor)
                    }
                }
                if (ok) {
                    MotionState.setStatus("Połączono z BT05 — nasłuch aktywny", isConnected = true)
                    MotionState.addLog("Nasłuch powiadomień FFE1 włączony.")
                    updateStatusNotification("Połączono — monitorowanie ruchu aktywne")
                }
            } catch (e: SecurityException) {
                MotionState.addLog("Brak uprawnień GATT: ${e.message}")
            }
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            if (characteristic.uuid == CHAR_UUID) {
                handleIncomingBytes(value)
            }
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && characteristic.uuid == CHAR_UUID) {
                @Suppress("DEPRECATION")
                val value = characteristic.value ?: return
                handleIncomingBytes(value)
            }
        }
    }

    private fun handleIncomingBytes(bytes: ByteArray) {
        val chunk = String(bytes, StandardCharsets.UTF_8)
        val completeLines = mutableListOf<String>()

        synchronized(lineBuffer) {
            lineBuffer.append(chunk)

            while (true) {
                val newlineIdx = lineBuffer.indexOf("\n")
                if (newlineIdx == -1) break
                val line = lineBuffer.substring(0, newlineIdx).trim()
                lineBuffer.delete(0, newlineIdx + 1)
                if (line.isNotEmpty()) {
                    completeLines.add(line)
                }
            }

            // Gdy linia przekroczy limit bez znaku nowej linii
            if (lineBuffer.length > 200) {
                val fallback = lineBuffer.toString().trim()
                lineBuffer.clear()
                if (fallback.isNotEmpty()) {
                    completeLines.add(fallback)
                }
            }
        }

        completeLines.forEach { handleLine(it) }
    }

    private fun handleLine(line: String) {
        if (line.contains("ALERT", ignoreCase = true)) {
            MotionState.triggerAlert(line)
            postAlertNotification(
                context = this,
                text = "Czujnik wykrył ruch o ${MotionState.currentTime()}"
            )
        } else {
            MotionState.addLog("BT05: $line")
        }
    }

    companion object {
        const val ACTION_START = "pl.czujnikruchu.bt05.ACTION_START"
        const val ACTION_STOP = "pl.czujnikruchu.bt05.ACTION_STOP"
        const val ACTION_CLEAR_ALERT = "pl.czujnikruchu.bt05.ACTION_CLEAR_ALERT"

        private const val CHANNEL_STATUS = "bt05_status_channel"
        private const val CHANNEL_ALERT = "bt05_alert_channel"
        private const val NOTIFICATION_ID_STATUS = 1001
        private const val NOTIFICATION_ID_ALERT = 1002
        private const val SCAN_TIMEOUT_MS = 15_000L

        val SERVICE_UUID: UUID = UUID.fromString("0000ffe0-0000-1000-8000-00805f9b34fb")
        val CHAR_UUID: UUID = UUID.fromString("0000ffe1-0000-1000-8000-00805f9b34fb")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        fun createNotificationChannels(context: Context) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val statusChannel = NotificationChannel(
                CHANNEL_STATUS,
                "Status połączenia BT05",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Stałe powiadomienie informujące, że czujnik działa w tle."
                setShowBadge(false)
            }

            val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            val alertChannel = NotificationChannel(
                CHANNEL_ALERT,
                "Alarmy wykrycia ruchu",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Głośne powiadomienia alarmowe z wibracją po wykryciu ruchu."
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 450, 150, 450)
                setSound(soundUri, audioAttributes)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }

            nm.createNotificationChannel(statusChannel)
            nm.createNotificationChannel(alertChannel)
        }

        fun postAlertNotification(context: Context, text: String) {
            createNotificationChannels(context)

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openPending = PendingIntent.getActivity(
                context,
                2,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(context, CHANNEL_ALERT)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("ALERT: Wykryto ruch!")
                .setContentText(text)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setAutoCancel(true)
                .setVibrate(longArrayOf(0, 450, 150, 450))
                .setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
                .setContentIntent(openPending)
                .build()

            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIFICATION_ID_ALERT, notification)
        }

        fun cancelAlertNotification(context: Context) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(NOTIFICATION_ID_ALERT)
        }
    }
}
