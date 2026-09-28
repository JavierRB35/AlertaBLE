package com.julian.panicbutton.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper

/** Based on Nexo's GPS + network collection; no cached last-known fix is used. */
class PreciseLocationCollector(context: Context, private val onFix: (GeoFix) -> Unit,
    private val onIssue: (String) -> Unit, private val intervalMs: Long = 1_000L) : LocationListener {
    private val manager = context.getSystemService(LocationManager::class.java)
    private val callbackExecutor = androidx.core.content.ContextCompat.getMainExecutor(context)
    private var active = false

    @SuppressLint("MissingPermission")
    fun start() {
        active = true
        var count = 0
        val providers = mutableListOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        if (Build.VERSION.SDK_INT >= 31) providers += LocationManager.FUSED_PROVIDER
        for (provider in providers) {
            try {
                if (manager?.allProviders?.contains(provider) == true && manager.isProviderEnabled(provider)) {
                    if (Build.VERSION.SDK_INT >= 31) {
                        val request = android.location.LocationRequest.Builder(intervalMs.coerceAtLeast(1_000L))
                            .setQuality(android.location.LocationRequest.QUALITY_HIGH_ACCURACY)
                            .setMinUpdateIntervalMillis((intervalMs / 2).coerceAtLeast(500L)).setMinUpdateDistanceMeters(0f)
                            .setMaxUpdateDelayMillis(0).build()
                        manager.requestLocationUpdates(provider, request, callbackExecutor, this)
                    } else {
                        manager.requestLocationUpdates(provider, intervalMs.coerceAtLeast(1_000L), 0f, this, Looper.getMainLooper())
                    }
                    count++
                }
            } catch (e: Exception) {
                onIssue("No disponible $provider (${e.javaClass.simpleName})")
            }
        }
        if (count == 0) onIssue("Sin proveedor de ubicación. La alerta podrá salir sin coordenadas.")
    }

    override fun onLocationChanged(location: Location) {
        if (!active || !location.hasAccuracy()) return
        @Suppress("DEPRECATION")
        val mock = if (Build.VERSION.SDK_INT >= 31) location.isMock else location.isFromMockProvider
        onFix(GeoFix(location.latitude, location.longitude, location.accuracy,
            location.time, location.elapsedRealtimeNanos / 1_000_000,
            location.provider ?: "desconocido", mock))
    }

    override fun onProviderDisabled(provider: String) { if (active) onIssue("Proveedor desactivado · $provider") }
    override fun onProviderEnabled(provider: String) = Unit
    @Deprecated("Legacy callback")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

    fun stop() {
        active = false
        runCatching { manager?.removeUpdates(this) }
    }
}
