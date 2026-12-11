package com.macedonga.visor.core.assistant

import com.macedonga.visor.core.assistant.mcp.ToolAction
import com.macedonga.visor.core.assistant.mcp.ToolResult
import com.macedonga.visor.core.connection.objects
import com.macedonga.visor.core.skynet.Geo
import com.macedonga.visor.core.skynet.Walk
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/** Skynet: where the phone is, within [accuracy] metres, moving towards [heading] (null when not known), at [at]. */
data class Position(val point: Geo.Point, val accuracy: Double, val heading: Double?, val at: Long)

/** Skynet: the phone's position for maps, and Google Maps on the phone. */
interface Whereabouts {
    /** Where the phone is now, or why that is not known, in words for the model. */
    suspend fun position(): Result<Position>

    /** Keeps fixes coming while a walk runs. Each call is paired with [unfollow]. */
    fun follow()

    fun unfollow()

    /** The newest fix while followed; null when there is none. */
    fun latest(): Position?

    /** Offers Google Maps' walking route to [name] at [to], as a notification the wearer taps. Whether it was shown. */
    fun showRoute(name: String, to: Geo.Point): Boolean
}

/** Skynet: a place Google knows. */
data class MapPlace(val name: String, val at: Geo.Point, val type: String, val address: String)

/** Skynet: a walking route: how long, and its steps with Google's own words for each. */
data class MapRoute(val meters: Int, val seconds: Int, val steps: List<Walk.Step>)

/** Skynet: Google Maps Platform with the wearer's own key: places, walking routes and Street View. The key is never logged. */
class GoogleMaps(private val key: () -> String) {

    val ready: Boolean get() = key().isNotBlank()

    /** The places within [radius] metres of [at], nearest first. */
    suspend fun nearby(at: Geo.Point, radius: Int, language: String, count: Int = 10): List<MapPlace> {
        val body = JSONObject()
            .put("maxResultCount", count.coerceIn(1, 20))
            .put("rankPreference", "DISTANCE")
            .put("languageCode", language)
            .put("locationRestriction", JSONObject().put("circle", circle(at, radius.coerceIn(10, 50_000))))
        return places(post("$PLACES/places:searchNearby", PLACE_FIELDS, body))
    }

    /** The places [text] names, near [near] when known; nearest first when [nearest], else the best match first. */
    suspend fun search(text: String, near: Geo.Point?, language: String, nearest: Boolean, count: Int = 5): List<MapPlace> {
        val body = JSONObject()
            .put("textQuery", text)
            .put("pageSize", count.coerceIn(1, 20))
            .put("languageCode", language)
            .put("rankPreference", if (nearest && near != null) "DISTANCE" else "RELEVANCE")
        if (near != null) body.put("locationBias", JSONObject().put("circle", circle(near, if (nearest) NEAREST_BIAS_M else SEARCH_BIAS_M)))
        return places(post("$PLACES/places:searchText", PLACE_FIELDS, body))
    }

    /** A walking route from [from] to [to], with Google's steps in [language]; null when there is none. */
    suspend fun route(from: Geo.Point, to: Geo.Point, language: String): MapRoute? {
        val body = JSONObject()
            .put("origin", waypoint(from))
            .put("destination", waypoint(to))
            .put("travelMode", "WALK")
            .put("languageCode", language)
            .put("units", "METRIC")
        val route = post("$ROUTES/directions/v2:computeRoutes", ROUTE_FIELDS, body).optJSONArray("routes")?.objects()?.firstOrNull()
            ?: return null
        val steps = route.optJSONArray("legs")?.objects().orEmpty().flatMap { it.optJSONArray("steps")?.objects().orEmpty() }.mapNotNull { s ->
            val line = Geo.decode(s.optJSONObject("polyline")?.optString("encodedPolyline").orEmpty())
            if (line.isEmpty()) return@mapNotNull null
            val start = s.optJSONObject("startLocation")?.optJSONObject("latLng")?.let(::point) ?: line.first()
            val words = s.optJSONObject("navigationInstruction")?.optString("instructions").orEmpty().replace('\n', ' ').trim()
            Walk.Step(start, line, words, s.optInt("distanceMeters"))
        }
        if (steps.isEmpty()) return null
        return MapRoute(route.optInt("distanceMeters", steps.sumOf { it.meters }), seconds(route.optString("duration")), steps)
    }

    /** Street View from the panorama nearest [at], within 50 m, facing [heading]; null where Google has none. */
    suspend fun streetView(at: Geo.Point, heading: Double, fov: Int = 90): ByteArray? = withContext(Dispatchers.IO) {
        val where = "%.6f,%.6f".format(Locale.ROOT, at.lat, at.lng)
        val meta = JSONObject(text(get("$STREET_VIEW/metadata?location=$where&radius=50&source=outdoor&key=${enc(key())}")))
        if (meta.optString("status") != "OK") return@withContext null
        val pano = meta.optString("pano_id")
        val place = if (pano.isNotEmpty()) "pano=${enc(pano)}" else "location=$where"
        val http = get(
            "$STREET_VIEW?size=640x640&$place&heading=${((heading % 360 + 360) % 360).roundToInt()}&fov=$fov&pitch=0" +
                "&return_error_code=true&key=${enc(key())}",
        )
        try {
            if (http.responseCode != 200) null else http.inputStream.use { it.readBytes() }
        } finally {
            http.disconnect()
        }
    }

    private suspend fun post(url: String, fields: String, body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        check(ready) { NO_KEY }
        val http = URL(url).openConnection() as HttpURLConnection
        try {
            http.requestMethod = "POST"
            http.connectTimeout = CONNECT_MS
            http.readTimeout = READ_MS
            http.doOutput = true
            http.setRequestProperty("Content-Type", "application/json")
            http.setRequestProperty("X-Goog-Api-Key", key().trim())
            http.setRequestProperty("X-Goog-FieldMask", fields)
            http.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = http.responseCode
            val reply = (if (code in 200..299) http.inputStream else http.errorStream)?.use { it.readBytes().decodeToString() }.orEmpty()
            if (code !in 200..299) throw IOException(why(code, reply))
            if (reply.isBlank()) JSONObject() else JSONObject(reply)
        } finally {
            http.disconnect()
        }
    }

    private fun get(url: String): HttpURLConnection {
        check(ready) { NO_KEY }
        return (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = CONNECT_MS
            readTimeout = READ_MS
        }
    }

    private fun text(http: HttpURLConnection): String = try {
        val code = http.responseCode
        val reply = (if (code in 200..299) http.inputStream else http.errorStream)?.use { it.readBytes().decodeToString() }.orEmpty()
        if (code !in 200..299) throw IOException(why(code, reply))
        reply
    } finally {
        http.disconnect()
    }

    private companion object {
        const val PLACES = "https://places.googleapis.com/v1"
        const val ROUTES = "https://routes.googleapis.com"
        const val STREET_VIEW = "https://maps.googleapis.com/maps/api/streetview"
        const val PLACE_FIELDS = "places.displayName,places.location,places.primaryTypeDisplayName,places.shortFormattedAddress"
        const val ROUTE_FIELDS = "routes.distanceMeters,routes.duration,routes.legs.steps.distanceMeters," +
            "routes.legs.steps.polyline.encodedPolyline,routes.legs.steps.startLocation,routes.legs.steps.navigationInstruction"
        const val CONNECT_MS = 8_000
        const val READ_MS = 12_000
        const val NEAREST_BIAS_M = 3_000.0
        const val SEARCH_BIAS_M = 20_000.0
        const val NO_KEY = "no Google Maps key is set; the wearer adds one in Skynet, Settings > Meta AI > Google Maps key"

        fun enc(s: String): String = URLEncoder.encode(s.trim(), "UTF-8")

        fun circle(at: Geo.Point, radius: Number): JSONObject =
            JSONObject().put("center", JSONObject().put("latitude", at.lat).put("longitude", at.lng)).put("radius", radius.toDouble())

        fun waypoint(p: Geo.Point): JSONObject =
            JSONObject().put("location", JSONObject().put("latLng", JSONObject().put("latitude", p.lat).put("longitude", p.lng)))

        fun point(o: JSONObject): Geo.Point? =
            if (o.has("latitude") && o.has("longitude")) Geo.Point(o.optDouble("latitude"), o.optDouble("longitude")) else null

        fun places(reply: JSONObject): List<MapPlace> = reply.optJSONArray("places")?.objects().orEmpty().mapNotNull { p ->
            val at = p.optJSONObject("location")?.let(::point) ?: return@mapNotNull null
            val name = p.optJSONObject("displayName")?.optString("text").orEmpty().ifEmpty { return@mapNotNull null }
            MapPlace(name, at, p.optJSONObject("primaryTypeDisplayName")?.optString("text").orEmpty(), p.optString("shortFormattedAddress"))
        }

        /** "1234s" as Google writes a duration. */
        fun seconds(duration: String): Int = duration.removeSuffix("s").toDoubleOrNull()?.roundToInt() ?: 0

        /** Google's own reason, which says what to turn on, never the key. */
        fun why(code: Int, reply: String): String {
            val message = runCatching { JSONObject(reply).optJSONObject("error")?.optString("message") }.getOrNull()
                ?: runCatching { JSONObject(reply).optString("error_message") }.getOrNull()
            return "Google Maps answered $code" + message?.takeIf { it.isNotBlank() }?.let { ": ${it.take(300)}" }.orEmpty()
        }
    }
}

/**
 * Skynet: walking guidance. While a walk runs it follows the phone's position, says each turn as the wearer comes to
 * it, and there checks once through the glasses against Street View that they are going the right way; it says when
 * they go the wrong way, finds a new route when they leave this one, and says when they arrive. Nothing runs between
 * walks.
 */
class Walker(val maps: GoogleMaps, val where: Whereabouts, private val log: (String) -> Unit) {

    /** The walk running now: where to, about how far still, and the next step. */
    data class Now(val place: String, val metersLeft: Int, val next: String)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Says a cue to the wearer; whether it played. The assistant sets it. */
    @Volatile
    var speak: (suspend (String, Locale) -> Boolean)? = null

    /** A photo from the glasses, ready for the model, or null; set when the camera may be used. */
    @Volatile
    var look: (suspend () -> ByteArray?)? = null

    /** The model's one-line answer to a question about a picture. */
    @Volatile
    var judge: (suspend (system: String, question: String, picture: ByteArray) -> String)? = null

    private val _now = MutableStateFlow<Now?>(null)
    val now: StateFlow<Now?> = _now.asStateFlow()

    private var job: Job? = null

    /** Starts guiding to [place] on [route], in [language]: what to tell the wearer now. A walk already running ends. */
    @Synchronized
    fun start(place: MapPlace, route: MapRoute, language: String): String {
        job?.cancel()
        val opening = Walk.opening(place.name, route.meters, (route.seconds + 59) / 60, route.steps.first().instruction, language)
        _now.value = Now(place.name, route.meters, route.steps.getOrNull(1)?.instruction ?: route.steps.first().instruction)
        log("Maps: walking to ${place.name}, ${route.meters} m, ${route.steps.size} steps")
        job = scope.launch { guide(place, route, language) }
        return opening
    }

    /** Ends the walk; whether one was running. */
    @Synchronized
    fun stop(): Boolean {
        val running = job?.isActive == true
        job?.cancel()
        job = null
        _now.value = null
        if (running) log("Maps: the walk was stopped")
        return running
    }

    private suspend fun guide(place: MapPlace, first: MapRoute, language: String) {
        val locale = Locale.forLanguageTag(language)
        val me = currentCoroutineContext()[Job]
        where.follow()
        var checking: Job? = null
        try {
            var route = first
            var walk = Walk(route.steps, place.at)
            var reroutes = 0
            var anchor: Geo.Point? = null
            var moving: Double? = null
            var seen = 0L
            val until = System.currentTimeMillis() + MAX_WALK_MS
            while (System.currentTimeMillis() < until) {
                delay(POLL_MS)
                val p = where.latest() ?: continue
                // A fix seen before, an old one, or one too rough to tell the street is skipped.
                if (p.at == seen || System.currentTimeMillis() - p.at > STALE_FIX_MS || p.accuracy > ROUGH_FIX_M) continue
                seen = p.at
                // Which way the wearer walks: the phone's own bearing while it has one, else from the last few metres.
                val walked = anchor?.let { Geo.walked(it, p.point) }
                if (anchor == null || walked != null) anchor = p.point
                if (walked != null) moving = walked
                val cues = walk.update(p.point, p.accuracy, p.heading ?: moving, System.currentTimeMillis())
                _now.value = Now(place.name, left(walk, p.point), walk.steps.getOrNull(walk.step + 1)?.instruction.orEmpty())
                for (cue in cues) {
                    say(Walk.words(cue, language, place.name), locale)
                    when (cue) {
                        is Walk.Cue.Turn -> if (checking?.isActive != true) {
                            val step = walk.steps[walk.step]
                            checking = scope.launch { check(p, step, cue, language, locale) }
                        }
                        Walk.Cue.OffRoute -> {
                            if (++reroutes > MAX_REROUTES) {
                                say(if (language == "bg") "Спирам указанията. Попитай ме отново за пътя." else "I'll stop guiding. Ask me again for the way.", locale)
                                return
                            }
                            val next = runCatching { maps.route(p.point, place.at, language) }.getOrNull()
                            if (next == null) {
                                log("Maps: no new route was found")
                                continue
                            }
                            route = next
                            walk = Walk(route.steps, place.at)
                            anchor = null
                            log("Maps: a new route, ${route.meters} m")
                            say(route.steps.first().instruction.ifEmpty { if (language == "bg") "Нов маршрут." else "New route." }, locale)
                        }
                        Walk.Cue.Arrived -> return
                        Walk.Cue.WrongWay -> Unit
                    }
                }
            }
            if (System.currentTimeMillis() >= until) log("Maps: the walk ended after ${MAX_WALK_MS / 3_600_000} hours")
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            log("Maps: the walk failed (${error.message})")
        } finally {
            checking?.cancel()
            where.unfollow()
            // A walk started meanwhile keeps its own state.
            synchronized(this) {
                if (job == me) {
                    job = null
                    _now.value = null
                }
            }
        }
    }

    /** About how far the wearer at [p] still has to walk. */
    private fun left(walk: Walk, p: Geo.Point): Int {
        val next = walk.step + 1
        if (next > walk.steps.lastIndex) return Geo.distance(p, walk.destination).roundToInt()
        return (Geo.distance(p, walk.steps[next].start) + walk.steps.drop(next).sumOf { it.meters }).roundToInt()
    }

    /**
     * At a turn: one look through the glasses beside Street View of where the route goes here. The model says OK when
     * it fits or it cannot tell; anything else is said to the wearer.
     */
    private suspend fun check(p: Position, step: Walk.Step, cue: Walk.Cue.Turn, language: String, locale: Locale) {
        val look = look ?: return
        val judge = judge ?: return
        try {
            val photo = withTimeoutOrNull(LOOK_MS) { look() } ?: return log("Maps: no photo came for the check at the turn")
            val near = Geo.nearest(p.point, step.line)
            val way = Geo.along(step.line, near.segment)
            val view = runCatching { maps.streetView(p.point, way) }.getOrNull()
            val picture = if (view != null) filmstrip(listOf(photo, view)) ?: photo else photo
            val question = (if (view != null) "Left: what the wearer's glasses see now. Right: Street View at this spot, facing the way the route goes. "
            else "What the wearer's glasses see now. ") +
                "They are walking \"${step.instruction.ifEmpty { "ahead" }}\", and in about ${cue.meters.roundToInt()} m the next step is \"${cue.step.instruction}\"."
            val reply = withTimeoutOrNull(JUDGE_MS) { judge(checkPrompt(language), question, picture) }?.trim().orEmpty()
            if (reply.isEmpty() || reply.trimEnd('.', '!', ' ').equals("OK", ignoreCase = true)) {
                log("Maps: the view at the turn fits the route")
                return
            }
            log("Maps: the check at the turn says \"$reply\"")
            say(reply, locale)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            log("Maps: the check at the turn failed (${error.message})")
        }
    }

    private suspend fun say(text: String, locale: Locale) {
        if (text.isBlank()) return
        log("Maps: \"$text\"")
        speak?.invoke(text, locale)
    }

    private companion object {
        const val POLL_MS = 4_000L
        const val STALE_FIX_MS = 30_000L
        const val ROUGH_FIX_M = 60.0
        const val MAX_WALK_MS = 2 * 3_600_000L
        const val MAX_REROUTES = 6
        const val LOOK_MS = 12_000L
        const val JUDGE_MS = 15_000L

        fun checkPrompt(language: String): String =
            "You check a walking route for a person who wears smart glasses. You see what their glasses see, and often " +
                "Street View of where the route goes. Answer OK, and nothing else, when the view fits the route or you " +
                "cannot tell: pictures differ in season, light and angle, and the glasses may point a little aside. Only " +
                "when the view clearly shows a wrong street or the wrong way, answer one short sentence in " +
                "${Locale.forLanguageTag(language).getDisplayLanguage(Locale.ENGLISH)} on what to do. When it fits and " +
                "the place to turn is plainly visible by a landmark, you may instead give one short hint, such as \"Turn " +
                "left just after the pharmacy\". No markdown."
    }
}

/** Skynet: what a maps tool did: what the model reads, the diary's line, and a picture to look at with it. */
internal class MapsOutcome(val result: ToolResult, val action: ToolAction? = null, val picture: ByteArray? = null, val pictureNote: String = "")

/** Skynet: Google Maps as tools for the model. */
internal class MapsTools(private val walker: Walker) {
    private val maps get() = walker.maps
    private val where get() = walker.where

    val ready: Boolean get() = maps.ready

    fun prompt(): String = " With Google Maps you can say what is around the wearer with places_around, find what building " +
        "they look at with identify_building, give the way somewhere with directions, guide them there on foot with " +
        "start_walk, and offer the route in the Google Maps app with open_in_google_maps. Directions are relative to " +
        "where the wearer walks when known, else by compass points." +
        (walker.now.value?.let { " A walk to ${it.place} is running: about ${it.metersLeft} m left" +
            (if (it.next.isNotBlank()) "; the next step: ${it.next}" else "") + ". stop_walk ends it." }).orEmpty()

    val tools: List<Triple<String, String, JSONObject>> = listOf(
        Triple(
            PLACES_AROUND,
            "The places around the wearer, nearest first, with how far and which way each is: shops, cafés, sights, " +
                "stops, or the nearest place of a kind they ask for (the nearest pharmacy). Use it for what is here or near.",
            schema(
                "what" to text("A kind of place or a name, such as pharmacy or Lidl; empty for everything near."),
                "radius" to prop("integer", "How far to look, in metres; 150 for what is right here, up to 3000."),
            ),
        ),
        Triple(
            IDENTIFY,
            "Which building or place the wearer is looking at: the places within 80 m of them, and Street View from where " +
                "they stand facing north, east, south and west (left to right) to compare with the glasses photo. Look " +
                "with look_at_view first when there is no glasses photo yet.",
            schema(),
        ),
        Triple(
            DIRECTIONS,
            "The way to a place on foot: where it is from the wearer, how far and how long, and the first steps. For " +
                "where is, how far is and which way questions.",
            schema("to" to text("The place, as the wearer named it, or an address."), required = listOf("to")),
        ),
        Triple(
            START_WALK,
            "Guide the wearer on foot to a place: each turn is said as they reach it, checked once through the glasses " +
                "against Street View, and their arrival is said. Use when they ask to be taken or guided somewhere. Say " +
                "the result in your answer; nothing more is needed.",
            schema("to" to text("The place, as the wearer named it, or an address."), required = listOf("to")),
        ),
        Triple(STOP_WALK, "Stop the walking guidance.", schema()),
        Triple(
            OPEN_MAPS,
            "Put Google Maps' walking route to a place on the phone, as a notification the wearer taps.",
            schema("to" to text("The place, as the wearer named it, or an address."), required = listOf("to")),
        ),
    )

    /** Runs [name] when it is a maps tool, in [language] ("bg" or "en"); [slow] gives the answer more time. Null for another tool. */
    suspend fun run(name: String, input: JSONObject, language: String, slow: () -> Unit): MapsOutcome? {
        if (name !in NAMES) return null
        return try {
            when (name) {
                PLACES_AROUND -> around(input.optString("what").trim(), input.optInt("radius", 0), language)
                IDENTIFY -> identify(language, slow)
                DIRECTIONS -> {
                    slow()
                    directions(input.optString("to").trim(), language)
                }
                START_WALK -> {
                    slow()
                    walk(input.optString("to").trim(), language)
                }
                STOP_WALK -> MapsOutcome(ToolResult(if (walker.stop()) "the walk is stopped" else "no walk was running", false))
                else -> open(input.optString("to").trim(), language)
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            MapsOutcome(ToolResult("Google Maps did not answer: ${error.message}", true))
        }
    }

    private suspend fun here(): Position = where.position().getOrElse { throw IllegalStateException(it.message) }

    private suspend fun around(what: String, radius: Int, language: String): MapsOutcome {
        val p = here()
        val found = if (what.isEmpty()) maps.nearby(p.point, radius.takeIf { it > 0 } ?: AROUND_M, language)
        else maps.search(what, p.point, language, nearest = true)
        if (found.isEmpty()) return MapsOutcome(ToolResult(if (what.isEmpty()) "Google Maps knows no places right here." else "Google Maps found no $what near the wearer.", false))
        return MapsOutcome(ToolResult(lines(found, p, language), false))
    }

    private suspend fun identify(language: String, slow: () -> Unit): MapsOutcome {
        val p = here()
        slow()
        val found = maps.nearby(p.point, IDENTIFY_M, language, count = 12)
        val views = listOf(0.0, 90.0, 180.0, 270.0).mapNotNull { runCatching { maps.streetView(p.point, it) }.getOrNull() }
        val picture = if (views.size == 4) filmstrip(views) else null
        val places = if (found.isEmpty()) "Google Maps knows no places within $IDENTIFY_M m." else "Places within $IDENTIFY_M m: " + lines(found, p, language)
        val text = places + if (picture != null) " Street View from here, facing north, east, south and west, left to right, is attached; " +
            "compare it and the places with the glasses photo." else " Street View has no pictures here."
        return MapsOutcome(ToolResult(text, false), picture = picture, pictureNote = "Street View from the wearer's spot, facing north, east, south and west, left to right.")
    }

    private suspend fun directions(to: String, language: String): MapsOutcome {
        if (to.isEmpty()) return MapsOutcome(ToolResult("no place named; ask the wearer where to", true))
        val p = here()
        val place = maps.search(to, p.point, language, nearest = false).firstOrNull()
            ?: return MapsOutcome(ToolResult("Google Maps found no place called $to. Ask the wearer where they mean.", false))
        val route = maps.route(p.point, place.at, language)
            ?: return MapsOutcome(ToolResult("${describe(place)}: ${away(place.at, p, language)}. Google Maps has no walking route there.", false))
        val steps = route.steps.take(MAX_STEPS).mapIndexed { i, s -> "${i + 1}. ${s.instruction.ifEmpty { "continue" }} (${s.meters} m)" }
        return MapsOutcome(ToolResult(
            "${describe(place)}: ${away(place.at, p, language)}. On foot ${route.meters} m, about ${(route.seconds + 59) / 60} min. Steps: " +
                steps.joinToString("; ") + if (route.steps.size > MAX_STEPS) "; and ${route.steps.size - MAX_STEPS} more." else ".",
            false,
        ))
    }

    private suspend fun walk(to: String, language: String): MapsOutcome {
        if (to.isEmpty()) return MapsOutcome(ToolResult("no place named; ask the wearer where to", true))
        val p = here()
        val place = maps.search(to, p.point, language, nearest = false).firstOrNull()
            ?: return MapsOutcome(ToolResult("Google Maps found no place called $to. Ask the wearer where they mean.", false))
        val route = maps.route(p.point, place.at, language)
            ?: return MapsOutcome(ToolResult("Google Maps has no walking route to ${describe(place)}.", true))
        val opening = walker.start(place, route, language)
        return MapsOutcome(
            ToolResult("The walk to ${describe(place)} started. Tell the wearer: $opening", false),
            ToolAction("Maps", "Walk · ${place.name}", true, kind = START_WALK, subject = place.name),
        )
    }

    private suspend fun open(to: String, language: String): MapsOutcome {
        if (to.isEmpty()) return MapsOutcome(ToolResult("no place named; ask the wearer where to", true))
        val near = where.position().getOrNull()?.point
        val place = maps.search(to, near, language, nearest = false).firstOrNull()
            ?: return MapsOutcome(ToolResult("Google Maps found no place called $to. Ask the wearer where they mean.", false))
        val shown = where.showRoute(place.name, place.at)
        return MapsOutcome(
            ToolResult(
                if (shown) "The route to ${describe(place)} is in a notification on the phone; tapping it opens Google Maps."
                else "The notification could not be shown: notifications for Skynet are off on the phone.",
                !shown,
            ),
            ToolAction("Maps", "Route · ${place.name}", shown, kind = OPEN_MAPS, subject = place.name),
        )
    }

    /** One line per place: its name and kind, how far and which way, its address. */
    private fun lines(found: List<MapPlace>, p: Position, language: String): String = found.joinToString("; ") { place ->
        describe(place) + ", " + away(place.at, p, language)
    }

    private fun describe(place: MapPlace): String =
        place.name + (if (place.type.isNotBlank()) " (${place.type})" else "") + (if (place.address.isNotBlank()) ", ${place.address}" else "")

    /** "40 m to the left" while the wearer's way is known, else "40 m north-east". */
    private fun away(to: Geo.Point, p: Position, language: String): String {
        val far = Geo.spoken(Geo.distance(p.point, to), language)
        val bearing = Geo.bearing(p.point, to)
        return if (p.heading != null) "$far ${Geo.relative(bearing, p.heading, language)}" else "$far ${Geo.compass(bearing, language)}"
    }

    companion object {
        const val PLACES_AROUND = "places_around"
        const val IDENTIFY = "identify_building"
        const val DIRECTIONS = "directions"
        const val START_WALK = "start_walk"
        const val STOP_WALK = "stop_walk"
        const val OPEN_MAPS = "open_in_google_maps"
        private val NAMES = setOf(PLACES_AROUND, IDENTIFY, DIRECTIONS, START_WALK, STOP_WALK, OPEN_MAPS)
        private const val AROUND_M = 150
        private const val IDENTIFY_M = 80
        private const val MAX_STEPS = 6

        private fun prop(type: String, help: String): JSONObject = JSONObject().put("type", type).put("description", help)

        private fun text(help: String): JSONObject = JSONObject().put("type", "string").put("description", help)

        private fun schema(vararg fields: Pair<String, JSONObject>, required: List<String> = emptyList()): JSONObject =
            JSONObject().put("type", "object")
                .put("properties", JSONObject().apply { fields.forEach { (k, v) -> put(k, v) } })
                .put("required", JSONArray(required))
    }
}
