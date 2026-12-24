package org.opencpn.compose.serial

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import java.io.File

data class SerialPortInfo(
    val id: String,
    val displayName: String,
    val driverType: String,
    val devicePath: String,
    val vendorId: Int = 0,
    val productId: Int = 0,
    val hasPermission: Boolean = false,
    val isUsb: Boolean = true,
)

/**
 * Discovers USB-Serial adapters (FTDI, Silicon Labs CP210x, Prolific PL2303,
 * QinHeng CH34x, standard USB CDC-ACM) via Android UsbManager plus any readable
 * /dev/ttyUSB*, /dev/ttyACM*, or /dev/ttyS* nodes on LineageOS/Android 12+.
 */
class SerialPortManager(private val context: Context) {

    private val usbManager: UsbManager?
        get() = context.getSystemService(Context.USB_SERVICE) as? UsbManager

    fun listSerialPorts(): List<SerialPortInfo> {
        val ports = mutableListOf<SerialPortInfo>()

        // 1. USB Host serial adapters (NMEA 0183 / AIS USB dongles, GPS pucks, Actisense, etc.)
        val mgr = usbManager
        if (mgr != null) {
            for ((_, device) in mgr.deviceList) {
                val driver = detectUsbSerialDriver(device) ?: continue
                val product = device.productName?.takeIf { it.isNotBlank() }
                    ?: "USB Serial (%04X:%04X)".format(device.vendorId, device.productId)
                ports.add(
                    SerialPortInfo(
                        id = "usb:${device.deviceName}",
                        displayName = product,
                        driverType = driver,
                        devicePath = device.deviceName,
                        vendorId = device.vendorId,
                        productId = device.productId,
                        hasPermission = mgr.hasPermission(device),
                        isUsb = true,
                    ),
                )
            }
        }

        // 2. Kernel /dev/tty* serial devices (for LineageOS devices with exposed UART/USB-TTY)
        val devDir = File("/dev")
        val ttyPrefixes = listOf("ttyUSB", "ttyACM", "ttyAMA", "ttyS", "rfcomm")
        devDir.listFiles()?.forEach { file ->
            val name = file.name
            if (ttyPrefixes.any { name.startsWith(it) } && file.exists() && file.canRead()) {
                val path = file.absolutePath
                if (ports.none { it.devicePath == path }) {
                    ports.add(
                        SerialPortInfo(
                            id = "tty:$path",
                            displayName = name,
                            driverType = "TTY",
                            devicePath = path,
                            hasPermission = file.canRead(),
                            isUsb = false,
                        ),
                    )
                }
            }
        }

        return ports.sortedBy { it.displayName }
    }

    fun requestUsbPermission(devicePath: String): Boolean {
        val mgr = usbManager ?: return false
        val device = mgr.deviceList.values.firstOrNull { it.deviceName == devicePath } ?: return false
        if (mgr.hasPermission(device)) return true

        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pi = PendingIntent.getBroadcast(
            context,
            0,
            Intent(ACTION_USB_PERMISSION).setPackage(context.packageName),
            flags,
        )
        mgr.requestPermission(device, pi)
        return false
    }

    private fun detectUsbSerialDriver(device: UsbDevice): String? {
        when (device.vendorId) {
            0x0403 -> return "FTDI"
            0x10C4 -> return "CP210x"
            0x067B -> return "Prolific PL2303"
            0x1A86 -> return "CH34x"
            0x1546 -> return "u-blox GNSS"
            0x091E -> return "Garmin USB"
        }
        if (device.deviceClass == UsbConstants.USB_CLASS_COMM) {
            return "USB CDC-ACM"
        }
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            if (intf.interfaceClass == UsbConstants.USB_CLASS_COMM ||
                intf.interfaceClass == UsbConstants.USB_CLASS_CDC_DATA
            ) {
                return "USB CDC-ACM"
            }
        }
        return null
    }

    companion object {
        const val ACTION_USB_PERMISSION = "org.opencpn.compose.USB_SERIAL_PERMISSION"
    }
}
