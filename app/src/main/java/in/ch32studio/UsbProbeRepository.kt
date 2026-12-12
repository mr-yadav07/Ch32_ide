package com.ch32studio

import android.content.Context
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager

/**
 * Enumerates USB devices through Android USB Host API.
 * It deliberately does not assume a WCH-LinkE VID/PID: revisions and firmware
 * can expose different descriptors. Protocol support is a separate milestone.
 */
class UsbProbeRepository(context: Context) {
    private val manager = context.getSystemService(Context.USB_SERVICE) as UsbManager

    data class DeviceInfo(
        val device: UsbDevice,
        val displayName: String,
        val hasPermission: Boolean
    )

    fun devices(): List<DeviceInfo> =
        manager.deviceList.values.map { device ->
            val interfaces = (0 until device.interfaceCount).joinToString { index ->
                val usbInterface = device.getInterface(index)
                "if$index class=${usbInterface.interfaceClass} endpoints=${usbInterface.endpointCount}"
            }
            DeviceInfo(
                device = device,
                displayName = "${device.deviceName}  VID=%04X PID=%04X  ${interfaces}"
                    .format(device.vendorId, device.productId),
                hasPermission = manager.hasPermission(device)
            )
        }

    fun hasPermission(device: UsbDevice): Boolean = manager.hasPermission(device)
}
