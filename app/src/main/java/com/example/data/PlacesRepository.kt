package com.example.data

import com.example.data.remote.NominatimApi
import com.example.data.remote.NominatimResult
import com.example.data.remote.OverpassApi
import com.example.data.remote.OverpassElement
import com.example.data.remote.PlacesNetworkClient
import com.example.model.LocalPlace
import com.example.model.PlaceCategory
import com.example.model.PlacesSearchResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class PlacesRepository(
    private val locationHelper: LocationHelper,
    private val nominatimApi: NominatimApi = PlacesNetworkClient.nominatimApi,
    private val overpassApi: OverpassApi = PlacesNetworkClient.overpassApi
) {
    suspend fun searchByZipCode(zipInput: String, radiusMeters: Int): Result<PlacesSearchResult> {
        val cleanedZip = zipInput.trim()
        if (cleanedZip.isBlank()) {
            return Result.failure(IllegalArgumentException("Please enter a valid zip or postal code."))
        }

        return try {
            val resolved = resolveZipCode(cleanedZip)
                ?: return Result.failure(
                    IllegalStateException("Could not find coordinates for \"$cleanedZip\". Try a 5-digit US zip code or city + postal code.")
                )
            val (coords, label) = resolved
            searchByCoordinates(
                latitude = coords.latitude,
                longitude = coords.longitude,
                radiusMeters = radiusMeters,
                areaLabelOverride = label
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(friendlyNetworkError(e), e))
        }
    }

    suspend fun searchByCurrentLocation(radiusMeters: Int): Result<PlacesSearchResult> {
        return try {
            val coords = locationHelper.getCurrentCoordinates()
                ?: return Result.failure(
                    IllegalStateException("Unable to obtain GPS fix. Make sure location is turned on or search by zip code.")
                )
            searchByCoordinates(
                latitude = coords.latitude,
                longitude = coords.longitude,
                radiusMeters = radiusMeters,
                areaLabelOverride = null
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(friendlyNetworkError(e), e))
        }
    }

    suspend fun searchByCoordinates(
        latitude: Double,
        longitude: Double,
        radiusMeters: Int,
        areaLabelOverride: String? = null
    ): Result<PlacesSearchResult> = withContext(Dispatchers.IO) {
        try {
            val areaLabel = areaLabelOverride?.takeIf { it.isNotBlank() }
                ?: resolveAreaLabel(latitude, longitude)

            val query = buildOverpassQuery(latitude, longitude, radiusMeters)
            val response = fetchOverpassWithFallback(query)

            val seenKeys = HashSet<String>()
            val places = response.elements.mapNotNull { element ->
                mapElementToLocalPlace(
                    element = element,
                    centerLat = latitude,
                    centerLon = longitude,
                    areaLabel = areaLabel
                )
            }.filter { place ->
                val dedupKey = "${place.name.lowercase(Locale.ROOT)}_${place.category.name}"
                seenKeys.add(dedupKey)
            }.sortedBy { it.distanceMeters }

            Result.success(
                PlacesSearchResult(
                    areaLabel = areaLabel,
                    centerLat = latitude,
                    centerLon = longitude,
                    places = places
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(friendlyNetworkError(e), e))
        }
    }

    private suspend fun resolveZipCode(zip: String): Pair<Coordinates, String>? =
        withContext(Dispatchers.IO) {
            try {
                val postalHits = nominatimApi.searchByPostalCode(postalCode = zip)
                val firstPostal = postalHits.firstOrNull()
                if (firstPostal != null) {
                    val lat = firstPostal.lat.toDoubleOrNull()
                    val lon = firstPostal.lon.toDoubleOrNull()
                    if (lat != null && lon != null) {
                        return@withContext Coordinates(lat, lon) to formatNominatimLabel(firstPostal, zip)
                    }
                }
                val queryHits = nominatimApi.searchByQuery(query = zip)
                val firstQuery = queryHits.firstOrNull()
                if (firstQuery != null) {
                    val lat = firstQuery.lat.toDoubleOrNull()
                    val lon = firstQuery.lon.toDoubleOrNull()
                    if (lat != null && lon != null) {
                        return@withContext Coordinates(lat, lon) to formatNominatimLabel(firstQuery, zip)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Fall through to Android Geocoder fallback
            }
            locationHelper.geocodeWithAndroid(zip)
        }

    private suspend fun resolveAreaLabel(lat: Double, lon: Double): String {
        val androidLabel = locationHelper.reverseGeocodeWithAndroid(lat, lon)
        if (!androidLabel.isNullOrBlank()) return androidLabel

        return try {
            val res = nominatimApi.reverse(lat = lat, lon = lon)
            formatNominatimLabel(res, String.format(Locale.US, "%.3f, %.3f", lat, lon))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            String.format(Locale.US, "%.3f, %.3f", lat, lon)
        }
    }

    private fun formatNominatimLabel(result: NominatimResult, fallback: String): String {
        val addr = result.address
        if (addr != null) {
            val locality = addr.city ?: addr.town ?: addr.village ?: addr.municipality ?: addr.county
            val state = addr.state
            val postcode = addr.postcode
            val parts = listOfNotNull(
                locality?.takeIf { it.isNotBlank() },
                state?.takeIf { it.isNotBlank() },
                postcode?.takeIf { it.isNotBlank() }
            )
            if (parts.isNotEmpty()) return parts.joinToString(", ")
        }
        return result.displayName?.split(",")?.take(2)?.joinToString(",")?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: fallback
    }

    private suspend fun fetchOverpassWithFallback(query: String) =
        try {
            overpassApi.queryPlaces("https://overpass-api.de/api/interpreter", query)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            overpassApi.queryPlaces("https://overpass.kumi.systems/api/interpreter", query)
        }

    private fun buildOverpassQuery(lat: Double, lon: Double, radiusMeters: Int): String {
        return """
            [out:json][timeout:20];
            (
              nwr["amenity"~"^(restaurant|cafe|fast_food|bakery|ice_cream|bar|pub)$"](around:$radiusMeters,$lat,$lon);
              nwr["amenity"~"^(fuel|charging_station)$"](around:$radiusMeters,$lat,$lon);
              nwr["tourism"~"^(attraction|museum|viewpoint|gallery|theme_park|zoo|aquarium|artwork)$"](around:$radiusMeters,$lat,$lon);
              nwr["historic"~"^(monument|memorial|castle|ruins)$"](around:$radiusMeters,$lat,$lon);
              nwr["leisure"~"^(park|nature_reserve|garden)$"](around:$radiusMeters,$lat,$lon);
              nwr["shop"~"^(supermarket|convenience|department_store|mall|gift|clothes|books|boutique|outdoor|hardware|pharmacy|souvenir)$"](around:$radiusMeters,$lat,$lon);
              nwr["amenity"="marketplace"](around:$radiusMeters,$lat,$lon);
            );
            out center 180;
        """.trimIndent()
    }

    private fun mapElementToLocalPlace(
        element: OverpassElement,
        centerLat: Double,
        centerLon: Double,
        areaLabel: String
    ): LocalPlace? {
        val tags = element.tags ?: return null
        val name = tags["name"]?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val lat = element.lat ?: element.center?.lat ?: return null
        val lon = element.lon ?: element.center?.lon ?: return null

        val (category, subCategory) = classifyPlace(tags) ?: return null
        val address = formatOsmAddress(tags, areaLabel)
        val phone = (tags["phone"] ?: tags["contact:phone"]).orEmpty().trim()
        val website = (tags["website"] ?: tags["contact:website"]).orEmpty().trim()
        val hours = tags["opening_hours"].orEmpty().trim()
        val dist = haversineMeters(centerLat, centerLon, lat, lon)

        return LocalPlace(
            placeKey = "osm_${element.type}_${element.id}",
            name = name,
            category = category,
            subCategory = subCategory,
            address = address,
            latitude = lat,
            longitude = lon,
            phone = phone,
            website = website,
            openingHours = hours,
            distanceMeters = dist,
            areaLabel = areaLabel
        )
    }

    private fun classifyPlace(tags: Map<String, String>): Pair<PlaceCategory, String>? {
        val amenity = tags["amenity"]
        val tourism = tags["tourism"]
        val historic = tags["historic"]
        val leisure = tags["leisure"]
        val shop = tags["shop"]

        return when {
            amenity in listOf("fuel", "charging_station") -> {
                val sub = when {
                    amenity == "charging_station" -> "EV Charging"
                    !tags["brand"].isNullOrBlank() -> tags["brand"]!!
                    else -> "Fuel Station"
                }
                PlaceCategory.GAS_STATION to prettifyTag(sub)
            }

            amenity in listOf("restaurant", "cafe", "fast_food", "bakery", "ice_cream", "bar", "pub") -> {
                val cuisine = tags["cuisine"]?.split(";", ",")?.firstOrNull()?.trim()
                val sub = cuisine?.takeIf { it.isNotBlank() } ?: amenity.orEmpty()
                PlaceCategory.RESTAURANT to prettifyTag(sub)
            }

            !tourism.isNullOrBlank() || !historic.isNullOrBlank() ||
                leisure in listOf("park", "nature_reserve", "garden") -> {
                val sub = tourism ?: historic ?: leisure ?: "Attraction"
                PlaceCategory.ATTRACTION to prettifyTag(sub)
            }

            !shop.isNullOrBlank() || amenity == "marketplace" -> {
                val sub = shop ?: "Marketplace"
                PlaceCategory.STORE to prettifyTag(sub)
            }

            else -> null
        }
    }

    private fun formatOsmAddress(tags: Map<String, String>, fallbackArea: String): String {
        val house = tags["addr:housenumber"]?.trim()
        val street = tags["addr:street"]?.trim()
        val streetLine = listOfNotNull(house, street).joinToString(" ").trim()
        val city = tags["addr:city"]?.trim()
        val state = tags["addr:state"]?.trim()
        val zip = tags["addr:postcode"]?.trim()

        val parts = listOfNotNull(
            streetLine.takeIf { it.isNotBlank() },
            city?.takeIf { it.isNotBlank() },
            state?.takeIf { it.isNotBlank() },
            zip?.takeIf { it.isNotBlank() }
        )
        return if (parts.isNotEmpty()) parts.joinToString(", ") else fallbackArea
    }

    private fun prettifyTag(raw: String): String {
        return raw.replace("_", " ")
            .trim()
            .split(" ")
            .filter { it.isNotBlank() }
            .joinToString(" ") { word ->
                word.replaceFirstChar { ch ->
                    if (ch.isLowerCase()) ch.titlecase(Locale.getDefault()) else ch.toString()
                }
            }
    }

    private fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val earthRadius = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return earthRadius * c
    }

    private fun friendlyNetworkError(e: Exception): String {
        return when {
            e.message?.contains("Unable to resolve host", ignoreCase = true) == true ->
                "No internet connection. Please check your network and try again."
            e.message?.contains("timeout", ignoreCase = true) == true ->
                "The places directory took too long to respond. Please try again."
            else -> e.localizedMessage ?: "Failed to load local places. Please try again."
        }
    }
}
