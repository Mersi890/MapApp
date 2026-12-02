package com.example.mymap

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Context
import java.util.UUID

class Hm10Manager(private val context: Context) {

    companion object {
        val SERVICE_UUID: UUID = UUID.fromString("0000ffe0-0000-1000-8000-00805f9b34fb")
        val CHAR_UUID: UUID = UUID.fromString("0000ffe1-0000-1000-8000-00805f9b34fb")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }

    private var gatt: BluetoothGatt? = null

    var onDataReceived: ((String) -> Unit)? = null
    var onStatusChanged: ((String) -> Unit)? = null

    private val callback = object : BluetoothGattCallback() {

        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    onStatusChanged?.invoke("Подключено, поиск сервисов...")
                    gatt.discoverServices()
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    onStatusChanged?.invoke("Отключено")
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            val ch = gatt.getService(SERVICE_UUID)?.getCharacteristic(CHAR_UUID)
            if (ch == null) {
                onStatusChanged?.invoke("Сервис FFE0 не найден")
                return
            }
            gatt.setCharacteristicNotification(ch, true)
            val desc = ch.getDescriptor(CCCD_UUID)
            desc?.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            desc?.let { gatt.writeDescriptor(it) }
            onStatusChanged?.invoke("Готово к обмену")
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, ch: BluetoothGattCharacteristic) {
            onDataReceived?.invoke(ch.value?.toString(Charsets.UTF_8) ?: "")
        }
    }

    @SuppressLint("MissingPermission")
    fun connect(device: BluetoothDevice) {
        gatt = device.connectGatt(context, false, callback)
    }

    @SuppressLint("MissingPermission")
    fun connectByMac(macAddress: String) {
        val adapter = BluetoothAdapter.getDefaultAdapter()
        if (adapter == null || !adapter.isEnabled) {
            onStatusChanged?.invoke("Bluetooth выключен")
            return
        }
        try {
            val device = adapter.getRemoteDevice(macAddress)
            gatt = device.connectGatt(context, false, callback)
            onStatusChanged?.invoke("Подключение к $macAddress...")
        } catch (e: IllegalArgumentException) {
            onStatusChanged?.invoke("Неверный MAC-адрес")
        }
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        gatt?.disconnect()
        gatt?.close()
        gatt = null
    }

    @SuppressLint("MissingPermission")
    fun send(text: String) {
        val ch = gatt?.getService(SERVICE_UUID)?.getCharacteristic(CHAR_UUID) ?: return
        ch.value = text.toByteArray(Charsets.UTF_8)
        gatt?.writeCharacteristic(ch)
    }
}