package com.ch32studio

import android.content.Context
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import java.io.IOException

/** Arduino Nano / ATmega328P transport for upstream Funprog-ATmega firmware. */
class NanoFunprogProgrammer(context: Context) {
    private val usbManager = context.applicationContext.getSystemService(Context.USB_SERVICE) as UsbManager

    fun supports(device: UsbDevice): Boolean = runCatching {
        val driver = UsbSerialProber.getDefaultProber().probeDevice(device)
        driver != null && driver.ports.isNotEmpty()
    }.getOrDefault(false)

    fun identify(device: UsbDevice): WchLinkEProgrammer.Outcome = try {
        openSession(device).use { session ->
            val target = session.identify()
            WchLinkEProgrammer.Outcome(
                true,
                "Arduino Nano Funprog connected (firmware " + target.probeVersion + "). Detected " +
                    target.partName + ", Chip ID 0x" + target.chipId.toString(16).padStart(8, '0') + ".",
                target
            )
        }
    } catch (error: Exception) {
        WchLinkEProgrammer.Outcome(false, "Nano Funprog identification failed: " + error.message)
    }

    fun flash(
        device: UsbDevice,
        expectedTarget: WchLinkEProgrammer.TargetIdentity,
        firmware: ByteArray
    ): WchLinkEProgrammer.Outcome {
        if (firmware.isEmpty() || firmware.size > FLASH_SIZE) {
            return WchLinkEProgrammer.Outcome(false, "Firmware size must be between 1 byte and 16 KB.")
        }
        return try {
            openSession(device).use { session ->
                val current = session.identify()
                require(current.chipId == expectedTarget.chipId &&
                    current.deviceId == expectedTarget.deviceId &&
                    current.probeVariant == FUNPROG_ATMEGA_TYPE) {
                    "Nano or target changed after identification. Identify the target again."
                }
                session.writeAndVerify(firmware)
                WchLinkEProgrammer.Outcome(
                    true,
                    "NANO FLASH AND READBACK VERIFY PASSED. All " + firmware.size +
                        " firmware bytes match. Reset or power-cycle the CH32V003 to run it.",
                    current
                )
            }
        } catch (error: Exception) {
            WchLinkEProgrammer.Outcome(false, "NANO FLASH FAILED: " + error.message)
        }
    }

    private fun openSession(device: UsbDevice): FunprogSession {
        require(usbManager.hasPermission(device)) { "Android USB permission is required." }
        val driver = UsbSerialProber.getDefaultProber().probeDevice(device)
            ?: error("No supported USB-to-UART driver found. CH340/CH341, CP210x, FTDI and CDC-ACM are supported.")
        val port = driver.ports.firstOrNull() ?: error("USB serial driver has no usable port.")
        val connection = usbManager.openDevice(device) ?: error("Android could not open the USB serial adapter.")
        try {
            port.open(connection)
            port.setParameters(BAUD_INITIAL, UsbSerialPort.DATABITS_8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            // Clear stale bootloader bytes before resetting the Nano.
            runCatching { port.purgeHwBuffers(true, true) }
            // Pulse DTR to reset a classic Nano through its auto-reset capacitor.
            runCatching { port.setDTR(false) }
            runCatching { port.setRTS(false) }
            Thread.sleep(80)
            runCatching { port.setDTR(true) }
            runCatching { port.setRTS(true) }
            val session = FunprogSession(device, port, connection)
            session.awaitStartupHandshake()
            return session
        } catch (error: Exception) {
            runCatching { port.close() }
            runCatching { connection.close() }
            throw error
        }
    }

    private inner class FunprogSession(
        private val device: UsbDevice,
        private val port: UsbSerialPort,
        private val connection: android.hardware.usb.UsbDeviceConnection
    ) : AutoCloseable {
        private var closed = false
        private var firmwareVersion = "unknown"

        fun awaitStartupHandshake() {
            val deadline = System.currentTimeMillis() + STARTUP_TIMEOUT_MS
            var sawBang = false
            while (System.currentTimeMillis() < deadline) {
                val chunk = ByteArray(32)
                val count = port.read(chunk, 120)
                for (index in 0 until count) {
                    val value = chunk[index].toInt() and 0xff
                    if (sawBang) {
                        require(value == FUNPROG_ATMEGA_TYPE) {
                            "Unexpected Funprog programmer type " + value + "; expected ATmega328P type 6."
                        }
                        return
                    }
                    sawBang = value == '!'.code
                }
            }
            throw IOException("No Funprog startup banner (!6) received. Check Nano firmware and USB connection.")
        }

        fun identify(): WchLinkEProgrammer.TargetIdentity {
            checkOpen()
            val mode = transact(byteArrayOf(0xfe.toByte(), 0xfd.toByte(), 0x00))
            require(mode.size == 5) { "Invalid Funprog mode handshake (" + mode.size + " bytes)." }
            val major = mode[0].u()
            val selectedMode = mode[1].u()
            val minor = mode[2].u()
            val programmerType = mode[3].u() ushr 4
            require(selectedMode == 0 && programmerType == FUNPROG_ATMEGA_TYPE) {
                "Unexpected programmer mode/type: mode=" + selectedMode + " type=" + programmerType + "."
            }
            firmwareVersion = major.toString() + "." + minor

            transact(byteArrayOf(0xfe.toByte(), 0x0a))
            val init = transact(byteArrayOf(0xfe.toByte(), 0x0e))
            require(init.size == 1 && init[0].u() == 0) {
                "SWIO initialization failed: " + (init.firstOrNull()?.u() ?: "no status") + "."
            }

            val detected = transact(byteArrayOf(0xfe.toByte(), 0x10))
            require(detected.size == 7 && detected[0].u() == 0xce) {
                "Funprog could not determine target chip (reply length " + detected.size + ")."
            }
            val sevenfId = detected[1].u().toLong() or
                (detected[2].u().toLong() shl 8) or
                (detected[3].u().toLong() shl 16) or
                (detected[4].u().toLong() shl 24)
            val chipType = detected[5].u() or (detected[6].u() shl 8)
            require((sevenfId and CH32V003_ID_MASK) == CH32V003_ID_VALUE &&
                (chipType and 0x7fff) == CH32V003_FUNPROG_CHIP_TYPE) {
                "Wrong target. Expected CH32V003F4P6; got ID 0x" +
                    sevenfId.toString(16).padStart(8, '0') + " / type 0x" + chipType.toString(16) + "."
            }
            require((chipType and 0x8000) == 0) { "Target reports read protection. No programming attempted." }
            return WchLinkEProgrammer.TargetIdentity(
                probeVersion = firmwareVersion,
                probeVariant = FUNPROG_ATMEGA_TYPE,
                chipId = sevenfId,
                partName = "CH32V003F4P6",
                serial = runCatching { device.serialNumber }.getOrNull(),
                deviceId = device.deviceId
            )
        }

        fun writeAndVerify(firmware: ByteArray) {
            val paddedSize = ((firmware.size + PAGE_SIZE - 1) / PAGE_SIZE) * PAGE_SIZE
            var offset = 0
            while (offset < paddedSize) {
                val page = ByteArray(PAGE_SIZE) { index ->
                    val sourceIndex = offset + index
                    if (sourceIndex < firmware.size) firmware[sourceIndex] else 0xff.toByte()
                }
                val address = FLASH_BASE + offset
                // Funprog HandleCommandBuffer 0x0B layout: FE,0B,address[4],data[64].
                // The common handler calls WriteBlock(..., length=64, erase=1).
                val command = byteArrayOf(0xfe.toByte(), 0x0b) + u32le(address) + page
                val result = transact(command)
                require(result.size == 1 && result[0].toInt() == 0) {
                    "Page write failed at 0x" + address.toString(16) +
                        " (status " + (result.firstOrNull()?.toInt() ?: "missing") + ")."
                }
                offset += PAGE_SIZE
            }

            val actual = ByteArray(firmware.size)
            val words = (firmware.size + 3) / 4
            var wordIndex = 0
            while (wordIndex < words) {
                val batchWords = minOf(32, words - wordIndex)
                val commands = ByteArray(batchWords * 6)
                for (i in 0 until batchWords) {
                    val address = FLASH_BASE + (wordIndex + i) * 4
                    val commandOffset = i * 6
                    commands[commandOffset] = 0xfe.toByte()
                    commands[commandOffset + 1] = 0x09
                    u32le(address).copyInto(commands, commandOffset + 2)
                }
                val response = transact(commands)
                require(response.size == batchWords * 5) {
                    "Flash readback returned " + response.size + " bytes; expected " + (batchWords * 5) + "."
                }
                for (i in 0 until batchWords) {
                    val responseOffset = i * 5
                    require(response[responseOffset].toInt() == 0) {
                        "Flash readback failed at word " + (wordIndex + i) + "."
                    }
                    for (b in 0 until 4) {
                        val destination = (wordIndex + i) * 4 + b
                        if (destination < actual.size) actual[destination] = response[responseOffset + 1 + b]
                    }
                }
                wordIndex += batchWords
            }
            require(actual.contentEquals(firmware)) {
                val mismatch = firmware.indices.firstOrNull { actual[it] != firmware[it] } ?: 0
                "Flash verification mismatch at offset 0x" + mismatch.toString(16) + "."
            }
        }

        private fun transact(commands: ByteArray): ByteArray {
            checkOpen()
            require(commands.size <= MAX_COMMAND_BYTES) { "Funprog request exceeds Nano buffer capacity." }
            val payloadLength = maxOf(MIN_PACKET_PAYLOAD, commands.size)
            val frame = ByteArray(payloadLength + 1)
            frame[0] = (payloadLength - MIN_PACKET_PAYLOAD).toByte()
            commands.copyInto(frame, 1)
            if (payloadLength > commands.size) {
                for (index in commands.size until payloadLength) frame[index + 1] = 0xff.toByte()
            }
            port.write(frame, IO_TIMEOUT_MS)
            val header = readExactly(1, IO_TIMEOUT_MS)[0].u()
            if (header == 0) return ByteArray(0)
            return readExactly(header, IO_TIMEOUT_MS)
        }

        private fun readExactly(length: Int, timeoutMs: Int): ByteArray {
            val result = ByteArray(length)
            var offset = 0
            val deadline = System.currentTimeMillis() + timeoutMs
            while (offset < length && System.currentTimeMillis() < deadline) {
                val chunk = ByteArray(length - offset)
                val remaining = (deadline - System.currentTimeMillis()).toInt().coerceAtLeast(1)
                val count = port.read(chunk, minOf(250, remaining))
                if (count > 0) {
                    chunk.copyInto(result, offset, 0, count)
                    offset += count
                }
            }
            if (offset != length) throw IOException("Timed out reading Funprog response (" + offset + "/" + length + " bytes).")
            return result
        }

        override fun close() {
            if (closed) return
            closed = true
            runCatching { port.close() }
            runCatching { connection.close() }
        }

        private fun checkOpen() { check(!closed) { "Nano Funprog session is closed." } }
    }

    companion object {
        private const val BAUD_INITIAL = 115200
        private const val STARTUP_TIMEOUT_MS = 5000L
        private const val IO_TIMEOUT_MS = 15000
        private const val MIN_PACKET_PAYLOAD = 8
        private const val MAX_COMMAND_BYTES = 263
        private const val FUNPROG_ATMEGA_TYPE = 6
        private const val CH32V003_FUNPROG_CHIP_TYPE = 0x3003
        private const val CH32V003_ID_MASK = 0xfff00f00L
        private const val CH32V003_ID_VALUE = 0x00300500L
        private const val FLASH_BASE = 0x08000000
        private const val FLASH_SIZE = 16 * 1024
        private const val PAGE_SIZE = 64
        private fun Byte.u(): Int = toInt() and 0xff
        private fun u32le(value: Int): ByteArray = byteArrayOf(
            (value and 0xff).toByte(),
            ((value ushr 8) and 0xff).toByte(),
            ((value ushr 16) and 0xff).toByte(),
            ((value ushr 24) and 0xff).toByte()
        )
    }
}
