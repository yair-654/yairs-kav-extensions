package yair.myjourneys

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper

/**
 * The places Kav has the phone find while it takes the rider along a trip, listened in on. It never asks the phone to find
 * one (Android's passive provider), so it costs no battery, and it listens only while a trip the rider Started goes on.
 */
internal class Where(private val app: Context, private val core: Core) {
    private var on = false
    private val ear = object : LocationListener {
        override fun onLocationChanged(l: Location) {
            if (!core.alive()) { stop(); return }
            val lat = l.latitude; val lon = l.longitude; val off = if (l.hasAccuracy()) l.accuracy else 200f
            core.io { core.recorder.fix(lat, lon, off, nowS()) }
        }
        override fun onProviderEnabled(p: String) {}
        override fun onProviderDisabled(p: String) {}
        @Deprecated("") override fun onStatusChanged(p: String?, s: Int, b: Bundle?) {}
    }

    /** Listens while a trip is under way, and not a moment more. */
    @Synchronized fun follow(going: Boolean) {
        if (!going) { stop(); return }
        if (on) return
        if (listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION).none { app.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) return
        on = try {
            app.getSystemService(LocationManager::class.java)?.requestLocationUpdates(LocationManager.PASSIVE_PROVIDER, 10_000L, 0f, ear, Looper.getMainLooper()) != null
        } catch (e: SecurityException) { false } catch (e: IllegalArgumentException) { false }
    }

    @Synchronized fun stop() {
        if (!on) return
        on = false
        runCatching { app.getSystemService(LocationManager::class.java)?.removeUpdates(ear) }
    }
}
