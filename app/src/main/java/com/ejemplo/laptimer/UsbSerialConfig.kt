package com.ejemplo.laptimer

import com.hoho.android.usbserial.driver.CdcAcmSerialDriver
import com.hoho.android.usbserial.driver.FtdiSerialDriver
import com.hoho.android.usbserial.driver.ProlificSerialDriver
import com.hoho.android.usbserial.driver.ProbeTable

object UsbSerialConfig {
    const val ACTION_USB_PERMISSION = "com.ejemplo.laptimer.USB_PERMISSION"
    const val BAUD_RATE = 115200

    // USB Vendor IDs and Product IDs
    val USB_VID_PID = mapOf(
        "CDC_ACM" to Pair(0x1546, 0x01a9),
        "FTDI" to Pair(0x1546, 0x01a9),
        "PROLIFIC" to Pair(0x1546, 0x01a9)
    )

    fun createProbeTable(): ProbeTable {
        return ProbeTable().apply {
            USB_VID_PID["CDC_ACM"]?.let { (vid, pid) ->
                addProduct(vid, pid, CdcAcmSerialDriver::class.java)
            }
            USB_VID_PID["FTDI"]?.let { (vid, pid) ->
                addProduct(vid, pid, FtdiSerialDriver::class.java)
            }
            USB_VID_PID["PROLIFIC"]?.let { (vid, pid) ->
                addProduct(vid, pid, ProlificSerialDriver::class.java)
            }
        }
    }
}