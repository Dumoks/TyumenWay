package ru.tyumen.way.data.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll

data class DeviceLocation(
    val lat: Double,
    val lon: Double,
    val accuracyMeters: Float?,
    val elapsedNanos: Long,
    val provider: String? = null,
)

private fun Location.toFix() = DeviceLocation(
    latitude, longitude, if (hasAccuracy()) accuracy else null, elapsedRealtimeNanos, provider,
)

/** Подписка существует ровно столько, сколько экран собирает поток. */
class LocationProvider(context: Context) {

    private val appContext: Context = context.applicationContext
    private val locationManager: LocationManager =
        appContext.getSystemService(LocationManager::class.java)

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_COARSE_LOCATION)
        return fine == PackageManager.PERMISSION_GRANTED || coarse == PackageManager.PERMISSION_GRANTED
    }

    fun isLocationEnabled(): Boolean =
        runCatching { LocationManagerCompat.isLocationEnabled(locationManager) }.getOrDefault(false)

    fun updates(): Flow<DeviceLocation> = fusedUpdates().catch {
        // Устройства без Google Play Services.
        if (hasLocationPermission()) emitAll(platformUpdates())
    }

    @SuppressLint("MissingPermission")
    private fun fusedUpdates() = callbackFlow {
        val client = LocationServices.getFusedLocationProviderClient(appContext)
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.locations.forEach { trySend(it.toFix()) }
            }
        }
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1_500L)
            .setMinUpdateIntervalMillis(1_000L)
            .setMaxUpdateDelayMillis(0L)
            .setWaitForAccurateLocation(false)
            .build()
        client.lastLocation.addOnSuccessListener { it?.let { fix -> trySend(fix.toFix()) } }
        client.requestLocationUpdates(request, callback, Looper.getMainLooper())
            .addOnFailureListener { close(it) }
        awaitClose { client.removeLocationUpdates(callback) }
    }

    @SuppressLint("MissingPermission")
    private fun platformUpdates(): Flow<DeviceLocation> = callbackFlow {
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                trySend(location.toFix())
            }
            @Deprecated("API 29")
            override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit
        }
        try {
            for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
                if (provider !in locationManager.allProviders) continue
                try {
                    locationManager.getLastKnownLocation(provider)?.let { trySend(it.toFix()) }
                    locationManager.requestLocationUpdates(provider, 1_500L, 0f, listener, Looper.getMainLooper())
                } catch (_: SecurityException) {
                    // Приблизительное местоположение может исключать GPS.
                }
            }
            awaitClose()
        } finally {
            locationManager.removeUpdates(listener)
        }
    }
}
