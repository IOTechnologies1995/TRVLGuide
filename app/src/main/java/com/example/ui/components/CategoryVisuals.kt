package com.example.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Attractions
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.model.PlaceCategory
import com.example.ui.theme.CategoryAttractionTint
import com.example.ui.theme.CategoryGasTint
import com.example.ui.theme.CategoryRestaurantTint
import com.example.ui.theme.CategoryStoreTint
import java.util.Locale

fun PlaceCategory.icon(): ImageVector = when (this) {
    PlaceCategory.RESTAURANT -> Icons.Rounded.Restaurant
    PlaceCategory.GAS_STATION -> Icons.Rounded.LocalGasStation
    PlaceCategory.ATTRACTION -> Icons.Rounded.Attractions
    PlaceCategory.STORE -> Icons.Rounded.Storefront
}

fun PlaceCategory.accentColor(): Color = when (this) {
    PlaceCategory.RESTAURANT -> CategoryRestaurantTint
    PlaceCategory.GAS_STATION -> CategoryGasTint
    PlaceCategory.ATTRACTION -> CategoryAttractionTint
    PlaceCategory.STORE -> CategoryStoreTint
}

fun PlaceCategory.singularLabel(): String = when (this) {
    PlaceCategory.RESTAURANT -> "Restaurant"
    PlaceCategory.GAS_STATION -> "Gas Station"
    PlaceCategory.ATTRACTION -> "Attraction"
    PlaceCategory.STORE -> "Store"
}

fun formatDistanceMiles(meters: Double): String {
    val miles = meters / 1609.344
    return when {
        miles < 0.1 -> "${meters.toInt().coerceAtLeast(1)} m"
        miles < 10.0 -> String.format(Locale.US, "%.1f mi", miles)
        else -> String.format(Locale.US, "%.0f mi", miles)
    }
}

fun openInMaps(context: Context, latitude: Double, longitude: Double, label: String) {
    val encodedLabel = Uri.encode(label)
    val geoUri = Uri.parse("geo:$latitude,$longitude?q=$latitude,$longitude($encodedLabel)")
    val mapIntent = Intent(Intent.ACTION_VIEW, geoUri)
    try {
        context.startActivity(mapIntent)
    } catch (_: Exception) {
        val webUri = Uri.parse("https://www.openstreetmap.org/?mlat=$latitude&mlon=$longitude#map=16/$latitude/$longitude")
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, webUri)) }
    }
}

fun dialPhoneNumber(context: Context, phone: String) {
    val clean = phone.trim()
    if (clean.isEmpty()) return
    val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$clean"))
    runCatching { context.startActivity(intent) }
}

fun openExternalWebsite(context: Context, url: String) {
    val normalized = if (url.startsWith("http://") || url.startsWith("https://")) {
        url
    } else {
        "https://$url"
    }
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(normalized))
    runCatching { context.startActivity(intent) }
}
