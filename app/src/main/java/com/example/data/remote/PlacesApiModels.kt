package com.example.data.remote

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class NominatimAddress(
    @Json(name = "house_number") val houseNumber: String? = null,
    val road: String? = null,
    val city: String? = null,
    val town: String? = null,
    val village: String? = null,
    val municipality: String? = null,
    val county: String? = null,
    val state: String? = null,
    val postcode: String? = null,
    val country: String? = null
)

@JsonClass(generateAdapter = true)
data class NominatimResult(
    @Json(name = "osm_type") val osmType: String? = null,
    @Json(name = "osm_id") val osmId: Long? = null,
    val lat: String = "",
    val lon: String = "",
    val name: String? = null,
    @Json(name = "class") val osmClass: String? = null,
    val type: String? = null,
    @Json(name = "display_name") val displayName: String? = null,
    val address: NominatimAddress? = null,
    val extratags: Map<String, String>? = null
)

@JsonClass(generateAdapter = true)
data class OverpassResponse(
    val elements: List<OverpassElement> = emptyList()
)

@JsonClass(generateAdapter = true)
data class OverpassElement(
    val type: String = "",
    val id: Long = 0L,
    val lat: Double? = null,
    val lon: Double? = null,
    val center: OverpassCenter? = null,
    val tags: Map<String, String>? = null
)

@JsonClass(generateAdapter = true)
data class OverpassCenter(
    val lat: Double = 0.0,
    val lon: Double = 0.0
)

@JsonClass(generateAdapter = true)
data class PhotonResponse(
    val features: List<PhotonFeature> = emptyList()
)

@JsonClass(generateAdapter = true)
data class PhotonFeature(
    val properties: PhotonProperties? = null,
    val geometry: PhotonGeometry? = null
)

@JsonClass(generateAdapter = true)
data class PhotonProperties(
    @Json(name = "osm_type") val osmType: String? = null,
    @Json(name = "osm_id") val osmId: Long? = null,
    @Json(name = "osm_key") val osmKey: String? = null,
    @Json(name = "osm_value") val osmValue: String? = null,
    val name: String? = null,
    val housenumber: String? = null,
    val street: String? = null,
    val city: String? = null,
    val state: String? = null,
    val postcode: String? = null
)

@JsonClass(generateAdapter = true)
data class PhotonGeometry(
    val coordinates: List<Double> = emptyList()
)
