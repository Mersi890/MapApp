package com.example.mymap

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import org.json.JSONArray
import org.json.JSONObject
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var hm10: Hm10Manager
    private lateinit var gps: GpsTracker
    private lateinit var map: MapView
    private lateinit var tvStatus: TextView
    private lateinit var btnScan: Button
    private lateinit var btnSend: Button
    private lateinit var btnManual: Button
    private lateinit var btnSaveBeacon: Button

    private var userMarker: Marker? = null
    private val beaconMarkers = mutableListOf<Marker>()

    private var currentLat = 0.0
    private var currentLon = 0.0

    private val handler = Handler(Looper.getMainLooper())
    private var isScanning = false

    private val btAdapter: BluetoothAdapter? by lazy {
        (getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
    }

    private val beaconsFile by lazy { File(filesDir, "beacons.json") }
    private val prefs by lazy { getSharedPreferences("app_prefs", Context.MODE_PRIVATE) }

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device
            val name = device.name ?: "Без имени"
            val rssi = result.rssi

            if (name.contains("HM-10", true) || name.contains("BT05", true) || name.contains("CC41", true)) {
                tvStatus.text = "Найден: $name (Сигнал: $rssi dBm)"
                stopScan()
                hm10.connect(device)
            } else {
                tvStatus.text = "Поиск... $name ($rssi dBm)"
            }
        }

        override fun onScanFailed(errorCode: Int) {
            tvStatus.text = "Ошибка сканирования. Код: $errorCode"
            isScanning = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // НАСТРОЙКА КАРТЫ (РЕШЕНИЕ ПРОБЛЕМЫ 403)
        Configuration.getInstance().load(this, getSharedPreferences("osmdroid", MODE_PRIVATE))
        Configuration.getInstance().userAgentValue = "BeaconMapApp/1.0 (contact@example.com)"

        // СОЗДАНИЕ ИНТЕРФЕЙСА В КОДЕ
        val mainLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        tvStatus = TextView(this).apply {
            text = "Статус: ожидание..."
            textSize = 16f
            setPadding(24, 24, 24, 24)
            setTextColor(Color.BLACK)
        }
        mainLayout.addView(tvStatus)

        map = MapView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        mainLayout.addView(map)

        val buttonsLayout1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(16, 16, 16, 0)
        }

        btnScan = Button(this).apply {
            text = "Поиск"
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        buttonsLayout1.addView(btnScan)

        btnManual = Button(this).apply {
            text = "По MAC"
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        buttonsLayout1.addView(btnManual)

        btnSend = Button(this).apply {
            text = "PING"
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        buttonsLayout1.addView(btnSend)

        mainLayout.addView(buttonsLayout1)

        val buttonsLayout2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(16, 16, 16, 16)
        }

        btnSaveBeacon = Button(this).apply {
            text = "Записать координаты маяка"
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        buttonsLayout2.addView(btnSaveBeacon)
        mainLayout.addView(buttonsLayout2)

        setContentView(mainLayout)

        // НАСТРОЙКА ЛОГИКИ
        map.setTileSource(TileSourceFactory.WIKIMEDIA) // Используем стабильный источник
        map.setMultiTouchControls(true)
        map.controller.setZoom(16.0)

        hm10 = Hm10Manager(this)
        gps = GpsTracker(this)

        requestPermissionsIfNeeded()
        loadBeaconsFromFile()

        hm10.onStatusChanged = { status -> runOnUiThread { tvStatus.text = status } }
        hm10.onDataReceived = { msg -> runOnUiThread { tvStatus.text = "Ответ: $msg" } }

        gps.onLocation = { lat, lon ->
            currentLat = lat
            currentLon = lon
            val userPoint = GeoPoint(lat, lon)

            if (userMarker == null) {
                userMarker = Marker(map).apply {
                    position = userPoint
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    title = "Вы здесь"
                }
                map.overlays.add(userMarker)
                map.controller.setCenter(userPoint)
            } else {
                userMarker?.position = userPoint
            }
            map.invalidate()
        }

        btnScan.setOnClickListener {
            if (!isScanning) startScanWithTimeout() else { stopScan(); tvStatus.text = "Отменено" }
        }

        btnManual.setOnClickListener {
            showMacAddressDialog(prefs.getString("saved_mac", "") ?: "")
        }

        btnSend.setOnClickListener {
            hm10.send("PING\n")
            Toast.makeText(this, "Отправлено", Toast.LENGTH_SHORT).show()
        }

        btnSaveBeacon.setOnClickListener {
            if (currentLat != 0.0 && currentLon != 0.0) {
                saveCurrentBeacon(currentLat, currentLon)
            } else {
                Toast.makeText(this, "Ждем сигнал GPS...", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // СОХРАНЕНИЕ И ЗАГРУЗКА МАЯКОВ
    private fun saveCurrentBeacon(lat: Double, lon: Double) {
        val beaconsArray = if (beaconsFile.exists()) JSONArray(beaconsFile.readText()) else JSONArray()

        val newBeacon = JSONObject().apply {
            put("lat", lat)
            put("lon", lon)
            put("name", "Маяк ${beaconsArray.length() + 1}")
        }
        beaconsArray.put(newBeacon)
        beaconsFile.writeText(beaconsArray.toString())

        addBeaconToMap(lat, lon, newBeacon.getString("name"))
        Toast.makeText(this, "Координаты сохранены!", Toast.LENGTH_SHORT).show()
    }

    private fun loadBeaconsFromFile() {
        if (beaconsFile.exists()) {
            val beaconsArray = JSONArray(beaconsFile.readText())
            for (i in 0 until beaconsArray.length()) {
                val obj = beaconsArray.getJSONObject(i)
                addBeaconToMap(obj.getDouble("lat"), obj.getDouble("lon"), obj.getString("name"))
            }
        }
    }

    private fun addBeaconToMap(lat: Double, lon: Double, titleStr: String) {
        val beacon = Marker(map).apply {
            position = GeoPoint(lat, lon)
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            title = titleStr
        }
        beaconMarkers.add(beacon)
        map.overlays.add(beacon)
        map.invalidate()
    }

    // ДИАЛОГ ВВОДА MAC-АДРЕСА
    private fun showMacAddressDialog(lastMac: String) {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT
            hint = "00:11:22:33:44:55"
            setText(lastMac)
        }

        AlertDialog.Builder(this)
            .setTitle("Введите MAC-адрес HM-10")
            .setView(input)
            .setPositiveButton("Подключить") { _, _ ->
                val mac = input.text.toString().trim()
                if (mac.isNotEmpty()) {
                    prefs.edit().putString("saved_mac", mac).apply()
                    hm10.connectByMac(mac)
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    // СКАНИРОВАНИЕ
    @SuppressLint("MissingPermission")
    private fun startScanWithTimeout() {
        if (btAdapter?.isEnabled != true) {
            Toast.makeText(this, "Включите Bluetooth", Toast.LENGTH_SHORT).show()
            return
        }
        isScanning = true
        tvStatus.text = "Сканирование..."
        btnScan.text = "Стоп"

        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        btAdapter?.bluetoothLeScanner?.startScan(null, settings, scanCallback)

        handler.postDelayed({
            if (isScanning) {
                stopScan()
                tvStatus.text = "Не найдено"
            }
        }, 15000)
    }

    @SuppressLint("MissingPermission")
    private fun stopScan() {
        if (isScanning) {
            btAdapter?.bluetoothLeScanner?.stopScan(scanCallback)
            isScanning = false
            btnScan.text = "Поиск"
            handler.removeCallbacksAndMessages(null)
        }
    }

    // РАЗРЕШЕНИЯ И ЖИЗНЕННЫЙ ЦИКЛ
    private fun requestPermissionsIfNeeded() {
        val perms = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            perms.add(Manifest.permission.BLUETOOTH_SCAN)
            perms.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        val missing = perms.filter {
            ActivityCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), 1)
        } else {
            gps.start()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
            gps.start()
        }
    }

    override fun onResume() { super.onResume(); map.onResume() }
    override fun onPause() { super.onPause(); map.onPause(); stopScan() }
    override fun onDestroy() { super.onDestroy(); gps.stop(); hm10.disconnect(); stopScan() }
}
