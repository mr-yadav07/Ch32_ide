package com.ch32studio

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface

/**
 * WCH-LinkE transport for CH32V003 SDI and CH32V20X RVSWD flash targets.
 *
 * Protocol reference and CH32V003 flash loader adapted from ch32-rs/wlink
 * commit 97575ad4d1550b576774a5198a645124a3d07eda (MIT OR Apache-2.0).
 *
 * Only RV mode 1a86:8010 and explicitly selected target profiles are accepted.
 * DAP/IAP mode, unknown targets, protected flash, malformed replies, and
 * unverified firmware fail closed. No power-control or automatic unprotect operation is used.
 */
/** Match the documented CH32V203K8T6 silicon ID pattern (0x203205x0). */
internal fun isCh32V203K8T6ChipId(chipId: Long): Boolean =
    (chipId and 0xFFFFFF0FL) == 0x20320500L

class WchLinkEProgrammer(private val usb: UsbProbeRepository) {
    private var activeDebugSession: LinkSession? = null
    private var activeDebugDeviceId: Int? = null

    @Synchronized
    fun disconnectDebugger() {
        val session = activeDebugSession
        activeDebugSession = null
        activeDebugDeviceId = null
        runCatching { session?.close() }
    }

    data class TargetIdentity(
        val probeVersion: String,
        val probeVariant: Int,
        val chipId: Long,
        val partName: String,
        val serial: String?,
        val deviceId: Int,
        val targetId: String = McuTargetProfiles.CH32V003F4P6,
        val chipFamily: Int = 0x09
    )

    data class Outcome(
        val success: Boolean,
        val message: String,
        val target: TargetIdentity? = null
    )

    @Synchronized
    fun identify(device: UsbDevice, targetId: String = McuTargetProfiles.CH32V003F4P6): Outcome {
        disconnectDebugger()
        return try {
            openSession(device).use { session ->
                val target = session.identifyTarget(targetId)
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
    @Synchronized
    fun flash(
        device: UsbDevice,
        expectedTarget: TargetIdentity,
        firmware: ByteArray
    ): Outcome {
        disconnectDebugger()
        val flashLimit = flashLimit(expectedTarget.targetId)
            ?: return Outcome(false, "No WCH-LinkE flash profile exists for ${expectedTarget.targetId}.")
        if (firmware.isEmpty() || firmware.size > flashLimit) {
            return Outcome(false, "Firmware size must be between 1 byte and $flashLimit bytes for ${expectedTarget.targetId}.")
        }
        return try {
            openSession(device).use { session ->
                val current = session.identifyTarget(expectedTarget.targetId)
                if (current.targetId != expectedTarget.targetId || current.chipId != expectedTarget.chipId ||
                    current.serial != expectedTarget.serial || current.deviceId != expectedTarget.deviceId ||
                    current.probeVariant != expectedTarget.probeVariant) {
                    error("Connected probe/target changed after identification. Identify the target again.")
                }
                session.flashAndVerify(firmware, expectedTarget.targetId)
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


    data class DebugRegister(val name: String, val value: Long)

    data class DebugSnapshot(
        val halted: Boolean,
        val pc: Long,
        val dcsr: Long,
        val registers: List<DebugRegister>,
        val csrs: List<DebugRegister>,
        val memoryAddress: Long? = null,
        val memoryValue: Long? = null
    )

    data class DebugOutcome(
        val success: Boolean,
        val message: String,
        val snapshot: DebugSnapshot? = null
    )

    /**
     * Uses WCH-LinkE's RV-mode DMI channel over USB; the probe talks to the
     * CH32V003 through its single-wire PD1/SWIO pin. No UART wires are used.
     */
    fun debugInspect(device: UsbDevice): DebugOutcome = runDebug(device) { session ->
        session.ensureHalted()
        session.snapshot()
    }

    fun debugHalt(device: UsbDevice): DebugOutcome = runDebug(device) { session ->
        session.ensureHalted()
        session.snapshot()
    }

    fun debugResume(device: UsbDevice): DebugOutcome = runDebug(device) { session ->
        session.resumeCore()
        session.snapshot()
    }

    fun debugStep(device: UsbDevice): DebugOutcome = runDebug(device) { session ->
        session.singleStep()
        session.snapshot()
    }

    fun debugReadMemory(device: UsbDevice, address: Long): DebugOutcome {
        if (address !in 0L..0xffffffffL || address % 4L != 0L) {
            return DebugOutcome(false, "Memory address must be a 4-byte-aligned 32-bit address.")
        }
        return runDebug(device) { session ->
            session.ensureHalted()
            val snapshot = session.snapshot()
            val value = session.readMemory32(address.toInt()).toLong() and 0xffffffffL
            snapshot.copy(memoryAddress = address, memoryValue = value)
        }
    }

    @Synchronized
    private fun runDebug(
        device: UsbDevice,
        operation: (LinkSession) -> DebugSnapshot
    ): DebugOutcome = try {
        if (activeDebugSession == null || activeDebugDeviceId != device.deviceId) {
            disconnectDebugger()
            val opened = openSession(device)
            try {
                val target = opened.identifyTarget(McuTargetProfiles.CH32V003F4P6)
                require(isV003F4P6(target.chipId)) { "Debugger currently supports only CH32V003F4P6." }
                activeDebugSession = opened
                activeDebugDeviceId = device.deviceId
            } catch (error: Exception) {
                opened.close()
                throw error
            }
        }
        val session = requireNotNull(activeDebugSession)
        val snapshot = operation(session)
        DebugOutcome(true, if (snapshot.halted) "PD1 debugger connected • CPU halted" else "PD1 debugger connected • CPU running", snapshot)
    } catch (error: Exception) {
        disconnectDebugger()
        DebugOutcome(false, "PD1 debugger error: ${error.message ?: error.javaClass.simpleName}")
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
        fun identifyTarget(targetId: String): TargetIdentity {
            val info = command(0x0d, byteArrayOf(0x01))
            require(info.size == 4) { "Probe firmware reply does not include a verifiable WCH-Link variant." }
            val major = info[0].u()
            val minor = info[1].u()
            val variant = info[2].u()
            require(variant == 2 || variant == 0x12) {
                "Probe is not identified as WCH-LinkE (variant 0x${variant.toString(16)})."
            }

            val expectedFamily = when (targetId) {
                McuTargetProfiles.CH32V003F4P6 -> 0x09
                McuTargetProfiles.CH32V203K8T6 -> 0x05
                else -> error("No WCH-LinkE identity profile exists for $targetId.")
            }
            val speed = command(0x0c, byteArrayOf(expectedFamily.toByte(), 0x01))
            require(speed.size == 1 && speed[0].u() == 1) { "WCH-LinkE rejected $targetId debug speed." }

            val attached = command(0x0d, byteArrayOf(0x02))
            require(attached.size == 5) { "Invalid target identification response (expected 5 bytes)." }
            val family = attached[0].u()
            val chipId = ((attached[1].u().toLong() shl 24) or
                (attached[2].u().toLong() shl 16) or
                (attached[3].u().toLong() shl 8) or attached[4].u().toLong())
            val matches = when (targetId) {
                McuTargetProfiles.CH32V003F4P6 -> family == 0x09 && isV003F4P6(chipId)
                McuTargetProfiles.CH32V203K8T6 -> family == 0x05 && isV203K8T6(chipId)
                else -> false
            }
            require(matches) {
                "Wrong target. Expected $targetId (family 0x${expectedFamily.toString(16)}), got family 0x${family.toString(16)} ID 0x${chipId.toString(16).padStart(8, '0')}."
            }
            val serial = runCatching { device.serialNumber }.getOrNull()
            return TargetIdentity("$major.$minor", variant, chipId, targetId, serial, device.deviceId, targetId, expectedFamily)
        }


        private fun dmiTransaction(address: Int, value: Long = 0L, operation: Int): Pair<Long, Int> {
            require(address in 0..0x7f && operation in 0..2)
            val payload = byteArrayOf(address.toByte()) +
                u32be(value.toInt()) + byteArrayOf(operation.toByte())
            val response = command(0x08, payload)
            require(response.size == 6) { "Malformed DMI response (expected 6 bytes)." }
            val returnedAddress = response[0].u()
            val returnedValue = ((response[1].u().toLong() shl 24) or
                (response[2].u().toLong() shl 16) or
                (response[3].u().toLong() shl 8) or response[4].u().toLong())
            val status = response[5].u()
            if (status == 0x02) error("DMI operation failed at register 0x${address.toString(16)}.")
            return returnedValue to status
        }

        private fun dmiRead(address: Int): Long {
            repeat(101) {
                val (value, status) = dmiTransaction(address, operation = 1)
                if (status == 0) return value
                if (status != 3) error("DMI read failed at register 0x${address.toString(16)} (status $status).")
                Thread.sleep(10)
            }
            error("DMI read timed out at register 0x${address.toString(16)}.")
        }

        private fun dmiWrite(address: Int, value: Long) {
            // The WCH host protocol returns the prior DMI operation status for
            // writes; upstream wlink intentionally does not treat BUSY as a
            // completed write failure. Abstractcs is checked after commands.
            val (_, status) = dmiTransaction(address, value, 2)
            require(status != 2) { "DMI write failed at register 0x${address.toString(16)}." }
        }

        private fun clearAbstractError() {
            dmiWrite(DM_ABSTRACTCS, 0x700)
        }

        private fun checkAbstractCommand() {
            repeat(100) {
                val status = dmiRead(DM_ABSTRACTCS)
                if ((status and (1L shl 12)) == 0L) {
                    val error = ((status ushr 8) and 7L).toInt()
                    if (error != 0) {
                        dmiWrite(DM_ABSTRACTCS, 0x700)
                        error("RISC-V abstract command failed (cmderr=$error).")
                    }
                    return
                }
                Thread.sleep(2)
            }
            error("RISC-V abstract command timed out.")
        }

        private fun readRegister(regno: Int): Long {
            clearAbstractError()
            dmiWrite(DM_DATA0, 0)
            dmiWrite(DM_COMMAND, 0x00220000L or (regno.toLong() and 0xffff))
            checkAbstractCommand()
            return dmiRead(DM_DATA0)
        }

        private fun writeRegister(regno: Int, value: Long) {
            clearAbstractError()
            dmiWrite(DM_DATA0, value)
            dmiWrite(DM_COMMAND, 0x00230000L or (regno.toLong() and 0xffff))
            checkAbstractCommand()
        }

        fun ensureHalted() {
            dmiWrite(DM_CONTROL, 0x80000001L)
            repeat(100) {
                val status = dmiRead(DM_STATUS)
                if ((status and (1L shl 9)) != 0L && (status and (1L shl 8)) != 0L) {
                    dmiWrite(DM_CONTROL, 0x00000001L)
                    return
                }
                Thread.sleep(10)
            }
            error("CH32V003 did not enter debug halt. Check PD1/SWIO, GND and target power.")
        }

        private fun issueResumeRequest() {
            // Match the QingKe/WCH-Link resume sequence used by upstream wlink.
            dmiWrite(DM_CONTROL, 0x80000001L)
            dmiWrite(DM_CONTROL, 0x80000001L)
            dmiWrite(DM_CONTROL, 0x00000001L)
            dmiWrite(DM_CONTROL, 0x40000001L)
        }

        fun resumeCore() {
            val dcsr = readRegister(CSR_DCSR)
            writeRegister(CSR_DCSR, dcsr and (1L shl 2).inv())
            dmiWrite(DM_CONTROL, 0x20000001L) // acknowledge havereset
            val current = dmiRead(DM_STATUS)
            if ((current and (1L shl 11)) != 0L && (current and (1L shl 10)) != 0L) return
            issueResumeRequest()
            repeat(100) {
                val status = dmiRead(DM_STATUS)
                if ((status and (1L shl 11)) != 0L && (status and (1L shl 10)) != 0L) return
                Thread.sleep(5)
            }
            error("CH32V003 did not acknowledge resume.")
        }

        fun singleStep() {
            ensureHalted()
            val dcsr = readRegister(CSR_DCSR)
            writeRegister(CSR_DCSR, dcsr or (1L shl 2))
            dmiWrite(DM_CONTROL, 0x20000001L)
            issueResumeRequest()
            repeat(100) {
                val status = dmiRead(DM_STATUS)
                if ((status and (1L shl 9)) != 0L && (status and (1L shl 8)) != 0L) {
                    dmiWrite(DM_CONTROL, 0x00000001L)
                    return
                }
                Thread.sleep(2)
            }
            error("Single-step did not return the CPU to debug halt.")
        }

        fun snapshot(): DebugSnapshot {
            val status = dmiRead(DM_STATUS)
            val halted = (status and (1L shl 9)) != 0L && (status and (1L shl 8)) != 0L
            if (!halted) return DebugSnapshot(false, 0L, 0L, emptyList(), emptyList())
            val pc = readRegister(CSR_DPC)
            val dcsr = readRegister(CSR_DCSR)
            val names = listOf("zero", "ra", "sp", "gp", "tp", "t0", "t1", "t2",
                "s0/fp", "s1", "a0", "a1", "a2", "a3", "a4", "a5")
            val registers = names.mapIndexed { index, name ->
                DebugRegister("x$index ($name)", readRegister(0x1000 + index))
            }
            val csrs = listOf(
                "mstatus" to 0x300, "mtvec" to 0x305, "mscratch" to 0x340,
                "mepc" to 0x341, "mcause" to 0x342, "mtval" to 0x343,
                "dpc" to CSR_DPC, "dcsr" to CSR_DCSR
            ).map { (name, regno) -> DebugRegister(name, readRegister(regno)) }
            return DebugSnapshot(halted, pc, dcsr, registers, csrs)
        }

        fun readMemory32(address: Int): Long {
            ensureHalted()
            dmiWrite(DM_PROGBUF0, 0x0002a303L) // lw x6,0(x5)
            dmiWrite(DM_PROGBUF1, 0x00100073L) // ebreak
            dmiWrite(DM_DATA0, address.toLong() and 0xffffffffL)
            clearAbstractError()
            dmiWrite(DM_COMMAND, 0x00271005L) // x5 <- data0; execute progbuf
            checkAbstractCommand()
            clearAbstractError()
            dmiWrite(DM_COMMAND, 0x00221006L) // data0 <- x6
            checkAbstractCommand()
            return dmiRead(DM_DATA0)
        }

        fun flashAndVerify(firmware: ByteArray, targetId: String) {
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

            val isV20X = targetId == McuTargetProfiles.CH32V203K8T6
            val packetSize = if (isV20X) V20X_DATA_PACKET_SIZE else DATA_PACKET_SIZE
            val writePackSize = if (isV20X) V20X_WRITE_PACK_SIZE else WRITE_PACK_SIZE
            val loader = if (isV20X) v20xFlashLoader else flashLoader
            val paddedLength = ((firmware.size + 3) / 4) * 4
            command(0x01, u32be(FLASH_BASE) + u32be(firmware.size))
            command(0x02, byteArrayOf(0x05)) // WriteFlashOP
            writeData(loader, packetSize)
            val loaderReady = command(0x02, byteArrayOf(0x07))
            require(loaderReady.size == 1 && loaderReady[0].u() == 0x07) {
                "WCH-LinkE did not acknowledge flash-loader setup."
            }
            command(0x02, byteArrayOf(0x02)) // WriteFlash

            // Family-specific WCH-Link write groups: V003 1024/64; V20X 4096/256.
            for (offset in firmware.indices step writePackSize) {
                val end = minOf(offset + writePackSize, firmware.size)
                writeData(firmware.copyOfRange(offset, end), packetSize)
                val ack = readDataExact(4, packetSize)
                require(ack[3].u() == 0x04) {
                    "WCH-LinkE flash-loader rejected block at offset 0x${offset.toString(16)}: ${ack.joinToString("") { "%02x".format(it.u()) }}."
                }
            }
            command(0x02, byteArrayOf(0x08)) // End

            command(0x03, u32be(FLASH_BASE) + u32be(paddedLength))
            command(0x02, byteArrayOf(0x0c)) // ReadMemory
            val readback = readDataExact(paddedLength, packetSize)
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

        private fun readDataExact(length: Int, packetSize: Int = DATA_PACKET_SIZE): ByteArray {
            require(length > 0) { "WCH-LinkE data read length must be positive." }
            val result = ByteArray(length)
            var bytesRead = 0
            // Match wlink/libusb semantics: request a complete family-sized data
            // transfer, accumulate actual bytes, then truncate to the
            // requested logical length. This preserves short final USB packets
            // and 4-byte acknowledgements without issuing undersized IN reads.
            while (bytesRead < length) {
                val packet = ByteArray(packetSize)
                val received = connection.bulkTransfer(dataIn, packet, packet.size, USB_TIMEOUT_MS)
                require(received > 0) { "WCH-LinkE data read timed out at $bytesRead/$length bytes." }
                require(received <= packetSize) { "WCH-LinkE returned an oversized data packet." }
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

    private fun isV003F4P6(chipId: Long): Boolean = (chipId and 0xffffff0fL) == 0x00300500L

    private fun isV203K8T6(chipId: Long): Boolean = isCh32V203K8T6ChipId(chipId)

    private fun flashLimit(targetId: String): Int? = when (targetId) {
        McuTargetProfiles.CH32V003F4P6 -> 16 * 1024
        McuTargetProfiles.CH32V203K8T6 -> 64 * 1024
        else -> null
    }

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

    private val v20xFlashLoader: ByteArray by lazy {
        decodeHex(V20X_FLASH_LOADER_HEX).also {
            check(it.size == 446) { "Pinned CH32V20X flash loader is truncated or malformed." }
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
        private const val DM_DATA0 = 0x04
        private const val DM_CONTROL = 0x10
        private const val DM_STATUS = 0x11
        private const val DM_ABSTRACTCS = 0x16
        private const val DM_COMMAND = 0x17
        private const val DM_PROGBUF0 = 0x20
        private const val DM_PROGBUF1 = 0x21
        private const val CSR_DCSR = 0x7b0
        private const val CSR_DPC = 0x7b1
        private const val FLASH_BASE = 0x08000000
        private const val DATA_PACKET_SIZE = 64
        private const val V20X_DATA_PACKET_SIZE = 256
        private const val WRITE_PACK_SIZE = 1024
        private const val V20X_WRITE_PACK_SIZE = 4096
        private const val V20X_FLASH_LOADER_HEX =
            "011102ce9377150099cfb7066745b7270240938636123797efcdd4c31307b79ad8c3d4d3d8d39377250095c7b7270240984bad66373800401367470098cb984b9386a6aa1367070498cbd847058b61eb984b6d9b98cb93774500a9cb9307f60fa1832ec62d6881763ecab7080200b7270240373300401308a8aafd16984b3367170198cb3247d8cb984b1367070498cbd847058b41eb984b758f98cb3247130707103ac652477d173aca69fb93778500d5cb9307f60f2ec6a1833eca372702401c4bc1664168d58f1ccbb7160020b72702409308000437032000984b3367070198cbd847058b75ff32473ac846cc62470def984b3367670098cbd847058b75ffd847418b39c3d847c176fd1613670701d8c7984b2145758f98cb056102902320d80025b723200301a5b74247138e4600944214c3424711073ac862477d173accd847098b75fff2865db73247130707103ac652477d173aca49f3984bc176fd16758f98cb418919e1014545bf2ec60d0602ca098232ccb7170020984313864700d247b2468a07b6979c436318f702d24732478a07ba979843f247ba973eced24785073ecad2466247b287e3e8e6fcb7270020984bf247e309f7fa4145b9bf"
        private const val FLASH_LOADER_HEX =
            "111122cc26ca02c89377150099cfb7066745b7270240938636123797efcdd4c31307b79ad8c3d4d3d8d3937725009dc7b7270240984bad66373300401367470098cb984b9386a6aa1367070498cbd847058b63160710984b6d9b98cb93774500a9cb9307f60399832ec02d6381763ec4b7320040b72702401303a3aafd16984bb70302003367770098cb0247d8cb984b1367070498cbd847058b69e7984b758f98cb0247130707043ac022477d173ac479f793778500f1cf9307f6032ec09983372702403ec41c4bc1662d63d58f1ccb3707002013070720b7270240b7030800b73200401303a3aa944bb3e6760094cbd447858af5fe8246ba843704040036c2c14636c692468440110784c2944bc18e94cbd447858ab1ea9246ba84910636c2b246fd1636c6f9fe8246d4cb944b93e6060494cbd447858a85eed447c18a85ced847b706f3fffd1613670701d8c7984b2145758f98cb6244d244710102902320d300f5b523a062003db723a0620055b723a06200c1b782469386060436c0a246fd1636c4b5f2984bb706f3fffd16758f98cb418919e101457dbf2ec00d0602c40982b707002032c693870720944313874700a24702468a07b2979c436399f602a24782468a07b6979443c247b6973ec8a24785073ec42246b246ba87e368d6fcb707002003a70761c247e306f7fa41459db7"
    }
}
