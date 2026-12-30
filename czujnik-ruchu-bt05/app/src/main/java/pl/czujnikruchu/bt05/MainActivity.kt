package pl.czujnikruchu.bt05

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var txtStatus: TextView
    private lateinit var cardAlert: MaterialCardView
    private lateinit var txtAlertTitle: TextView
    private lateinit var txtAlertTime: TextView
    private lateinit var txtLog: TextView
    private lateinit var btnConnect: MaterialButton
    private lateinit var btnReset: MaterialButton
    private lateinit var btnDisconnect: MaterialButton
    private lateinit var btnTestNotification: MaterialButton

    private var pendingStartService = false
    private var pendingTestNotification = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val allGranted = results.values.all { it }
        if (allGranted) {
            if (pendingStartService) {
                pendingStartService = false
                startMonitoringService()
            } else if (pendingTestNotification) {
                pendingTestNotification = false
                sendTestAlert()
            }
        } else {
            pendingStartService = false
            pendingTestNotification = false
            Toast.makeText(
                this,
                "Nadaj wszystkie wymagane uprawnienia Bluetooth i powiadomień.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        BleMotionService.createNotificationChannels(this)

        txtStatus = findViewById(R.id.txtStatus)
        cardAlert = findViewById(R.id.cardAlert)
        txtAlertTitle = findViewById(R.id.txtAlertTitle)
        txtAlertTime = findViewById(R.id.txtAlertTime)
        txtLog = findViewById(R.id.txtLog)
        btnConnect = findViewById(R.id.btnConnect)
        btnReset = findViewById(R.id.btnReset)
        btnDisconnect = findViewById(R.id.btnDisconnect)
        btnTestNotification = findViewById(R.id.btnTestNotification)

        btnConnect.setOnClickListener {
            ensurePermissionsAndStart()
        }

        btnDisconnect.setOnClickListener {
            val intent = Intent(this, BleMotionService::class.java).apply {
                action = BleMotionService.ACTION_STOP
            }
            startService(intent)
        }

        btnReset.setOnClickListener {
            MotionState.clearAlert()
            BleMotionService.cancelAlertNotification(this)
        }

        btnTestNotification.setOnClickListener {
            if (hasNotificationPermission()) {
                sendTestAlert()
            } else {
                pendingTestNotification = true
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                }
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                MotionState.state.collect { state ->
                    render(state)
                }
            }
        }
    }

    private fun render(state: UiState) {
        txtStatus.text = "Status: ${state.status}"
        txtLog.text = state.logs.joinToString("\n")
        btnConnect.isEnabled = !state.isServiceRunning
        btnDisconnect.isEnabled = state.isServiceRunning

        if (state.isAlertActive) {
            cardAlert.setCardBackgroundColor(ContextCompat.getColor(this, R.color.alert_red_bg))
            txtAlertTitle.setTextColor(ContextCompat.getColor(this, R.color.alert_red_text))
            txtAlertTime.setTextColor(ContextCompat.getColor(this, R.color.alert_red_text))
            txtAlertTitle.text = "WYKRYTO RUCH!"
            txtAlertTime.text = "Ostatni alert: ${state.lastAlertTime ?: "-"}"
        } else {
            cardAlert.setCardBackgroundColor(ContextCompat.getColor(this, R.color.alert_ok_bg))
            txtAlertTitle.setTextColor(ContextCompat.getColor(this, R.color.alert_ok_text))
            txtAlertTime.setTextColor(ContextCompat.getColor(this, R.color.alert_ok_text))
            txtAlertTitle.text = "Brak ruchu"
            txtAlertTime.text = if (state.lastAlertTime != null) {
                "Poprzedni alert: ${state.lastAlertTime}"
            } else {
                "Oczekiwanie na sygnał z czujnika"
            }
        }
    }

    private fun ensurePermissionsAndStart() {
        val btManager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter: BluetoothAdapter? = btManager.adapter
        if (adapter == null) {
            Toast.makeText(this, "Brak modułu Bluetooth w telefonie.", Toast.LENGTH_LONG).show()
            return
        }
        if (!adapter.isEnabled) {
            Toast.makeText(this, "Najpierw włącz Bluetooth w ustawieniach telefonu.", Toast.LENGTH_LONG).show()
            return
        }

        val missing = requiredPermissions().filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

        if (missing.isEmpty()) {
            startMonitoringService()
        } else {
            pendingStartService = true
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun requiredPermissions(): List<String> {
        val list = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            list.add(Manifest.permission.BLUETOOTH_SCAN)
            list.add(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            list.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        return list
    }

    private fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun startMonitoringService() {
        val intent = Intent(this, BleMotionService::class.java).apply {
            action = BleMotionService.ACTION_START
        }
        ContextCompat.startForegroundService(this, intent)
    }

    private fun sendTestAlert() {
        MotionState.triggerAlert("Test powiadomienia")
        BleMotionService.postAlertNotification(
            context = this,
            text = "Testowe powiadomienie o ${MotionState.currentTime()}"
        )
    }
}
