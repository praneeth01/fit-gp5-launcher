package com.fitgp5.launcher

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

data class ObdState(
    val isConnected: Boolean = false,
    val isConnecting: Boolean = false,
    val deviceName: String = "Not Connected",
    val statusText: String = "Tap to connect ELM327",
    val rpm: Int = 0,
    val coolantTemp: Int = 0,
    val voltage: String = "-- V",
    val faultCodes: List<String> = emptyList()
)

object ObdManager {
    private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

    private val _state = MutableStateFlow(ObdState())
    val state = _state.asStateFlow()

    private var socket: BluetoothSocket? = null
    private var input: InputStream? = null
    private var output: OutputStream? = null
    private var pollJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    @SuppressLint("MissingPermission")
    fun getPairedDevices(): List<BluetoothDevice> {
        return try {
            val adapter = BluetoothAdapter.getDefaultAdapter() ?: return emptyList()
            adapter.bondedDevices?.toList()?.sortedBy { it.name ?: "" } ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    @SuppressLint("MissingPermission")
    fun connect(device: BluetoothDevice) {
        disconnect()
        _state.value = _state.value.copy(
            isConnecting = true,
            deviceName = device.name ?: "OBD-II",
            statusText = "Connecting to ${device.name ?: "OBD-II"}..."
        )

        pollJob = scope.launch {
            try {
                val btSocket = device.createRfcommSocketToServiceRecord(SPP_UUID)
                btSocket.connect()
                socket = btSocket
                input = btSocket.inputStream
                output = btSocket.outputStream

                // Initialize ELM327
                sendCommand("ATZ", 600)
                sendCommand("ATE0", 200)
                sendCommand("ATL0", 200)
                sendCommand("ATS0", 200)
                sendCommand("ATH0", 200)
                sendCommand("ATSP0", 300)

                _state.value = _state.value.copy(
                    isConnected = true,
                    isConnecting = false,
                    statusText = "Connected • Live Telemetry"
                )

                // Live polling loop
                while (isActive && socket?.isConnected == true) {
                    val rpmRaw = sendCommand("010C", 180)
                    val rpmVal = parseRpm(rpmRaw)

                    val tempRaw = sendCommand("0105", 180)
                    val tempVal = parseCoolantTemp(tempRaw)

                    val voltRaw = sendCommand("ATRV", 180)
                    val voltVal = parseVoltage(voltRaw)

                    _state.value = _state.value.copy(
                        rpm = rpmVal ?: _state.value.rpm,
                        coolantTemp = tempVal ?: _state.value.coolantTemp,
                        voltage = voltVal ?: _state.value.voltage
                    )
                    delay(350)
                }
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    isConnected = false,
                    isConnecting = false,
                    statusText = "Connection failed. Check ELM327 power."
                )
                closeSocket()
            }
        }
    }

    fun scanFaultCodes() {
        if (!_state.value.isConnected) return
        scope.launch {
            try {
                val raw = sendCommand("03", 500)
                val codes = parseDtcs(raw)
                _state.value = _state.value.copy(
                    faultCodes = codes,
                    statusText = if (codes.isEmpty()) "No Engine Fault Codes Found" else "${codes.size} Fault Code(s) Detected!"
                )
            } catch (_: Exception) {}
        }
    }

    fun disconnect() {
        pollJob?.cancel()
        pollJob = null
        closeSocket()
        _state.value = ObdState()
    }

    private fun closeSocket() {
        try { input?.close() } catch (_: Exception) {}
        try { output?.close() } catch (_: Exception) {}
        try { socket?.close() } catch (_: Exception) {}
        input = null
        output = null
        socket = null
    }

    private suspend fun sendCommand(cmd: String, waitMs: Long): String {
        val out = output ?: return ""
        val inp = input ?: return ""
        return try {
            out.write("$cmd\r".toByteArray())
            out.flush()
            delay(waitMs)
            val buffer = ByteArray(1024)
            val sb = StringBuilder()
            while (inp.available() > 0) {
                val read = inp.read(buffer)
                if (read > 0) sb.append(String(buffer, 0, read))
            }
            sb.toString().replace("\r", "").replace("\n", "").replace(">", "").trim()
        } catch (_: Exception) {
            ""
        }
    }

    private fun parseRpm(raw: String): Int? {
        val idx = raw.indexOf("410C")
        if (idx == -1 || raw.length < idx + 8) return null
        return try {
            val a = raw.substring(idx + 4, idx + 6).toInt(16)
            val b = raw.substring(idx + 6, idx + 8).toInt(16)
            ((a * 256) + b) / 4
        } catch (_: Exception) { null }
    }

    private fun parseCoolantTemp(raw: String): Int? {
        val idx = raw.indexOf("4105")
        if (idx == -1 || raw.length < idx + 6) return null
        return try {
            val a = raw.substring(idx + 4, idx + 6).toInt(16)
            a - 40
        } catch (_: Exception) { null }
    }

    private fun parseVoltage(raw: String): String? {
        val match = Regex("\\d+\\.\\d+V?").find(raw) ?: return null
        val v = match.value
        return if (v.endsWith("V")) v else "${v}V"
    }

    private fun parseDtcs(raw: String): List<String> {
        val idx = raw.indexOf("43")
        if (idx == -1) return emptyList()
        val hex = raw.substring(idx + 2).replace(" ", "")
        val codes = mutableListOf<String>()
        var i = 0
        while (i + 4 <= hex.length) {
            val chunk = hex.substring(i, i + 4)
            if (chunk != "0000") {
                val first = chunk[0].digitToIntOrNull(16) ?: 0
                val prefix = when (first shr 2) {
                    0 -> "P"
                    1 -> "C"
                    2 -> "B"
                    else -> "U"
                }
                val second = (first and 0x03).toString()
                codes.add("$prefix$second${chunk.substring(1)}")
            }
            i += 4
        }
        return codes.distinct()
    }
}
