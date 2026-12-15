package com.ch32studio

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface

/**
 * CDC-ACM serial transport for the virtual UART exposed by WCH-LinkE.
 *
 * The WCH-LinkE is a composite USB device:
 * - interface 0: vendor-specific WCH programming protocol (owned by WchLinkEProgrammer)
 * - interface 1: CDC-ACM control
 * - interface 2: CDC data (bulk IN 0x83 / OUT 0x03 on the documented WCH-Link layout)
 *
 * This class discovers CDC interfaces from descriptors rather than hardcoding
 * interface numbers or endpoint addresses. It never claims the programmer
 * interface and therefore keeps serial I/O separate from flash operations.
 */
class WchLinkSerialTransport(private val usb: UsbProbeRepository) {

    data class PortDescriptor(
        val controlInterface: UsbInterface,
        val dataInterface: UsbInterface,
        val input: UsbEndpoint,
        val output: UsbEndpoint
    ) {
        val description: String
            get() = "CDC-ACM • control IF ${controlInterface.id} / data IF ${dataInterface.id} • " +
                "IN 0x${input.address.toString(16).padStart(2, '0')} / " +
                "OUT 0x${output.address.toString(16).padStart(2, '0')}"
    }

    fun supports(device: UsbDevice): Boolean = findPort(device) != null

    fun open(device: UsbDevice, baudRate: Int): Session {
        require(baudRate in SUPPORTED_BAUD_RATES) {
            "Unsupported baud rate: $baudRate"
        }
        require(usb.hasPermission(device)) {
            "Android USB permission is required before opening the serial port."
        }
        val port = findPort(device)
            ?: error("No CDC-ACM serial interface was found on this USB device.")

        val connection = usb.openConnection(device)
            ?: error("Android could not open the USB serial device.")

        var controlClaimed = false
        var dataClaimed = false
        try {
            controlClaimed = connection.claimInterface(port.controlInterface, true)
            require(controlClaimed) {
                "Could not claim CDC control interface ${port.controlInterface.id}."
            }
            dataClaimed = connection.claimInterface(port.dataInterface, true)
            require(dataClaimed) {
                "Could not claim CDC data interface ${port.dataInterface.id}."
            }

            val session = Session(connection, port)
            session.setBaudRate(baudRate)
            session.setControlLines(dtr = true, rts = true)
            return session
        } catch (error: Exception) {
            if (dataClaimed) runCatching { connection.releaseInterface(port.dataInterface) }
            if (controlClaimed) runCatching { connection.releaseInterface(port.controlInterface) }
            connection.close()
            throw error
        }
    }

    private fun findPort(device: UsbDevice): PortDescriptor? {
        val interfaces = (0 until device.interfaceCount).map { device.getInterface(it) }
        val controlInterfaces = interfaces.filter {
            it.interfaceClass == USB_CLASS_COMM && it.interfaceSubclass == CDC_SUBCLASS_ACM
        }

        for (control in controlInterfaces) {
            val data = interfaces.firstOrNull {
                it.interfaceClass == USB_CLASS_CDC_DATA && it.id > control.id
            } ?: interfaces.firstOrNull {
                it.interfaceClass == USB_CLASS_CDC_DATA && it.id != control.id
            } ?: continue

            val endpoints = (0 until data.endpointCount).map { data.getEndpoint(it) }
            val input = endpoints.firstOrNull {
                it.type == UsbConstants.USB_ENDPOINT_XFER_BULK &&
                    it.direction == UsbConstants.USB_DIR_IN
            } ?: continue
            val output = endpoints.firstOrNull {
                it.type == UsbConstants.USB_ENDPOINT_XFER_BULK &&
                    it.direction == UsbConstants.USB_DIR_OUT
            } ?: continue

            return PortDescriptor(control, data, input, output)
        }
        return null
    }

    class Session internal constructor(
        private val connection: UsbDeviceConnection,
        private val port: PortDescriptor
    ) : AutoCloseable {
        @Volatile
        private var closed = false

        val portDescription: String
            get() = port.description

        @Synchronized
        fun setBaudRate(baudRate: Int) {
            checkOpen()
            require(baudRate in SUPPORTED_BAUD_RATES) {
                "Unsupported baud rate: $baudRate"
            }

            // USB CDC ACM SET_LINE_CODING: baud (little-endian), 1 stop bit,
            // no parity, 8 data bits.
            val coding = ByteArray(7)
            coding[0] = (baudRate and 0xff).toByte()
            coding[1] = ((baudRate ushr 8) and 0xff).toByte()
            coding[2] = ((baudRate ushr 16) and 0xff).toByte()
            coding[3] = ((baudRate ushr 24) and 0xff).toByte()
            coding[4] = 0
            coding[5] = 0
            coding[6] = 8

            val result = connection.controlTransfer(
                CDC_CLASS_INTERFACE_OUT,
                CDC_SET_LINE_CODING,
                0,
                port.controlInterface.id,
                coding,
                coding.size,
                CONTROL_TIMEOUT_MS
            )
            check(result == coding.size) {
                "CDC SET_LINE_CODING failed ($result/${coding.size})."
            }
        }

        @Synchronized
        fun setControlLines(dtr: Boolean, rts: Boolean) {
            checkOpen()
            val value = (if (dtr) 0x01 else 0) or (if (rts) 0x02 else 0)
            val result = connection.controlTransfer(
                CDC_CLASS_INTERFACE_OUT,
                CDC_SET_CONTROL_LINE_STATE,
                value,
                port.controlInterface.id,
                null,
                0,
                CONTROL_TIMEOUT_MS
            )
            check(result >= 0) {
                "CDC SET_CONTROL_LINE_STATE failed ($result)."
            }
        }

        /** Reads one available USB serial chunk. Empty output means no bytes arrived in this poll. */
        @Synchronized
        fun readAvailable(): ByteArray {
            checkOpen()
            val capacity = maxOf(512, minOf(4096, port.input.maxPacketSize * 64))
            val buffer = ByteArray(capacity)
            val received = connection.bulkTransfer(
                port.input,
                buffer,
                buffer.size,
                READ_TIMEOUT_MS
            )
            return if (received > 0) buffer.copyOf(received) else ByteArray(0)
        }

        /** Writes the complete byte array, splitting it into endpoint-sized bulk transfers. */
        @Synchronized
        fun write(bytes: ByteArray) {
            checkOpen()
            if (bytes.isEmpty()) return
            val packetSize = maxOf(1, port.output.maxPacketSize)
            var offset = 0
            while (offset < bytes.size) {
                val length = minOf(packetSize, bytes.size - offset)
                val written = connection.bulkTransfer(
                    port.output,
                    bytes,
                    offset,
                    length,
                    WRITE_TIMEOUT_MS
                )
                check(written == length) {
                    "USB serial write failed at byte $offset ($written/$length)."
                }
                offset += written
            }
        }

        @Synchronized
        override fun close() {
            if (closed) return
            closed = true
            runCatching {
                connection.controlTransfer(
                    CDC_CLASS_INTERFACE_OUT,
                    CDC_SET_CONTROL_LINE_STATE,
                    0,
                    port.controlInterface.id,
                    null,
                    0,
                    CONTROL_TIMEOUT_MS
                )
            }
            runCatching { connection.releaseInterface(port.dataInterface) }
            runCatching { connection.releaseInterface(port.controlInterface) }
            connection.close()
        }

        private fun checkOpen() {
            check(!closed) { "Serial port is closed." }
        }
    }

    companion object {
        val SUPPORTED_BAUD_RATES = listOf(
            9600, 19200, 38400, 57600, 115200, 230400, 460800, 921600
        )

        private const val USB_CLASS_COMM = 0x02
        private const val USB_CLASS_CDC_DATA = 0x0a
        private const val CDC_SUBCLASS_ACM = 0x02
        private const val CDC_CLASS_INTERFACE_OUT = 0x21
        private const val CDC_SET_LINE_CODING = 0x20
        private const val CDC_SET_CONTROL_LINE_STATE = 0x22
        private const val CONTROL_TIMEOUT_MS = 1000
        private const val READ_TIMEOUT_MS = 25
        private const val WRITE_TIMEOUT_MS = 1500
    }
}
