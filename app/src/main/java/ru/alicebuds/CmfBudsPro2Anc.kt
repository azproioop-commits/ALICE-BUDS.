package ru.alicebuds

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale

/**
 * Experimental direct ANC control for CMF Buds Pro 2 (B172).
 * Uses the classic Bluetooth SPP channel documented by the MIT-licensed
 * openNothing project. Every requested change is checked by reading ANC back.
 */
object CmfBudsPro2Anc {
    private const val RFCOMM_CHANNEL = 15
    private const val READ_ANC = 0xC01E
    private const val SET_ANC = 0xF00F

    @SuppressLint("MissingPermission")
    fun setMode(modeName: String): String {
        val mode = when (modeName.lowercase(Locale.ROOT)) {
            "high", "максимальное", "высокое", "сильное" -> 0x01
            "mid", "среднее" -> 0x02
            "low", "низкое", "слабое" -> 0x03
            "adaptive", "адаптивное", "адаптивный" -> 0x04
            "off", "выключено", "выключить" -> 0x05
            "transparency", "прозрачность", "прозрачный" -> 0x07
            else -> throw IllegalArgumentException("Неизвестный режим шумоподавления")
        }
        val adapter = BluetoothAdapter.getDefaultAdapter()
            ?: throw IllegalStateException("На телефоне нет Bluetooth")
        if (!adapter.isEnabled) throw IllegalStateException("Включи Bluetooth")
        val candidates = adapter.bondedDevices.filter { device ->
            val name = (device.name ?: "").lowercase(Locale.ROOT)
            name.contains("cmf buds pro 2") || name.contains("cmf") && name.contains("pro 2") ||
                name.contains("espeon")
        }
        val device = when (candidates.size) {
            0 -> throw IllegalStateException("Сначала подключи CMF Buds Pro 2 в Bluetooth и Nothing X")
            1 -> candidates.first()
            else -> candidates.firstOrNull { it.name?.contains("CMF Buds Pro 2", true) == true }
                ?: throw IllegalStateException("Нашла несколько устройств CMF. Оставь подключёнными только свои наушники")
        }

        var socket: BluetoothSocket? = null
        try {
            adapter.cancelDiscovery()
            val create = BluetoothDevice::class.java.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
            socket = create.invoke(device, RFCOMM_CHANNEL) as BluetoothSocket
            socket.connect()
            val input = socket.inputStream
            val output = socket.outputStream

            sendRequest(output, SET_ANC, byteArrayOf(0x01, mode.toByte(), 0x00), 1)
            readExpected(input, 0x700F)
            Thread.sleep(1000)
            sendRequest(output, READ_ANC, byteArrayOf(0x03), 2)
            val report = readExpected(input, 0x401E)
            val groups = report.asList().chunked(3)
            val actual = groups.firstOrNull { it.size >= 2 && (it[0].toInt() and 0xFF) == 1 }
                ?.get(1)?.toInt()?.and(0xFF)
            if (actual != mode) throw IllegalStateException("Наушники не подтвердили переключение режима")
            return when (mode) {
                1 -> "Шумоподавление включено на высокий уровень"
                2 -> "Шумоподавление включено на средний уровень"
                3 -> "Шумоподавление включено на низкий уровень"
                4 -> "Включён адаптивный режим шумоподавления"
                5 -> "Шумоподавление выключено"
                else -> "Включён режим прозрачности"
            }
        } catch (e: SecurityException) {
            throw IllegalStateException("Разреши ALICE BUDS доступ к подключённым Bluetooth-устройствам")
        } finally {
            try { socket?.close() } catch (_: Exception) {}
        }
    }

    private fun sendRequest(output: OutputStream, command: Int, payload: ByteArray, seq: Int) {
        val frame = ByteArray(8 + payload.size)
        frame[0] = 0x55
        frame[1] = 0x60
        frame[2] = 0x01
        frame[3] = command.toByte()
        frame[4] = (command ushr 8).toByte()
        frame[5] = payload.size.toByte()
        frame[6] = (payload.size ushr 8).toByte()
        frame[7] = seq.toByte()
        payload.copyInto(frame, 8)
        val crc = crc16(frame)
        output.write(frame)
        output.write(crc and 0xFF)
        output.write((crc ushr 8) and 0xFF)
        output.flush()
    }

    private fun readExpected(input: InputStream, expectedCommand: Int): ByteArray {
        repeat(8) {
            val header = readExact(input, 8)
            if ((header[0].toInt() and 0xFF) != 0x55) throw IllegalStateException("Неверный ответ наушников")
            val control = (header[1].toInt() and 0xFF) or ((header[2].toInt() and 0xFF) shl 8)
            val command = (header[3].toInt() and 0xFF) or ((header[4].toInt() and 0xFF) shl 8)
            val length = (header[5].toInt() and 0xFF) or ((header[6].toInt() and 0xFF) shl 8)
            if (length > 4096) throw IllegalStateException("Слишком длинный ответ наушников")
            val payload = readExact(input, length)
            if ((control and 0x20) != 0) {
                val stored = readExact(input, 2)
                val expectedCrc = (stored[0].toInt() and 0xFF) or ((stored[1].toInt() and 0xFF) shl 8)
                if (crc16(payload) != expectedCrc) throw IllegalStateException("Ошибка проверки ответа наушников")
            }
            if (command == expectedCommand) return payload
        }
        throw IllegalStateException("Наушники не ответили на команду")
    }

    private fun readExact(input: InputStream, size: Int): ByteArray {
        val result = ByteArray(size)
        var offset = 0
        while (offset < size) {
            val count = input.read(result, offset, size - offset)
            if (count < 0) throw IllegalStateException("Соединение с наушниками прервано")
            offset += count
        }
        return result
    }

    private fun crc16(data: ByteArray): Int {
        var crc = 0xFFFF
        for (byte in data) {
            crc = crc xor (byte.toInt() and 0xFF)
            repeat(8) {
                crc = if ((crc and 1) != 0) (crc ushr 1) xor 0xA001 else crc ushr 1
            }
        }
        return crc and 0xFFFF
    }
}
