package com.macedonga.visor.gallery

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.macedonga.visor.core.connection.CAMERA_PHOTO_STARTED
import com.macedonga.visor.core.connection.CAMERA_VIDEO_STARTED
import com.macedonga.visor.core.connection.GlassesConnection
import com.macedonga.visor.core.media.Place
import com.macedonga.visor.core.media.PlaceLog
import com.macedonga.visor.settings.Need
import com.macedonga.visor.settings.openAppPage
import com.macedonga.visor.settings.rememberOnResume
import com.macedonga.visor.ui.allows
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Skynet: the wearer's own choice to note where photos were taken, off until they make it. The location permission
 * alone does not turn it on: maps ask for the same permission, and must not start a record of places.
 */
object PlacesChoice {
    private const val PREFS = "places"
    private const val ON = "on"

    @Volatile
    private var forget: (() -> Unit)? = null

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun on(context: Context): Boolean = prefs(context).getBoolean(ON, false)

    /** Turned off, the places noted so far are forgotten at once. */
    fun set(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(ON, on).apply()
        if (!on) forget?.invoke()
    }

    /** What forgets the places when the choice is turned off. */
    fun whenOff(forget: () -> Unit) {
        this.forget = forget
    }
}

/** Whether places are noted: the wearer chose it, and the phone may say where it is, now and from the background. */
fun placesAllowed(context: Context): Boolean = PlacesChoice.on(context) &&
    context.allows(Manifest.permission.ACCESS_FINE_LOCATION) && context.allows(Manifest.permission.ACCESS_BACKGROUND_LOCATION)

/** Whether places are noted, [allow] to turn them on and [stop] to turn them off and forget them. */
class PlacesAsk(val allowed: Boolean, val allow: () -> Unit, val stop: () -> Unit) {
    operator fun component1() = allowed
    operator fun component2() = allow
}

/** Whether places are noted, and the ask: the choice, then location, then background; refused for good, Visor's page in Android's settings. */
@Composable
fun rememberPlacesAsk(): PlacesAsk {
    val context = LocalContext.current
    val activity = LocalActivity.current
    var allowed by rememberOnResume { placesAllowed(context) }
    fun refusedForGood(permissions: Collection<String>) = permissions.all { activity?.shouldShowRequestPermissionRationale(it) == false }
    val askBackground = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        allowed = placesAllowed(context)
        if (!granted && refusedForGood(listOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION))) openAppPage(context)
    }
    val askFine = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        allowed = placesAllowed(context)
        // The background permission is a second question, and only after the first was granted.
        if (!allowed && context.allows(Manifest.permission.ACCESS_FINE_LOCATION)) askBackground.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        else if (answers.values.none { it } && refusedForGood(answers.keys)) openAppPage(context)
    }
    return PlacesAsk(
        allowed,
        allow = {
            PlacesChoice.set(context, true)
            allowed = placesAllowed(context)
            if (!allowed) {
                if (context.allows(Manifest.permission.ACCESS_FINE_LOCATION)) askBackground.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                else askFine.launch(Need.LOCATION.ask(context))
            }
        },
        stop = {
            PlacesChoice.set(context, false)
            allowed = false
        },
    )
}

/** Logs the phone's position each time the glasses start a capture, once the wearer chose that. */
fun notePlaces(context: Context, scope: CoroutineScope, connection: GlassesConnection, log: PlaceLog) {
    // Skynet: without the wearer's choice nothing is noted, and what was noted before that choice existed is forgotten.
    if (!PlacesChoice.on(context)) log.clear()
    PlacesChoice.whenOff { log.clear() }
    scope.launch {
        connection.state.map { it.device?.camera }.distinctUntilChanged().collect { camera ->
            if (camera != CAMERA_PHOTO_STARTED && camera != CAMERA_VIDEO_STARTED) return@collect
            if (!PlacesChoice.on(context)) return@collect
            val at = System.currentTimeMillis()
            here(context)?.let { log.record(Place(at, it.latitude, it.longitude, it.accuracy)) }
        }
    }
}

/** The phone's position: the last known one if it is fresh, otherwise a new fix, within 20 seconds. */
@SuppressLint("MissingPermission")
private suspend fun here(context: Context): Location? {
    if (!context.allows(Manifest.permission.ACCESS_FINE_LOCATION) && !context.allows(Manifest.permission.ACCESS_COARSE_LOCATION)) return null
    val manager = context.getSystemService(LocationManager::class.java) ?: return null
    val provider = when {
        manager.hasProvider(LocationManager.FUSED_PROVIDER) -> LocationManager.FUSED_PROVIDER
        manager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
        else -> LocationManager.NETWORK_PROVIDER
    }
    val last = runCatching { manager.getLastKnownLocation(provider) }.getOrNull()
    if (last != null && System.currentTimeMillis() - last.time < FRESH_MS && last.accuracy < 100f) return last
    return withTimeoutOrNull(FIX_TIMEOUT_MS) {
        suspendCancellableCoroutine { done ->
            val cancel = CancellationSignal()
            done.invokeOnCancellation { cancel.cancel() }
            runCatching {
                manager.getCurrentLocation(provider, cancel, context.mainExecutor) { location -> if (done.isActive) done.resume(location) }
            }.onFailure { if (done.isActive) done.resume(null) }
        }
    } ?: last
}

/** Place names from the platform's geocoder, kept for as long as the app runs. */
object PlaceNames {
    private val names = ConcurrentHashMap<Long, String>()

    private fun key(lat: Double, lon: Double) = ((lat * 1000).toLong() shl 32) xor (lon * 1000).toLong()

    fun cached(lat: Double, lon: Double): String? = names[key(lat, lon)]

    /** The town, or the nearest named thing to it. */
    suspend fun of(context: Context, lat: Double, lon: Double): String? {
        cached(lat, lon)?.let { return it }
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(context, Locale.getDefault())
        val address = if (Build.VERSION.SDK_INT >= 33) {
            withTimeoutOrNull(FIX_TIMEOUT_MS) {
                suspendCancellableCoroutine { done ->
                    geocoder.getFromLocation(lat, lon, 1, object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) { if (done.isActive) done.resume(addresses.firstOrNull()) }
                        override fun onError(errorMessage: String?) { if (done.isActive) done.resume(null) }
                    })
                }
            }
        } else {
            @Suppress("DEPRECATION")
            withContext(Dispatchers.IO) { runCatching { geocoder.getFromLocation(lat, lon, 1)?.firstOrNull() }.getOrNull() }
        }
        val name = address?.run { locality ?: subAdminArea ?: adminArea ?: featureName } ?: return null
        names[key(lat, lon)] = name
        return name
    }
}

private const val FRESH_MS = 60_000L
private const val FIX_TIMEOUT_MS = 20_000L
