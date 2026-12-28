package com.ejemplo.laptimer

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import com.hoho.android.usbserial.util.SerialInputOutputManager
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class UsbSerialManager(
    private val context: Context,
    private val onData: (ByteArray) -> Unit,
    private val onStatus: (String) -> Unit
) : SerialInputOutputManager.Listener {

    companion object {
        private const val TAG = "UsbSerialManager"
    }

    private val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
    private val ioExecutor: ExecutorService = Executors.newCachedThreadPool()
    private var port: UsbSerialPort? = null
    private var ioManager: SerialInputOutputManager? = null

    private val watchdogHandler = Handler(Looper.getMainLooper())
    private val reconnectRunnable = Runnable { if (watchdogStarted) openPort() }
    private var lastDataReceivedMs = System.currentTimeMillis()
    private var watchdogStarted = false

    private val watchdog = object : Runnable {
        override fun run() {
            if (port != null) {
                val idleMs = System.currentTimeMillis() - lastDataReceivedMs
                if (idleMs > 4000L) {
                    Log.w(TAG, "Watchdog: No NMEA data for ${idleMs}ms. Recovering...")
                    onStatus("Reconnecting USB GPS...")
                    disconnect()
                    scheduleReconnect()
                    lastDataReceivedMs = System.currentTimeMillis()
                }
            } else {
                findDriver()?.let { driver ->
                    Log.i(TAG, "Watchdog: Found USB driver. Connecting...")
                    openPort()
                }
            }
            watchdogHandler.postDelayed(this, 3000L)
        }
    }

    val permissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val action = intent.action
            val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
            } else {
                @Suppress("DEPRECATION") intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
            }
            Log.i(TAG, "BroadcastReceiver: action=$action, device=${device?.deviceName}")

            when (action) {
                UsbSerialConfig.ACTION_USB_PERMISSION -> {
                    if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) openPort()
                    else onStatus("USB permission denied")
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> scheduleReconnect()
                UsbManager.ACTION_USB_DEVICE_DETACHED -> { onStatus("USB Disconnected"); disconnect() }
            }
        }
    }

    fun findDriver(): UsbSerialDriver? {
        val defaultDriver = UsbSerialProber.getDefaultProber().findAllDrivers(usbManager).firstOrNull()
        if (defaultDriver != null) return defaultDriver

        return UsbSerialConfig.buildProber().findAllDrivers(usbManager).firstOrNull()
    }

    private fun scheduleReconnect() {
        if (watchdogStarted) {
            watchdogHandler.removeCallbacks(reconnectRunnable)
            watchdogHandler.postDelayed(reconnectRunnable, UsbSerialConfig.RECONNECT_DELAY_MS)
        }
    }

    fun connect(): Boolean {
        if (!watchdogStarted) {
            watchdogStarted = true
            watchdogHandler.postDelayed(watchdog, 3000L)
        }
        if (port != null) return true
        val driver = findDriver()
        if (driver == null) {
            onStatus("Connect antenna via USB")
            return false
        }
        openPort()
        return isConnected
    }

    fun openPort() {
        watchdogHandler.removeCallbacks(reconnectRunnable)
        if (!watchdogStarted) {
            watchdogStarted = true
            watchdogHandler.postDelayed(watchdog, 3000L)
        }
        val driver = findDriver()
        if (driver == null) {
            onStatus("Antenna not detected")
            return
        }
        val device = driver.device
        if (!usbManager.hasPermission(device)) {
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            else PendingIntent.FLAG_UPDATE_CURRENT
            val intent = Intent(UsbSerialConfig.ACTION_USB_PERMISSION).setPackage(context.packageName)
            usbManager.requestPermission(
                device,
                PendingIntent.getBroadcast(context, 0, intent, flags)
            )
            onStatus("Requesting USB permission...")
            return
        }

        val connection = usbManager.openDevice(device)
        if (connection == null) {
            onStatus("Could not open USB device")
            return
        }
        if (driver.ports.isEmpty()) {
            onStatus("No serial ports on device")
            connection.close()
            return
        }

        val p = driver.ports[0]
        try {
            p.open(connection)
            p.setParameters(UsbSerialConfig.BAUD_RATE, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
        } catch (e: Exception) {
            onStatus("USB error: ${e.message}")
            runCatching { p.close() }
            return
        }

        port = p
        lastDataReceivedMs = System.currentTimeMillis()
        ioManager = SerialInputOutputManager(p, this).also {
            ioExecutor.submit(it)
        }
        onStatus("Waiting for GPS...")
    }

    fun disconnect() {
        ioManager?.let { manager -> manager.listener = null; runCatching { manager.stop() } }
        ioManager = null
        runCatching { port?.close() }
        port = null
    }

    fun shutdown() {
        watchdogHandler.removeCallbacks(reconnectRunnable)
        watchdogHandler.removeCallbacks(watchdog)
        watchdogStarted = false
        disconnect()
        ioExecutor.shutdownNow()
    }

    val isConnected: Boolean get() = port != null

    override fun onNewData(data: ByteArray) {
        lastDataReceivedMs = System.currentTimeMillis()
        onData(data)
    }

    override fun onRunError(e: Exception) {
        Log.e(TAG, "onRunError: SerialInputOutputManager run error: ${e.message}", e)
        onStatus("USB Reconnecting...")
        disconnect()
        scheduleReconnect()
    }
}
