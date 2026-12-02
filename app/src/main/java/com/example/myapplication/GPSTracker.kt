package com.example.mymap

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper

class GpsTracker(context: Context) {

    private val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private var listener: LocationListener? = null

    var onLocation: ((Double, Double) -> Unit)? = null

    @SuppressLint("MissingPermission")
    fun start() {
        listener = LocationListener { loc: Location ->
            onLocation?.invoke(loc.latitude, loc.longitude)
        }
        lm.requestLocationUpdates(
            LocationManager.GPS_PROVIDER, 2000L, 1f, listener!!, Looper.getMainLooper()
        )
    }

    fun stop() {
        listener?.let { lm.removeUpdates(it) }
        listener = null
    }
}