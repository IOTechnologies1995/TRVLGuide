package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Directions
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.model.ItineraryStop
import com.example.model.LocalPlace
import com.example.model.PlaceCategory
import com.example.model.SearchRadiusOption
import com.example.ui.ExploreUiState
import com.example.ui.components.PlaceDetailSheet
import com.example.ui.components.accentColor
import com.example.ui.components.formatDistanceMiles
import com.example.ui.components.icon
import com.example.ui.components.openInMaps
import com.example.ui.components.singularLabel

@Composable
fun ExploreScreen(
    exploreState: ExploreUiState,
    savedStops: List<ItineraryStop>,
    onZipInputChange: (String) -> Unit,
    onSearchZip: () -> Unit,
    onSearchGps: () -> Unit,
    onRadiusSelected: (SearchRadiusOption) -> Unit,
    onCategorySelected: (PlaceCategory?) -> Unit,
    onKeywordFilterChange: (String) -> Unit,
    onToggleSavePlace: (LocalPlace, String?) -> Unit,
    onSavePlaceWithDetails: (LocalPlace, String, String) -> Unit,
    onRemoveStop: (String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    var permissionDeniedBanner by remember { mutableStateOf(false) }
    var selectedPlaceForSheet by remember { mutableStateOf<LocalPlace?>(null) }

    val savedByPlaceKey = remember(savedStops) {
        savedStops.associateBy { it.placeKey }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            permissionDeniedBanner = false
            onSearchGps()
        } else {
            permissionDeniedBanner = true
        }
    }

    fun triggerGpsSearch() {
        val fineGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (fineGranted || coarseGranted) {
            permissionDeniedBanner = false
            onSearchGps()
        } else {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    val categoryCounts = remember(exploreState.places) {
        PlaceCategory.entries.associateWith { cat ->
            exploreState.places.count { it.category == cat }
        }
    }

    val filteredPlaces = remember(
        exploreState.places,
        exploreState.selectedCategory,
        exploreState.keywordFilter
    ) {
        val kw = exploreState.keywordFilter.trim()
        exploreState.places.filter { place ->
            val matchesCat = exploreState.selectedCategory == null || place.category == exploreState.selectedCategory
            val matchesKw = kw.isBlank() ||
                place.name.contains(kw, ignoreCase = true) ||
                place.subCategory.contains(kw, ignoreCase = true) ||
                place.address.contains(kw, ignoreCase = true)
            matchesCat && matchesKw
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .align(Alignment.TopCenter),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Compact Scenic Header Banner
            item(key = "header_banner") {
                Card(
                    shape = MaterialTheme.shapes.large,
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(modifier = Modifier.height(126.dp)) {
                        Image(
                            painter = painterResource(id = R.drawable.img_hero_travel),
                            contentDescription = stringResource(R.string.cd_hero_banner),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(
                                            Color(0xD90A2E35),
                                            Color(0x660A2E35)
                                        )
                                    )
                                )
                        )
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(16.dp)
                        ) {
                            Text(
                                text = if (exploreState.activeAreaLabel.isNotBlank()) {
                                    exploreState.activeAreaLabel
                                } else {
                                    stringResource(R.string.explore_initial_title)
                                },
                                style = MaterialTheme.typography.headlineSmall,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = if (exploreState.isFromGps) Icons.Rounded.MyLocation else Icons.Rounded.LocationOn,
                                    contentDescription = null,
                                    tint = Color(0xFFFFB59E),
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = when {
                                        exploreState.activeAreaLabel.isNotBlank() && exploreState.isFromGps ->
                                            "Precise GPS • ${exploreState.places.size} local spots found"
                                        exploreState.activeAreaLabel.isNotBlank() ->
                                            "Zip Search • ${exploreState.places.size} local spots found"
                                        else -> "Restaurants, Gas Stations, Attractions & Stores"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.92f)
                                )
                            }
                        }
                    }
                }
            }

            // Location / Zip Code Search Controls
            item(key = "location_controls") {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = exploreState.zipInput,
                            onValueChange = onZipInputChange,
                            label = { Text(stringResource(R.string.zip_hint)) },
                            singleLine = true,
                            leadingIcon = {
                                Icon(Icons.Rounded.Search, contentDescription = null)
                            },
                            trailingIcon = {
                                if (exploreState.zipInput.isNotEmpty()) {
                                    IconButton(onClick = { onZipInputChange("") }) {
                                        Icon(
                                            imageVector = Icons.Rounded.Clear,
                                            contentDescription = stringResource(R.string.cd_clear_search)
                                        )
                                    }
                                }
                            },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    keyboard?.hide()
                                    onSearchZip()
                                }
                            ),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("zip_code_input")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    keyboard?.hide()
                                    onSearchZip()
                                },
                                enabled = !exploreState.isSearching,
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("zip_search_button")
                            ) {
                                Text(stringResource(R.string.search_button))
                            }

                            OutlinedButton(
                                onClick = {
                                    keyboard?.hide()
                                    triggerGpsSearch()
                                },
                                enabled = !exploreState.isSearching,
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("use_gps_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MyLocation,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.use_my_location))
                            }
                        }

                        // Radius selector
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Radius:",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            SearchRadiusOption.entries.forEach { option ->
                                FilterChip(
                                    selected = exploreState.radiusOption == option,
                                    onClick = { onRadiusSelected(option) },
                                    label = { Text(option.label) },
                                    modifier = Modifier.testTag("radius_chip_${option.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            }

            // Permission Denied Banner
            item(key = "permission_banner") {
                AnimatedVisibility(visible = permissionDeniedBanner) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.location_permission_denied),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }

            // Loading bar
            if (exploreState.isSearching) {
                item(key = "loading_indicator") {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                        )
                        Text(
                            text = "Discovering nearby restaurants, gas stations, attractions & stores…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Error Banner
            if (!exploreState.errorMessage.isNullOrBlank()) {
                item(key = "error_banner") {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = exploreState.errorMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = {
                                    if (exploreState.isFromGps) triggerGpsSearch() else onSearchZip()
                                }
                            ) {
                                Text(stringResource(R.string.retry))
                            }
                        }
                    }
                }
            }

            // Category Filter Chips & Keyword Search (once searched or places loaded)
            if (exploreState.places.isNotEmpty()) {
                item(key = "category_filters") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = exploreState.selectedCategory == null,
                                onClick = { onCategorySelected(null) },
                                label = { Text("All (${exploreState.places.size})") },
                                modifier = Modifier.testTag("category_chip_all")
                            )
                            PlaceCategory.entries.forEach { cat ->
                                val count = categoryCounts[cat] ?: 0
                                val accent = cat.accentColor()
                                FilterChip(
                                    selected = exploreState.selectedCategory == cat,
                                    onClick = { onCategorySelected(cat) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = cat.icon(),
                                            contentDescription = null,
                                            tint = if (exploreState.selectedCategory == cat) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                accent
                                            },
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    label = { Text("${cat.displayName} ($count)") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = accent.copy(alpha = 0.16f),
                                        selectedLabelColor = MaterialTheme.colorScheme.onSurface
                                    ),
                                    modifier = Modifier.testTag("category_chip_${cat.name.lowercase()}")
                                )
                            }
                        }

                        OutlinedTextField(
                            value = exploreState.keywordFilter,
                            onValueChange = onKeywordFilterChange,
                            placeholder = { Text(stringResource(R.string.filter_places_hint)) },
                            singleLine = true,
                            leadingIcon = {
                                Icon(Icons.Rounded.Search, contentDescription = null)
                            },
                            trailingIcon = {
                                if (exploreState.keywordFilter.isNotEmpty()) {
                                    IconButton(onClick = { onKeywordFilterChange("") }) {
                                        Icon(
                                            imageVector = Icons.Rounded.Clear,
                                            contentDescription = stringResource(R.string.cd_clear_search)
                                        )
                                    }
                                }
                            },
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("keyword_filter_input")
                        )
                    }
                }
            }

            // Initial welcome empty state OR no results state
            if (!exploreState.isSearching && !exploreState.hasSearchedOnce) {
                item(key = "initial_empty_state") {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Explore,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                            Text(
                                text = stringResource(R.string.explore_initial_title),
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = stringResource(R.string.explore_initial_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else if (!exploreState.isSearching && exploreState.hasSearchedOnce && filteredPlaces.isEmpty() && exploreState.errorMessage == null) {
                item(key = "no_results_state") {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "No matching places found",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = if (exploreState.places.isEmpty()) {
                                    "Try expanding your search radius to 10 mi or searching a nearby city zip code."
                                } else {
                                    "Try clearing your keyword filter or switching back to All categories."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Place Cards
            items(
                items = filteredPlaces,
                key = { it.placeKey }
            ) { place ->
                val savedStop = savedByPlaceKey[ItineraryStop.sanitizeDocId(place.placeKey)]
                PlaceResultCard(
                    place = place,
                    isSaved = savedStop != null,
                    onCardClick = { selectedPlaceForSheet = place },
                    onToggleSave = { onToggleSavePlace(place, savedStop?.id) },
                    onDirectionsClick = {
                        openInMaps(context, place.latitude, place.longitude, place.name)
                    }
                )
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    selectedPlaceForSheet?.let { place ->
        val existingStop = savedByPlaceKey[ItineraryStop.sanitizeDocId(place.placeKey)]
        PlaceDetailSheet(
            place = place,
            existingStop = existingStop,
            onDismiss = { selectedPlaceForSheet = null },
            onSaveWithDetails = { dayLabel, notes ->
                onSavePlaceWithDetails(place, dayLabel, notes)
            },
            onRemoveFromItinerary = { stopId ->
                onRemoveStop(stopId, place.name)
            }
        )
    }
}

@Composable
private fun PlaceResultCard(
    place: LocalPlace,
    isSaved: Boolean,
    onCardClick: () -> Unit,
    onToggleSave: () -> Unit,
    onDirectionsClick: () -> Unit
) {
    val accent = place.category.accentColor()

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
        ),
        border = BorderStroke(
            width = if (isSaved) 1.5.dp else 1.dp,
            color = if (isSaved) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = onCardClick)
            .testTag("place_card_${place.placeKey}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(accent.copy(alpha = 0.13f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = place.category.icon(),
                    contentDescription = place.category.singularLabel(),
                    tint = accent,
                    modifier = Modifier.size(24.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = accent.copy(alpha = 0.12f)
                    ) {
                        Text(
                            text = place.subCategory,
                            style = MaterialTheme.typography.labelSmall,
                            color = accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = "• ${formatDistanceMiles(place.distanceMeters)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Text(
                    text = place.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = place.address,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                if (place.openingHours.isNotBlank()) {
                    Text(
                        text = "Hours: ${place.openingHours}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(
                    onClick = onToggleSave,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("save_place_button_${place.placeKey}")
                ) {
                    Icon(
                        imageVector = if (isSaved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        contentDescription = if (isSaved) {
                            stringResource(R.string.saved_in_itinerary)
                        } else {
                            stringResource(R.string.save_to_itinerary)
                        },
                        tint = if (isSaved) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }

                IconButton(
                    onClick = onDirectionsClick,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("directions_place_button_${place.placeKey}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Directions,
                        contentDescription = stringResource(R.string.directions),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}
