package com.example.data

import com.example.data.remote.NominatimAddress
import com.example.data.remote.NominatimApi
import com.example.data.remote.NominatimResult
import com.example.data.remote.OverpassApi
import com.example.data.remote.OverpassElement
import com.example.data.remote.PhotonApi
import com.example.data.remote.PhotonFeature
import com.example.data.remote.PlacesNetworkClient
import com.example.model.LocalPlace
import com.example.model.PlaceCategory
import com.example.model.PlacesSearchResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class PlacesRepository(
    private val locationHelper: LocationHelper,
    private val nominatimApi: NominatimApi = PlacesNetworkClient.nominatimApi,
    private val overpassApi: OverpassApi = PlacesNetworkClient.overpassApi,
    private val photonApi: PhotonApi = PlacesNetworkClient.photonApi
) {
    private data class BoundingBox(
        val south: Double,
        val west: Double,
        val north: Double,
        val east: Double
    ) {
        fun toOverpassBbox(): String =
            String.format(Locale.US, "%.5f,%.5f,%.5f,%.5f", south, west, north, east)

        // Nominatim viewbox: left,top,right,bottom (minLon,maxLat,maxLon,minLat)
        fun toNominatimViewbox(): String =
            String.format(Locale.US, "%.5f,%.5f,%.5f,%.5f", west, north, east, south)

        // Photon bbox: minLon,minLat,maxLon,maxLat
        fun toPhotonBbox(): String =
            String.format(Locale.US, "%.5f,%.5f,%.5f,%.5f", west, south, east, north)
    }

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

            val bbox = computeBoundingBox(latitude, longitude, radiusMeters)

            // 1. Fast Overpass attempt (5s timeout, nw + bounding box)
            val overpassPlaces = tryOverpassSearch(bbox, latitude, longitude, areaLabel)

            // 2. Reliable Nominatim bounded tag search fallback if Overpass is busy/slow
            val rawPlaces = if (overpassPlaces.isNotEmpty()) {
                overpassPlaces
            } else {
                val nominatimPlaces = searchWithNominatimBounded(
                    bbox = bbox,
                    centerLat = latitude,
                    centerLon = longitude,
                    areaLabel = areaLabel
                )
                if (nominatimPlaces.isNotEmpty()) {
                    nominatimPlaces
                } else {
                    // 3. Third-tier Photon search fallback
                    searchWithPhoton(bbox, latitude, longitude, areaLabel)
                }
            }

            val maxAllowedDistance = radiusMeters * 1.18
            val seenKeys = HashSet<String>()
            val filtered = rawPlaces
                .filter { it.distanceMeters <= maxAllowedDistance }
                .filter { place ->
                    val dedupKey = "${place.name.lowercase(Locale.ROOT)}_${place.category.name}"
                    seenKeys.add(dedupKey)
                }
                .sortedBy { it.distanceMeters }

            Result.success(
                PlacesSearchResult(
                    areaLabel = areaLabel,
                    centerLat = latitude,
                    centerLon = longitude,
                    places = filtered
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(friendlyNetworkError(e), e))
        }
    }

    private fun computeBoundingBox(lat: Double, lon: Double, radiusMeters: Int): BoundingBox {
        val latDelta = radiusMeters / 111_320.0
        val cosLat = cos(Math.toRadians(lat)).coerceAtLeast(0.15)
        val lonDelta = radiusMeters / (111_320.0 * cosLat)
        return BoundingBox(
            south = (lat - latDelta).coerceIn(-89.9, 89.9),
            west = (lon - lonDelta).coerceIn(-179.9, 179.9),
            north = (lat + latDelta).coerceIn(-89.9, 89.9),
            east = (lon + lonDelta).coerceIn(-179.9, 179.9)
        )
    }

    private suspend fun tryOverpassSearch(
        bbox: BoundingBox,
        centerLat: Double,
        centerLon: Double,
        areaLabel: String
    ): List<LocalPlace> {
        val box = bbox.toOverpassBbox()
        val query = """
            [out:json][timeout:4];
            (
              nw["amenity"~"^(restaurant|cafe|fast_food|bakery|ice_cream|bar|pub|fuel|charging_station|marketplace)$"]($box);
              nw["tourism"~"^(attraction|museum|viewpoint|gallery|theme_park|zoo|aquarium|artwork)$"]($box);
              nw["historic"~"^(monument|memorial|castle|ruins)$"]($box);
              nw["leisure"~"^(park|nature_reserve|garden)$"]($box);
              nw["shop"~"^(supermarket|convenience|department_store|mall|gift|clothes|books|boutique|outdoor|hardware|pharmacy|souvenir)$"]($box);
            );
            out center 180;
        """.trimIndent()

        return try {
            val response = overpassApi.queryPlaces("https://overpass-api.de/api/interpreter", query)
            response.elements.mapNotNull { element ->
                mapElementToLocalPlace(element, centerLat, centerLon, areaLabel)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    private suspend fun searchWithNominatimBounded(
        bbox: BoundingBox,
        centerLat: Double,
        centerLon: Double,
        areaLabel: String
    ): List<LocalPlace> {
        val viewbox = bbox.toNominatimViewbox()
        val tagQueries: List<Pair<String, PlaceCategory>> = listOf(
            "[amenity=restaurant]" to PlaceCategory.RESTAURANT,
            "[amenity=cafe]" to PlaceCategory.RESTAURANT,
            "[amenity=fuel]" to PlaceCategory.GAS_STATION,
            "[amenity=charging_station]" to PlaceCategory.GAS_STATION,
            "[tourism=attraction]" to PlaceCategory.ATTRACTION,
            "[tourism=museum]" to PlaceCategory.ATTRACTION,
            "[leisure=park]" to PlaceCategory.ATTRACTION,
            "[shop=supermarket]" to PlaceCategory.STORE,
            "[shop=convenience]" to PlaceCategory.STORE,
            "[shop=department_store]" to PlaceCategory.STORE
        )

        val collected = mutableListOf<LocalPlace>()
        var lastError: Exception? = null
        var anySuccess = false

        for ((index, entry) in tagQueries.withIndex()) {
            val (tagQuery, category) = entry
            if (index > 0) delay(120)
            try {
                val hits = nominatimApi.searchBounded(
                    query = tagQuery,
                    viewbox = viewbox,
                    limit = 20
                )
                anySuccess = true
                hits.mapNotNullTo(collected) { hit ->
                    mapNominatimHitToLocalPlace(hit, category, centerLat, centerLon, areaLabel)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }

        if (!anySuccess && lastError != null) {
            throw lastError
        }
        return collected
    }

    private suspend fun searchWithPhoton(
        bbox: BoundingBox,
        centerLat: Double,
        centerLon: Double,
        areaLabel: String
    ): List<LocalPlace> {
        val box = bbox.toPhotonBbox()
        val keywordQueries = listOf(
            "restaurant" to PlaceCategory.RESTAURANT,
            "gas station" to PlaceCategory.GAS_STATION,
            "museum" to PlaceCategory.ATTRACTION,
            "supermarket" to PlaceCategory.STORE
        )

        val collected = mutableListOf<LocalPlace>()
        for ((keyword, defaultCategory) in keywordQueries) {
            try {
                val response = photonApi.searchPlaces(
                    query = keyword,
                    lat = centerLat,
                    lon = centerLon,
                    bbox = box,
                    limit = 20
                )
                response.features.mapNotNullTo(collected) { feature ->
                    mapPhotonFeatureToLocalPlace(feature, defaultCategory, centerLat, centerLon, areaLabel)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Continue trying remaining categories
            }
        }
        return collected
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

    private fun mapNominatimHitToLocalPlace(
        hit: NominatimResult,
        fallbackCategory: PlaceCategory,
        centerLat: Double,
        centerLon: Double,
        areaLabel: String
    ): LocalPlace? {
        val name = hit.name?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val lat = hit.lat.toDoubleOrNull() ?: return null
        val lon = hit.lon.toDoubleOrNull() ?: return null

        val extra = hit.extratags.orEmpty()
        val rawSub = extra["cuisine"]?.split(";", ",")?.firstOrNull()?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: extra["brand"]?.trim()?.takeIf { it.isNotBlank() }
            ?: hit.type?.takeIf { it.isNotBlank() }
            ?: fallbackCategory.displayName

        val osmType = hit.osmType?.takeIf { it.isNotBlank() } ?: "node"
        val osmId = hit.osmId ?: name.hashCode().toLong()
        val address = formatNominatimAddress(hit.address, areaLabel)

        return LocalPlace(
            placeKey = "osm_${osmType}_$osmId",
            name = name,
            category = fallbackCategory,
            subCategory = prettifyTag(rawSub),
            address = address,
            latitude = lat,
            longitude = lon,
            phone = (extra["phone"] ?: extra["contact:phone"]).orEmpty().trim(),
            website = (extra["website"] ?: extra["contact:website"]).orEmpty().trim(),
            openingHours = extra["opening_hours"].orEmpty().trim(),
            distanceMeters = haversineMeters(centerLat, centerLon, lat, lon),
            areaLabel = areaLabel
        )
    }

    private fun mapPhotonFeatureToLocalPlace(
        feature: PhotonFeature,
        fallbackCategory: PlaceCategory,
        centerLat: Double,
        centerLon: Double,
        areaLabel: String
    ): LocalPlace? {
        val props = feature.properties ?: return null
        val coords = feature.geometry?.coordinates ?: return null
        if (coords.size < 2) return null
        val lon = coords[0]
        val lat = coords[1]
        val name = props.name?.trim()?.takeIf { it.isNotBlank() } ?: return null

        val osmKey = props.osmKey.orEmpty()
        val osmValue = props.osmValue.orEmpty()
        val category = classifyKeyValue(osmKey, osmValue) ?: fallbackCategory
        val sub = osmValue.ifBlank { category.displayName }

        val streetLine = listOfNotNull(props.housenumber, props.street).joinToString(" ").trim()
        val address = listOfNotNull(
            streetLine.takeIf { it.isNotBlank() },
            props.city?.takeIf { it.isNotBlank() },
            props.state?.takeIf { it.isNotBlank() },
            props.postcode?.takeIf { it.isNotBlank() }
        ).ifEmpty { listOf(areaLabel) }.joinToString(", ")

        val osmType = props.osmType?.lowercase(Locale.ROOT) ?: "n"
        val osmId = props.osmId ?: name.hashCode().toLong()

        return LocalPlace(
            placeKey = "osm_${osmType}_$osmId",
            name = name,
            category = category,
            subCategory = prettifyTag(sub),
            address = address,
            latitude = lat,
            longitude = lon,
            distanceMeters = haversineMeters(centerLat, centerLon, lat, lon),
            areaLabel = areaLabel
        )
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

    private fun classifyKeyValue(key: String, value: String): PlaceCategory? {
        return when {
            key == "amenity" && value in listOf("fuel", "charging_station") -> PlaceCategory.GAS_STATION
            key == "amenity" && value in listOf("restaurant", "cafe", "fast_food", "bakery", "ice_cream", "bar", "pub") ->
                PlaceCategory.RESTAURANT
            key == "tourism" || key == "historic" ||
                (key == "leisure" && value in listOf("park", "nature_reserve", "garden")) ->
                PlaceCategory.ATTRACTION
            key == "shop" || (key == "amenity" && value == "marketplace") -> PlaceCategory.STORE
            else -> null
        }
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

    private fun formatNominatimAddress(addr: NominatimAddress?, fallbackArea: String): String {
        if (addr == null) return fallbackArea
        val streetLine = listOfNotNull(addr.houseNumber?.trim(), addr.road?.trim())
            .joinToString(" ")
            .trim()
        val locality = (addr.city ?: addr.town ?: addr.village ?: addr.municipality)?.trim()
        val state = addr.state?.trim()
        val zip = addr.postcode?.trim()
        val parts = listOfNotNull(
            streetLine.takeIf { it.isNotBlank() },
            locality?.takeIf { it.isNotBlank() },
            state?.takeIf { it.isNotBlank() },
            zip?.takeIf { it.isNotBlank() }
        )
        return if (parts.isNotEmpty()) parts.joinToString(", ") else fallbackArea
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
