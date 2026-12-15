package com.ch32studio

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface

/**
 * WCH-LinkE transport for the CH32V003 family.
 *
 * Protocol reference and CH32V003 flash loader adapted from ch32-rs/wlink
 * commit 97575ad4d1550b576774a5198a645124a3d07eda (MIT OR Apache-2.0).
 *
 * Only RV mode 1a86:8010 and target CH32V003F4P6 are accepted. DAP/IAP mode,
 * unknown targets, protected flash, malformed replies, and unverified firmware
 * fail closed. No power-control or automatic unprotect operation is used.
 */
class WchLinkEProgrammer(private val usb: UsbProbeRepository) {
    data class TargetIdentity(
        val probeVersion: String,
        val probeVariant: Int,
        val chipId: Long,
        val partName: String,
        val serial: String?,
        val deviceId: Int
    )

    data class Outcome(
        val success: Boolean,
        val message: String,
        val target: TargetIdentity? = null
    )

    fun identify(device: UsbDevice): Outcome {
        return try {
            openSession(device).use { session ->
                val target = session.identifyTarget()
                session.command(0x0d, byteArrayOf(0xff.toByte()))
                Outcome(
                    true,
                    "WCH-LinkE connected. Probe firmware ${target.probeVersion}; " +
                        "target ${target.partName} (Chip ID 0x${target.chipId.toString(16).padStart(8, '0')}).",
                    target
                )
            }
        } catch (error: Exception) {
            Outcome(false, "Target identification failed: ${error.message}")
        }
    }

    /**
     * Writes a pre-verified raw BIN at 0x08000000, then reads it back byte-for-byte.
     * Caller must obtain explicit user confirmation before calling this method.
     */
    fun flash(
        device: UsbDevice,
        expectedTarget: TargetIdentity,
        firmware: ByteArray
    ): Outcome {
        if (firmware.isEmpty() || firmware.size > FLASH_SIZE) {
            return Outcome(false, "Firmware size must be between 1 byte and 16 KB.")
        }
        return try {
            openSession(device).use { session ->
                val current = session.identifyTarget()
                if (!isF4P6(current.chipId) || current.chipId != expectedTarget.chipId ||
                    current.serial != expectedTarget.serial || current.deviceId != expectedTarget.deviceId ||
                    current.probeVariant != expectedTarget.probeVariant) {
                    error("Connected probe/target changed after identification. Identify the target again.")
                }
                session.flashAndVerify(firmware)
                val reset = runCatching { session.command(0x0b, byteArrayOf(0x01)) }
                if (reset.isFailure) {
                    Outcome(
                        false,
                        "FLASH AND READBACK VERIFY PASSED, BUT MCU RESET FAILED. Power-cycle or reset the target manually: ${reset.exceptionOrNull()?.message}",
                        current
                    )
                } else {
                    Outcome(
                        true,
                        "FLASH SUCCESS. Readback matches all ${firmware.size} firmware bytes. MCU reset command sent.",
                        current
                    )
                }
            }
        } catch (error: Exception) {
            Outcome(false, "FLASH FAILED: ${error.message}")
        }
    }

    private fun openSession(device: UsbDevice): LinkSession {
        require(device.vendorId == VID_WCH && device.productId == PID_WCH_LINK_E_RV) {
            "Unsupported USB mode. WCH-LinkE must be in RISC-V mode (VID 1A86, PID 8010)."
        }
        require(usb.hasPermission(device)) { "Android USB permission has not been granted." }
        val connection = usb.openConnection(device) ?: error("Android could not open the WCH-LinkE connection.")
        try {
            require(device.interfaceCount > 0) { "WCH-LinkE has no USB interface." }
            val usbInterface = device.getInterface(0)
            require(
                usbInterface.interfaceClass == 0xff &&
                    usbInterface.interfaceSubclass == 0x80 &&
                    usbInterface.interfaceProtocol == 0x55
            ) { "Interface 0 does not match the WCH-LinkE RV programming interface descriptor." }
            val endpoints = (0 until usbInterface.endpointCount).map { usbInterface.getEndpoint(it) }
            val commandOut = endpoints.firstOrNull { it.address == EP_COMMAND_OUT }
                ?: error("WCH-LinkE command OUT endpoint 0x01 is missing.")
            val commandIn = endpoints.firstOrNull { it.address == EP_COMMAND_IN }
                ?: error("WCH-LinkE command IN endpoint 0x81 is missing.")
            val dataOut = endpoints.firstOrNull { it.address == EP_DATA_OUT }
                ?: error("WCH-LinkE data OUT endpoint 0x02 is missing.")
            val dataIn = endpoints.firstOrNull { it.address == EP_DATA_IN }
                ?: error("WCH-LinkE data IN endpoint 0x82 is missing.")
            require(listOf(commandOut, commandIn, dataOut, dataIn).all {
                it.type == UsbConstants.USB_ENDPOINT_XFER_BULK && it.maxPacketSize >= DATA_PACKET_SIZE
            }) { "WCH-LinkE programming endpoints must be bulk endpoints with 64-byte packets." }
            if (!connection.claimInterface(usbInterface, true)) {
                error("Could not claim WCH-LinkE interface 0.")
            }
            return LinkSession(device, connection, usbInterface, commandOut, commandIn, dataOut, dataIn)
        } catch (error: Exception) {
            connection.close()
            throw error
        }
    }

    private inner class LinkSession(
        private val device: UsbDevice,
        private val connection: UsbDeviceConnection,
        private val usbInterface: UsbInterface,
        private val commandOut: UsbEndpoint,
        private val commandIn: UsbEndpoint,
        private val dataOut: UsbEndpoint,
        private val dataIn: UsbEndpoint
    ) : AutoCloseable {
        fun identifyTarget(): TargetIdentity {
            val info = command(0x0d, byteArrayOf(0x01))
            require(info.size == 4) { "Probe firmware reply does not include a verifiable WCH-Link variant." }
            val major = info[0].u()
            val minor = info[1].u()
            val variant = info[2].u()
            require(variant == 2 || variant == 0x12) {
                "Probe is not identified as WCH-LinkE (variant 0x${variant.toString(16)})."
            }

            // WCH-Link speed: family 0x09 (CH32V003), high speed 0x01.
            val speed = command(0x0c, byteArrayOf(0x09, 0x01))
            require(speed.size == 1 && speed[0].u() == 1) { "WCH-LinkE rejected CH32V003 debug speed." }

            val attached = command(0x0d, byteArrayOf(0x02))
            require(attached.size == 5) { "Invalid target identification response (expected 5 bytes)." }
            val family = attached[0].u()
            val chipId = ((attached[1].u().toLong() shl 24) or
                (attached[2].u().toLong() shl 16) or
                (attached[3].u().toLong() shl 8) or attached[4].u().toLong())
            require(family == 0x09 && isF4P6(chipId)) {
                "Wrong target. Expected CH32V003F4P6 (family 0x09, Chip ID mask 0x00300500), got family 0x${family.toString(16)} ID 0x${chipId.toString(16).padStart(8, '0')}."
            }
            val serial = runCatching { device.serialNumber }.getOrNull()
            return TargetIdentity("$major.$minor", variant, chipId, "CH32V003F4P6", serial, device.deviceId)
        }

        fun flashAndVerify(firmware: ByteArray) {
            // Read-only protection checks. Never auto-unprotect: WCH unprotect
            // commands can mass-erase option/user data, so protected parts abort.
            val readProtect = command(0x06, byteArrayOf(0x01))
            require(readProtect.size == 1 && readProtect[0].u() == 0x02) {
                when (readProtect.firstOrNull()?.u()) {
                    0x01 -> "Target code flash is read-protected. No changes made."
                    else -> "Could not confirm that target flash is unprotected. No changes made."
                }
            }
            val writeProtect = command(0x06, byteArrayOf(0x04))
            require(writeProtect.size == 1 && writeProtect[0].u() == 0x00) {
                if (writeProtect.firstOrNull()?.u() == 0x11) {
                    "Target flash is write-protected. No changes made."
                } else {
                    "Could not confirm write-protection status. No changes made."
                }
            }

            val paddedLength = ((firmware.size + 3) / 4) * 4
            command(0x01, u32be(FLASH_BASE) + u32be(firmware.size))
            command(0x02, byteArrayOf(0x05)) // WriteFlashOP
            writeData(flashLoader, DATA_PACKET_SIZE)
            val loaderReady = command(0x02, byteArrayOf(0x07))
            require(loaderReady.size == 1 && loaderReady[0].u() == 0x07) {
                "WCH-LinkE did not acknowledge flash-loader setup."
            }
            command(0x02, byteArrayOf(0x02)) // WriteFlash

            // CH32V003 fast-program packets: 1024-byte groups, 64-byte USB packets.
            for (offset in firmware.indices step WRITE_PACK_SIZE) {
                val end = minOf(offset + WRITE_PACK_SIZE, firmware.size)
                writeData(firmware.copyOfRange(offset, end), DATA_PACKET_SIZE)
                val ack = readDataExact(4)
                require(ack[3].u() == 0x04) {
                    "WCH-LinkE flash-loader rejected block at offset 0x${offset.toString(16)}: ${ack.joinToString("") { "%02x".format(it.u()) }}."
                }
            }
            command(0x02, byteArrayOf(0x08)) // End

            command(0x03, u32be(FLASH_BASE) + u32be(paddedLength))
            command(0x02, byteArrayOf(0x0c)) // ReadMemory
            val readback = readDataExact(paddedLength)
            // WCH-Link returns words in big-endian byte order; restore target order.
            for (i in readback.indices step 4) {
                val first = readback[i]
                readback[i] = readback[i + 3]
                readback[i + 3] = first
                val second = readback[i + 1]
                readback[i + 1] = readback[i + 2]
                readback[i + 2] = second
            }
            val verifiedBytes = readback.copyOf(firmware.size)
            require(verifiedBytes.contentEquals(firmware)) {
                val mismatch = firmware.indices.firstOrNull { readback[it] != firmware[it] } ?: 0
                "Flash readback mismatch at offset 0x${mismatch.toString(16)}. Do not reset or disconnect; inspect the target."
            }
        }

        fun command(commandId: Int, payload: ByteArray): ByteArray {
            require(payload.size <= 60) { "WCH command payload too large." }
            val request = byteArrayOf(0x81.toByte(), commandId.toByte(), payload.size.toByte()) + payload
            val sent = connection.bulkTransfer(commandOut, request, request.size, USB_TIMEOUT_MS)
            require(sent == request.size) {
                "WCH-LinkE command 0x${commandId.toString(16)} send failed ($sent/${request.size})."
            }
            val response = ByteArray(64)
            val received = connection.bulkTransfer(commandIn, response, response.size, USB_TIMEOUT_MS)
            require(received >= 3) {
                "WCH-LinkE command 0x${commandId.toString(16)} timed out or returned no response ($received)."
            }
            require(response[0].u() == 0x82 && response[1].u() == commandId) {
                "Unexpected WCH-LinkE response to command 0x${commandId.toString(16)}: " +
                    response.copyOf(received).joinToString(" ") { "%02x".format(it.u()) }
            }
            val responseLength = response[2].u()
            require(responseLength == received - 3) {
                "Malformed WCH-LinkE response length for command 0x${commandId.toString(16)}."
            }
            return response.copyOfRange(3, received)
        }

        private fun writeData(data: ByteArray, packetSize: Int) {
            for (offset in data.indices step packetSize) {
                val length = minOf(packetSize, data.size - offset)
                val packet = ByteArray(packetSize) { 0xff.toByte() }
                System.arraycopy(data, offset, packet, 0, length)
                val sent = connection.bulkTransfer(dataOut, packet, packet.size, USB_TIMEOUT_MS)
                require(sent == packet.size) { "WCH-LinkE data packet write failed ($sent/${packet.size})." }
            }
        }

        private fun readDataExact(length: Int): ByteArray {
            require(length > 0) { "WCH-LinkE data read length must be positive." }
            val result = ByteArray(length)
            var bytesRead = 0
            // Match wlink/libusb semantics: always request a complete 64-byte
            // endpoint packet, accumulate actual bytes, then truncate to the
            // requested logical length. This preserves short final USB packets
            // and 4-byte acknowledgements without issuing undersized IN reads.
            while (bytesRead < length) {
                val packet = ByteArray(DATA_PACKET_SIZE)
                val received = connection.bulkTransfer(dataIn, packet, packet.size, USB_TIMEOUT_MS)
                require(received > 0) { "WCH-LinkE data read timed out at $bytesRead/$length bytes." }
                require(received <= DATA_PACKET_SIZE) { "WCH-LinkE returned an oversized data packet." }
                val copyLength = minOf(received, length - bytesRead)
                System.arraycopy(packet, 0, result, bytesRead, copyLength)
                bytesRead += received
            }
            return result
        }

        override fun close() {
            runCatching { connection.releaseInterface(usbInterface) }
            connection.close()
        }
    }

    private fun isF4P6(chipId: Long): Boolean = (chipId and 0xffffff0fL) == 0x00300500L

    private fun u32be(value: Int): ByteArray = byteArrayOf(
        (value ushr 24).toByte(), (value ushr 16).toByte(),
        (value ushr 8).toByte(), value.toByte()
    )

    private fun Byte.u(): Int = toInt() and 0xff

    private fun decodeHex(value: String): ByteArray {
        require(value.length % 2 == 0)
        return ByteArray(value.length / 2) { index ->
            value.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
    }

    private val flashLoader: ByteArray by lazy {
        decodeHex(FLASH_LOADER_HEX).also {
            check(it.size == 498) { "Pinned CH32V003 flash loader is truncated or malformed." }
        }
    }

    companion object {
        private const val VID_WCH = 0x1a86
        private const val PID_WCH_LINK_E_RV = 0x8010
        private const val EP_COMMAND_OUT = 0x01
        private const val EP_COMMAND_IN = 0x81
        private const val EP_DATA_OUT = 0x02
        private const val EP_DATA_IN = 0x82
        private const val USB_TIMEOUT_MS = 5000
        private const val FLASH_BASE = 0x08000000
        private const val FLASH_SIZE = 16 * 1024
        private const val DATA_PACKET_SIZE = 64
        private const val WRITE_PACK_SIZE = 1024
        private const val FLASH_LOADER_HEX =
            "111122cc26ca02c89377150099cfb7066745b7270240938636123797efcdd4c31307b79ad8c3d4d3d8d3937725009dc7b7270240984bad66373300401367470098cb984b9386a6aa1367070498cbd847058b63160710984b6d9b98cb93774500a9cb9307f60399832ec02d6381763ec4b7320040b72702401303a3aafd16984bb70302003367770098cb0247d8cb984b1367070498cbd847058b69e7984b758f98cb0247130707043ac022477d173ac479f793778500f1cf9307f6032ec09983372702403ec41c4bc1662d63d58f1ccb3707002013070720b7270240b7030800b73200401303a3aa944bb3e6760094cbd447858af5fe8246ba843704040036c2c14636c692468440110784c2944bc18e94cbd447858ab1ea9246ba84910636c2b246fd1636c6f9fe8246d4cb944b93e6060494cbd447858a85eed447c18a85ced847b706f3fffd1613670701d8c7984b2145758f98cb6244d244710102902320d300f5b523a062003db723a0620055b723a06200c1b782469386060436c0a246fd1636c4b5f2984bb706f3fffd16758f98cb418919e101457dbf2ec00d0602c40982b707002032c693870720944313874700a24702468a07b2979c436399f602a24782468a07b6979443c247b6973ec8a24785073ec42246b246ba87e368d6fcb707002003a70761c247e306f7fa41459db7"
    }
}
