package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties

enum class PlaceCategory(val displayName: String) {
    RESTAURANT("Restaurants"),
    GAS_STATION("Gas Stations"),
    ATTRACTION("Attractions"),
    STORE("Stores");

    companion object {
        fun fromRaw(raw: String): PlaceCategory {
            return entries.firstOrNull { it.name == raw } ?: ATTRACTION
        }
    }
}

enum class SearchRadiusOption(val meters: Int, val label: String) {
    TWO_MILES(3200, "2 mi"),
    FIVE_MILES(8000, "5 mi"),
    TEN_MILES(16000, "10 mi")
}

data class LocalPlace(
    val placeKey: String,
    val name: String,
    val category: PlaceCategory,
    val subCategory: String,
    val address: String,
    val latitude: Double,
    val longitude: Double,
    val phone: String = "",
    val website: String = "",
    val openingHours: String = "",
    val distanceMeters: Double = 0.0,
    val areaLabel: String = ""
)

data class PlacesSearchResult(
    val areaLabel: String,
    val centerLat: Double,
    val centerLon: Double,
    val places: List<LocalPlace>
)

@Keep
@IgnoreExtraProperties
data class ItineraryStop(
    @DocumentId val id: String = "",
    val userId: String = "",
    val placeKey: String = "",
    val name: String = "",
    val category: String = PlaceCategory.RESTAURANT.name,
    val subCategory: String = "",
    val address: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val phone: String = "",
    val website: String = "",
    val openingHours: String = "",
    val areaLabel: String = "",
    val notes: String = "",
    val dayLabel: String = "Day 1",
    val visited: Boolean = false,
    @com.google.firebase.firestore.ServerTimestamp val createdAt: Timestamp? = null,
    @com.google.firebase.firestore.ServerTimestamp val updatedAt: Timestamp? = null
) {
    val placeCategory: PlaceCategory
        get() = PlaceCategory.fromRaw(category)

    companion object {
        val TRIP_DAY_OPTIONS = listOf("Day 1", "Day 2", "Day 3", "Day 4", "Flexible")

        fun sanitizeDocId(placeKey: String): String {
            val cleaned = placeKey.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
                .take(128)
            return cleaned.ifBlank { "stop_${System.currentTimeMillis()}" }
        }

        fun toCreateMap(
            uid: String,
            place: LocalPlace,
            dayLabel: String,
            notes: String
        ): Map<String, Any> {
            return mapOf(
                "userId" to uid.take(128),
                "placeKey" to sanitizeDocId(place.placeKey),
                "name" to place.name.trim().ifBlank { "Saved Place" }.take(160),
                "category" to place.category.name,
                "subCategory" to place.subCategory.trim().take(100),
                "address" to place.address.trim().take(240),
                "latitude" to place.latitude.coerceIn(-90.0, 90.0),
                "longitude" to place.longitude.coerceIn(-180.0, 180.0),
                "phone" to place.phone.trim().take(60),
                "website" to place.website.trim().take(300),
                "openingHours" to place.openingHours.trim().take(200),
                "areaLabel" to place.areaLabel.trim().take(120),
                "notes" to notes.trim().take(500),
                "dayLabel" to dayLabel.trim().ifBlank { "Day 1" }.take(40),
                "visited" to false,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        }
    }
}
