package com.polynasia.shotpin.ui.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.polynasia.shotpin.ShotPinApp
import com.polynasia.shotpin.data.SpotRepository
import com.polynasia.shotpin.model.GeoPoint
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class SpotListItem(
    val id: Long,
    val position: GeoPoint,
    val description: String,
    val categoryName: String?,
    val categoryColorArgb: Int?,
    val createdAt: Long,
)

class SpotListViewModel(repository: SpotRepository) : ViewModel() {
    val items: StateFlow<List<SpotListItem>> =
        combine(repository.spots, repository.categories) { spots, categories ->
            val byId = categories.associateBy { it.id }
            spots.map { spot ->
                val category = spot.categoryId?.let(byId::get)
                SpotListItem(
                    id = spot.id,
                    position = GeoPoint(spot.latitude, spot.longitude),
                    description = spot.description,
                    categoryName = category?.name,
                    categoryColorArgb = category?.colorArgb,
                    createdAt = spot.createdAt,
                )
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    companion object {
        val Factory = viewModelFactory {
            initializer {
                SpotListViewModel((this[APPLICATION_KEY] as ShotPinApp).container.spotRepository)
            }
        }
    }
}
