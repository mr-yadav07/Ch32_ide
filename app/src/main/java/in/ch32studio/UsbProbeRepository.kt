package com.ch32studio

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.hardware.usb.UsbDeviceConnection
import android.os.Build

/**
 * Android USB host discovery and user-granted device permission.
 *
 * This layer intentionally stops before transport/protocol operations. WCH-LinkE
 * descriptors and firmware mode must be checked on the user's physical unit.
 */
class UsbProbeRepository(context: Context) {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(Context.USB_SERVICE) as UsbManager
    private val permissionAction = "${appContext.packageName}.USB_PERMISSION"

    data class DeviceInfo(
        val device: UsbDevice,
        val displayName: String,
        val interfaceDetails: String,
        val hasPermission: Boolean
    )

    fun devices(): List<DeviceInfo> =
        manager.deviceList.values
            .sortedBy { it.deviceId }
            .map { device ->
                val details = (0 until device.interfaceCount).joinToString("\n") { index ->
                    val usbInterface = device.getInterface(index)
                    val endpoints = (0 until usbInterface.endpointCount).joinToString { endpointIndex ->
                        val endpoint = usbInterface.getEndpoint(endpointIndex)
                        val direction = if (endpoint.direction == 0) "OUT" else "IN"
                        "EP%02X %s type=%d max=%d".format(
                            endpoint.address, direction, endpoint.type, endpoint.maxPacketSize
                        )
                    }
                    "Interface $index: class=${usbInterface.interfaceClass}, subclass=${usbInterface.interfaceSubclass}, protocol=${usbInterface.interfaceProtocol}\n  $endpoints"
                }
                val name = buildString {
                    append(device.deviceName)
                    append("  VID=%04X PID=%04X".format(device.vendorId, device.productId))
                    device.manufacturerName?.let { append("\nManufacturer: $it") }
                    device.productName?.let { append("\nProduct: $it") }
                    runCatching { device.serialNumber }.getOrNull()?.let { append("\nSerial: $it") }
                }
                DeviceInfo(
                    device = device,
                    displayName = name,
                    interfaceDetails = details.ifBlank { "No USB interfaces reported." },
                    hasPermission = manager.hasPermission(device)
                )
            }

    fun hasPermission(device: UsbDevice): Boolean = manager.hasPermission(device)

    /** Opens a connection only after Android has granted USB permission. */
    fun openConnection(device: UsbDevice): UsbDeviceConnection? =
        if (manager.hasPermission(device)) manager.openDevice(device) else null

    /**
     * Ask Android to show the USB permission prompt. The callback is invoked
     * after the system response. A successful permission grant is not a
     * statement that the attached device is a WCH-LinkE.
     */
    fun requestPermission(device: UsbDevice, onResult: (Boolean) -> Unit) {
        if (manager.hasPermission(device)) {
            onResult(true)
            return
        }

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != permissionAction) return
                try {
                    appContext.unregisterReceiver(this)
                } catch (_: IllegalArgumentException) {
                }
                val returnedDevice = intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
                if (returnedDevice?.deviceId != device.deviceId) return
                onResult(intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false))
            }
        }

        val filter = IntentFilter(permissionAction)
        if (Build.VERSION.SDK_INT >= 33) {
            appContext.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            appContext.registerReceiver(receiver, filter)
        }

        val permissionIntent = PendingIntent.getBroadcast(
            appContext,
            device.deviceId,
            Intent(permissionAction).setPackage(appContext.packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
        try {
            manager.requestPermission(device, permissionIntent)
        } catch (error: Exception) {
            try {
                appContext.unregisterReceiver(receiver)
            } catch (_: IllegalArgumentException) {
            }
            onResult(false)
        }
    }

    fun isUsbHostSupported(): Boolean =
        appContext.packageManager.hasSystemFeature("android.hardware.usb.host")
}
