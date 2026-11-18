package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ItineraryRepository
import com.example.data.PlacesRepository
import com.example.model.ItineraryStop
import com.example.model.LocalPlace
import com.example.model.PlaceCategory
import com.example.model.SearchRadiusOption
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

data class ExploreUiState(
    val zipInput: String = "",
    val activeAreaLabel: String = "",
    val activeCenterLat: Double? = null,
    val activeCenterLon: Double? = null,
    val isFromGps: Boolean = false,
    val radiusOption: SearchRadiusOption = SearchRadiusOption.FIVE_MILES,
    val selectedCategory: PlaceCategory? = null,
    val keywordFilter: String = "",
    val places: List<LocalPlace> = emptyList(),
    val isSearching: Boolean = false,
    val hasSearchedOnce: Boolean = false,
    val errorMessage: String? = null,
    val statusMessage: String? = null
)

class TrvlGuideViewModel(
    private val placesRepository: PlacesRepository,
    private val itineraryRepository: ItineraryRepository,
    private val currentUserId: String
) : ViewModel() {

    val itineraryState: StateFlow<UiState<List<ItineraryStop>>> =
        itineraryRepository.observeItinerary(currentUserId)
            .map<List<ItineraryStop>, UiState<List<ItineraryStop>>> { stops ->
                val sorted = stops.sortedWith(
                    compareBy<ItineraryStop> { it.visited }
                        .thenBy { it.dayLabel }
                        .thenByDescending { it.createdAt?.seconds ?: 0L }
                )
                UiState.Success(sorted)
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing itinerary", rootError)
                emit(UiState.Error(rootError.localizedMessage ?: "Failed to load saved itinerary."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    private val _exploreState = MutableStateFlow(ExploreUiState())
    val exploreState: StateFlow<ExploreUiState> = _exploreState.asStateFlow()

    fun onZipInputChange(input: String) {
        _exploreState.update { it.copy(zipInput = input, errorMessage = null) }
    }

    fun onKeywordFilterChange(keyword: String) {
        _exploreState.update { it.copy(keywordFilter = keyword) }
    }

    fun onCategorySelected(category: PlaceCategory?) {
        _exploreState.update { it.copy(selectedCategory = category) }
    }

    fun onRadiusSelected(option: SearchRadiusOption) {
        val current = _exploreState.value
        if (current.radiusOption == option) return
        _exploreState.update { it.copy(radiusOption = option) }

        val lat = current.activeCenterLat
        val lon = current.activeCenterLon
        if (lat != null && lon != null) {
            refreshAroundCoordinates(
                latitude = lat,
                longitude = lon,
                radiusMeters = option.meters,
                areaLabelOverride = current.activeAreaLabel,
                isFromGps = current.isFromGps
            )
        }
    }

    fun searchByZipCode() {
        val state = _exploreState.value
        val zip = state.zipInput.trim()
        if (zip.isBlank()) {
            _exploreState.update {
                it.copy(errorMessage = "Enter a zip or postal code to search.")
            }
            return
        }

        viewModelScope.launch {
            _exploreState.update {
                it.copy(isSearching = true, errorMessage = null)
            }
            val result = placesRepository.searchByZipCode(zip, state.radiusOption.meters)
            result.onSuccess { searchResult ->
                _exploreState.update {
                    it.copy(
                        isSearching = false,
                        hasSearchedOnce = true,
                        isFromGps = false,
                        activeAreaLabel = searchResult.areaLabel,
                        activeCenterLat = searchResult.centerLat,
                        activeCenterLon = searchResult.centerLon,
                        places = searchResult.places,
                        errorMessage = null
                    )
                }
            }.onFailure { err ->
                _exploreState.update {
                    it.copy(
                        isSearching = false,
                        hasSearchedOnce = true,
                        errorMessage = err.message ?: "Unable to search that zip code."
                    )
                }
            }
        }
    }

    fun searchByGps() {
        val radiusMeters = _exploreState.value.radiusOption.meters
        viewModelScope.launch {
            _exploreState.update {
                it.copy(isSearching = true, errorMessage = null)
            }
            val result = placesRepository.searchByCurrentLocation(radiusMeters)
            result.onSuccess { searchResult ->
                _exploreState.update {
                    it.copy(
                        isSearching = false,
                        hasSearchedOnce = true,
                        isFromGps = true,
                        activeAreaLabel = searchResult.areaLabel,
                        activeCenterLat = searchResult.centerLat,
                        activeCenterLon = searchResult.centerLon,
                        places = searchResult.places,
                        errorMessage = null
                    )
                }
            }.onFailure { err ->
                _exploreState.update {
                    it.copy(
                        isSearching = false,
                        errorMessage = err.message ?: "Unable to access GPS location."
                    )
                }
            }
        }
    }

    private fun refreshAroundCoordinates(
        latitude: Double,
        longitude: Double,
        radiusMeters: Int,
        areaLabelOverride: String,
        isFromGps: Boolean
    ) {
        viewModelScope.launch {
            _exploreState.update { it.copy(isSearching = true, errorMessage = null) }
            val result = placesRepository.searchByCoordinates(
                latitude = latitude,
                longitude = longitude,
                radiusMeters = radiusMeters,
                areaLabelOverride = areaLabelOverride
            )
            result.onSuccess { searchResult ->
                _exploreState.update {
                    it.copy(
                        isSearching = false,
                        hasSearchedOnce = true,
                        isFromGps = isFromGps,
                        activeAreaLabel = searchResult.areaLabel,
                        places = searchResult.places,
                        errorMessage = null
                    )
                }
            }.onFailure { err ->
                _exploreState.update {
                    it.copy(
                        isSearching = false,
                        errorMessage = err.message ?: "Failed to refresh places."
                    )
                }
            }
        }
    }

    fun showStatusMessage(message: String) {
        _exploreState.update { it.copy(statusMessage = message) }
    }

    fun clearStatusMessage() {
        _exploreState.update { it.copy(statusMessage = null) }
    }

    fun togglePlaceSaved(place: LocalPlace, currentlySavedStopId: String?) {
        viewModelScope.launch {
            if (currentlySavedStopId != null) {
                itineraryRepository.removeStop(currentUserId, currentlySavedStopId)
                    .onSuccess { showStatusMessage("Removed ${place.name} from itinerary") }
                    .onFailure { err ->
                        showStatusMessage(err.localizedMessage ?: "Failed to remove stop")
                    }
            } else {
                itineraryRepository.savePlace(currentUserId, place)
                    .onSuccess { showStatusMessage("Saved ${place.name} to itinerary") }
                    .onFailure { err ->
                        showStatusMessage(err.localizedMessage ?: "Failed to save stop")
                    }
            }
        }
    }

    fun savePlaceWithDetails(place: LocalPlace, dayLabel: String, notes: String) {
        viewModelScope.launch {
            itineraryRepository.savePlace(
                userId = currentUserId,
                place = place,
                dayLabel = dayLabel,
                notes = notes
            ).onSuccess {
                showStatusMessage("Saved ${place.name} ($dayLabel)")
            }.onFailure { err ->
                showStatusMessage(err.localizedMessage ?: "Failed to save stop")
            }
        }
    }

    fun updateStopDetails(stopId: String, notes: String, dayLabel: String) {
        viewModelScope.launch {
            itineraryRepository.updateStopDetails(currentUserId, stopId, notes, dayLabel)
                .onSuccess { showStatusMessage("Updated itinerary stop") }
                .onFailure { err ->
                    showStatusMessage(err.localizedMessage ?: "Failed to update stop")
                }
        }
    }

    fun toggleStopVisited(stopId: String, visited: Boolean) {
        viewModelScope.launch {
            itineraryRepository.toggleVisited(currentUserId, stopId, visited)
                .onFailure { err ->
                    showStatusMessage(err.localizedMessage ?: "Failed to update visited state")
                }
        }
    }

    fun removeStop(stopId: String, stopName: String) {
        viewModelScope.launch {
            itineraryRepository.removeStop(currentUserId, stopId)
                .onSuccess { showStatusMessage("Removed $stopName from itinerary") }
                .onFailure { err ->
                    showStatusMessage(err.localizedMessage ?: "Failed to remove stop")
                }
        }
    }

    private companion object {
        const val TAG = "TrvlGuideVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
