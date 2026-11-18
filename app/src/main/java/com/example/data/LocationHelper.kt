package com.example.data

import android.annotation.SuppressLint
import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.os.Build
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.coroutines.resume

data class Coordinates(
    val latitude: Double,
    val longitude: Double
)

class LocationHelper(context: Context) {
    private val appContext = context.applicationContext
    private val fusedLocationClient = LocationServices.getFusedLocationProviderClient(appContext)

    @SuppressLint("MissingPermission")
    suspend fun getCurrentCoordinates(): Coordinates? {
        val fresh = fetchCurrentLocation()
        if (fresh != null) {
            return Coordinates(fresh.latitude, fresh.longitude)
        }
        val last = fetchLastKnownLocation()
        return last?.let { Coordinates(it.latitude, it.longitude) }
    }

    @SuppressLint("MissingPermission")
    private suspend fun fetchCurrentLocation(): Location? =
        suspendCancellableCoroutine { continuation ->
            val cts = CancellationTokenSource()
            continuation.invokeOnCancellation { cts.cancel() }
            fusedLocationClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token)
                .addOnSuccessListener { location ->
                    if (continuation.isActive) continuation.resume(location)
                }
                .addOnFailureListener {
                    if (continuation.isActive) continuation.resume(null)
                }
        }

    @SuppressLint("MissingPermission")
    private suspend fun fetchLastKnownLocation(): Location? =
        suspendCancellableCoroutine { continuation ->
            fusedLocationClient.lastLocation
                .addOnSuccessListener { location ->
                    if (continuation.isActive) continuation.resume(location)
                }
                .addOnFailureListener {
                    if (continuation.isActive) continuation.resume(null)
                }
        }

    suspend fun geocodeWithAndroid(query: String): Pair<Coordinates, String>? =
        withContext(Dispatchers.IO) {
            if (!Geocoder.isPresent()) return@withContext null
            val geocoder = Geocoder(appContext, Locale.getDefault())
            val addresses = fetchAddressesByName(geocoder, query)
            val best = addresses.firstOrNull() ?: return@withContext null
            val label = formatAddressLabel(best) ?: query
            Coordinates(best.latitude, best.longitude) to label
        }

    suspend fun reverseGeocodeWithAndroid(lat: Double, lon: Double): String? =
        withContext(Dispatchers.IO) {
            if (!Geocoder.isPresent()) return@withContext null
            val geocoder = Geocoder(appContext, Locale.getDefault())
            val addresses = fetchAddressesByLocation(geocoder, lat, lon)
            addresses.firstOrNull()?.let(::formatAddressLabel)
        }

    @Suppress("DEPRECATION")
    private suspend fun fetchAddressesByName(geocoder: Geocoder, query: String): List<Address> {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { cont ->
                    geocoder.getFromLocationName(query, 1) { list ->
                        if (cont.isActive) cont.resume(list)
                    }
                }
            } else {
                geocoder.getFromLocationName(query, 1).orEmpty()
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun fetchAddressesByLocation(
        geocoder: Geocoder,
        lat: Double,
        lon: Double
    ): List<Address> {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { cont ->
                    geocoder.getFromLocation(lat, lon, 1) { list ->
                        if (cont.isActive) cont.resume(list)
                    }
                }
            } else {
                geocoder.getFromLocation(lat, lon, 1).orEmpty()
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun formatAddressLabel(address: Address): String? {
        val city = address.locality ?: address.subAdminArea ?: address.adminArea
        val state = address.adminArea
        val postal = address.postalCode
        val parts = listOfNotNull(
            city?.takeIf { it.isNotBlank() },
            state?.takeIf { it.isNotBlank() && it != city },
            postal?.takeIf { it.isNotBlank() }
        )
        return parts.takeIf { it.isNotEmpty() }?.joinToString(", ")
    }
}
