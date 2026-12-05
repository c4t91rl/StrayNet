package com.meow.straynet.mesh

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Thin suspend wrapper over FusedLocationProviderClient, used only when the user has flipped
 * the optional "Dołączaj pozycję GPS" switch on (spec section 6.2) — never queried otherwise,
 * keeping the Zero-GPS-by-default pledge intact.
 */
class GpsLocationProvider(private val context: Context) {
    private val client by lazy { LocationServices.getFusedLocationProviderClient(context) }

    private fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    /** Returns (latitude, longitude), or null if permission is missing or no fix was obtained. */
    @SuppressLint("MissingPermission")
    suspend fun currentFix(): Pair<Double, Double>? {
        if (!hasPermission()) return null
        val cancellationSource = CancellationTokenSource()
        return try {
            suspendCancellableCoroutine { cont ->
                client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, cancellationSource.token)
                    .addOnSuccessListener { location ->
                        if (cont.isActive) cont.resume(location?.let { it.latitude to it.longitude })
                    }
                    .addOnFailureListener { if (cont.isActive) cont.resume(null) }
                cont.invokeOnCancellation { cancellationSource.cancel() }
            }
        } catch (e: Exception) {
            null
        }
    }
}
