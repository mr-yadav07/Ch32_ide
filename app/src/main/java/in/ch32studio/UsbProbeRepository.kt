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
    private val permissionActionPrefix = "${appContext.packageName}.USB_PERMISSION"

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
     * Ask Android to show the USB permission prompt. Each device receives a
     * distinct action as well as a distinct PendingIntent request code, so
     * simultaneous prompts cannot consume one another's broadcasts.
     */
    fun requestPermission(device: UsbDevice, onResult: (Boolean) -> Unit) {
        if (manager.hasPermission(device)) {
            onResult(true)
            return
        }

        val action = "$permissionActionPrefix.${device.deviceId}"
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != action) return
                val returnedDevice = intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
                // Ignore unrelated broadcasts without unregistering this device's listener.
                if (returnedDevice != null && returnedDevice.deviceId != device.deviceId) return
                unregisterReceiverSafely(this)
                val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) &&
                    manager.hasPermission(device)
                onResult(granted)
            }
        }

        try {
            val filter = IntentFilter(action)
            if (Build.VERSION.SDK_INT >= 33) {
                appContext.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                appContext.registerReceiver(receiver, filter)
            }

            val permissionIntent = PendingIntent.getBroadcast(
                appContext,
                device.deviceId,
                Intent(action).setPackage(appContext.packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            manager.requestPermission(device, permissionIntent)
        } catch (_: Exception) {
            unregisterReceiverSafely(receiver)
            onResult(false)
        }
    }

    /**
     * Register for an actual Android USB detach broadcast. A negative CDC bulk
     * read can mean either timeout or disconnection; this signal lets the UI
     * distinguish a physically removed device from an idle serial line.
     *
     * The returned handle must be closed when the observing screen/session ends.
     */
    fun registerDetachListener(deviceId: Int, onDetached: () -> Unit): AutoCloseable {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != UsbManager.ACTION_USB_DEVICE_DETACHED) return
                val detached = intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
                if (detached?.deviceId != deviceId) return
                unregisterReceiverSafely(this)
                onDetached()
            }
        }
        val filter = IntentFilter(UsbManager.ACTION_USB_DEVICE_DETACHED)
        if (Build.VERSION.SDK_INT >= 33) {
            appContext.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            appContext.registerReceiver(receiver, filter)
        }

        return AutoCloseable { unregisterReceiverSafely(receiver) }
    }


    /** Listen for USB plug/unplug events while the app process is alive. */
    fun registerUsbChangeListener(onChanged: (UsbDevice?, Boolean) -> Unit): AutoCloseable {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val attached = intent.action == UsbManager.ACTION_USB_DEVICE_ATTACHED
                if (!attached && intent.action != UsbManager.ACTION_USB_DEVICE_DETACHED) return
                val changed = intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
                onChanged(changed, attached)
            }
        }
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            appContext.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            appContext.registerReceiver(receiver, filter)
        }
        return AutoCloseable { unregisterReceiverSafely(receiver) }
    }

    private fun unregisterReceiverSafely(receiver: BroadcastReceiver) {
        try {
            appContext.unregisterReceiver(receiver)
        } catch (_: IllegalArgumentException) {
            // Already unregistered after a matching one-shot broadcast.
        }
    }

    fun isUsbHostSupported(): Boolean =
        appContext.packageManager.hasSystemFeature("android.hardware.usb.host")
}
