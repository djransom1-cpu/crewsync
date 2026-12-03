package com.djransom.crewsync.util

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Current conditions for a project's job-site address, built from our own "geocode"
 * Cloud Function (address -> lat/lon, proxying the Census Bureau geocoder server-side
 * for its superior US/rural address coverage - Census itself never sends CORS headers,
 * so browsers can't call it directly, and OpenStreetMap/Nominatim's community-mapped
 * coverage is too sparse for many rural job sites) and the National Weather Service
 * (lat/lon -> forecast). NWS only covers US locations. */
data class LocalWeather(
    val currentTempF: Int,
    val shortForecast: String,
    val highF: Int?,
    val lowF: Int?
)

private val weatherHttpClient = HttpClient {
    install(ContentNegotiation) {
        json(Json { ignoreUnknownKeys = true })
    }
}

// NWS requires an identifying User-Agent on every request - it has no API key mechanism,
// this is how they ask requesters to self-identify instead. See https://www.weather.gov/documentation/services-web-api
private const val NWS_USER_AGENT = "(Crewsync construction app, crewsync.support@example.com)"

// Browsers forbid scripts from setting the User-Agent header at all - Ktor's JS engine
// throws when asked to, instead of silently dropping it the way a raw fetch() call would.
// NWS doesn't actually hard-require the header (confirmed: requests without it still
// succeed), so on web this just degrades gracefully rather than aborting the whole
// weather fetch with an exception that fetchLocalWeather's catch-all then swallows.
private fun io.ktor.client.request.HttpRequestBuilder.trySetNwsUserAgent() {
    try {
        header("User-Agent", NWS_USER_AGENT)
    } catch (_: Throwable) {
    }
}

private const val GEOCODE_FUNCTION_URL =
    "https://us-central1-gen-lang-client-0438127279.cloudfunctions.net/geocode"

suspend fun fetchLocalWeather(address: String): LocalWeather? {
    if (address.isBlank()) return null
    return try {
        val coordinates = geocodeAddress(address) ?: return null
        val forecastUrl = fetchNwsForecastUrl(coordinates) ?: return null
        val periods = fetchNwsForecastPeriods(forecastUrl)
        periodsToWeather(periods)
    } catch (_: Exception) {
        null
    }
}

private data class Coordinates(val latitude: Double, val longitude: Double)

@Serializable
private data class GeocodeFunctionResponse(val lat: Double? = null, val lon: Double? = null)

// Addresses and NWS grid lookups don't change, so they're looked up once per run of the app.
// The wall screen refreshes the weather every 15 minutes; with these it goes straight to NWS and
// never calls our geocode Cloud Function again.
private val coordinateCache = mutableMapOf<String, Coordinates>()
private val pointsCache = mutableMapOf<Coordinates, NwsPointsProperties>()

private suspend fun geocodeAddress(address: String): Coordinates? {
    coordinateCache[address]?.let { return it }
    val response: GeocodeFunctionResponse = weatherHttpClient
        .get(GEOCODE_FUNCTION_URL) {
            parameter("address", address)
        }.body()
    val lat = response.lat ?: return null
    val lon = response.lon ?: return null
    return Coordinates(latitude = lat, longitude = lon).also { coordinateCache[address] = it }
}

@Serializable
private data class NwsPointsResponse(val properties: NwsPointsProperties)

@Serializable
private data class NwsPointsProperties(val forecast: String, val radarStation: String? = null, val observationStations: String? = null)

/** The NWS radar station that covers the address (e.g. KAPX for Bear Lake), for the Radar home card. */
suspend fun fetchRadarStation(address: String): String? {
    if (address.isBlank()) return null
    return try {
        val coordinates = geocodeAddress(address) ?: return null
        fetchNwsPoints(coordinates).radarStation?.takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }
}

private suspend fun fetchNwsPoints(coordinates: Coordinates): NwsPointsProperties {
    pointsCache[coordinates]?.let { return it }
    // NWS asks that coordinates be rounded to 4 decimal places.
    val lat = (kotlin.math.round(coordinates.latitude * 10000) / 10000)
    val lon = (kotlin.math.round(coordinates.longitude * 10000) / 10000)
    val response: NwsPointsResponse = weatherHttpClient
        .get("https://api.weather.gov/points/$lat,$lon") {
            trySetNwsUserAgent()
        }.body()
    return response.properties.also { pointsCache[coordinates] = it }
}

/** What a weather station near the job site is actually reading right now. */
data class CurrentConditions(val tempF: Int, val windMph: Int?, val conditions: String, val station: String)

@Serializable private data class NwsStationsResponse(val features: List<NwsStationFeature> = emptyList())
@Serializable private data class NwsStationFeature(val id: String, val properties: NwsStationProps? = null)
@Serializable private data class NwsStationProps(val stationIdentifier: String? = null)
@Serializable private data class NwsObservationResponse(val properties: NwsObservation? = null)
@Serializable private data class NwsObservation(
    val timestamp: String? = null,
    val textDescription: String? = null,
    val temperature: NwsValue? = null,
    val windSpeed: NwsValue? = null
)
@Serializable private data class NwsValue(val value: Double? = null)

private val stationsCache = mutableMapOf<String, List<NwsStationFeature>>()

/**
 * The latest reading from the nearest NWS station that has reported in the last 2½ hours (the
 * same rule the Daily Log's 7/noon/4 readings use), or null. Live data, not a forecast.
 */
suspend fun fetchCurrentConditions(address: String): CurrentConditions? {
    if (address.isBlank()) return null
    return try {
        val coordinates = geocodeAddress(address) ?: return null
        val stationsUrl = fetchNwsPoints(coordinates).observationStations ?: return null
        val stations = stationsCache[stationsUrl] ?: weatherHttpClient.get(stationsUrl) { trySetNwsUserAgent() }
            .body<NwsStationsResponse>().features.also { stationsCache[stationsUrl] = it }
        for (st in stations.take(3)) {
            val o = runCatching {
                weatherHttpClient.get("${st.id}/observations/latest") { trySetNwsUserAgent() }.body<NwsObservationResponse>().properties
            }.getOrNull() ?: continue
            val c = o.temperature?.value ?: continue
            val ageMin = o.timestamp?.let { runCatching { (kotlin.time.Clock.System.now() - kotlin.time.Instant.parse(it)).inWholeMinutes }.getOrNull() }
            if (ageMin != null && ageMin > 150) continue // station hasn't reported lately
            return CurrentConditions(
                tempF = kotlin.math.round(c * 9 / 5 + 32).toInt(),
                windMph = o.windSpeed?.value?.let { kotlin.math.round(it * 0.621371).toInt() },
                conditions = o.textDescription.orEmpty(),
                station = st.properties?.stationIdentifier.orEmpty()
            )
        }
        null
    } catch (_: Exception) {
        null
    }
}

private suspend fun fetchNwsForecastUrl(coordinates: Coordinates): String? = fetchNwsPoints(coordinates).forecast

@Serializable
private data class NwsForecastResponse(val properties: NwsForecastProperties)

@Serializable
private data class NwsForecastProperties(val periods: List<NwsPeriod> = emptyList())

@Serializable
private data class NwsPeriod(
    val temperature: Int,
    val isDaytime: Boolean,
    val shortForecast: String
)

private suspend fun fetchNwsForecastPeriods(forecastUrl: String): List<NwsPeriod> {
    val response: NwsForecastResponse = weatherHttpClient
        .get(forecastUrl) {
            trySetNwsUserAgent()
        }.body()
    return response.properties.periods
}

private fun periodsToWeather(periods: List<NwsPeriod>): LocalWeather? {
    val current = periods.firstOrNull() ?: return null
    val highPeriod = periods.firstOrNull { it.isDaytime }
    val lowPeriod = periods.firstOrNull { !it.isDaytime }
    return LocalWeather(
        currentTempF = current.temperature,
        shortForecast = current.shortForecast,
        highF = highPeriod?.temperature,
        lowF = lowPeriod?.temperature
    )
}
