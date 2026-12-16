package com.polynasia.shotpin.ui.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.polynasia.shotpin.ShotPinApp
import com.polynasia.shotpin.data.SpotRepository
import com.polynasia.shotpin.data.db.CategoryEntity
import com.polynasia.shotpin.model.GeoPoint
import com.polynasia.shotpin.ui.filter.CategoryFilter
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class SpotListItem(
    val id: Long,
    val position: GeoPoint,
    val description: String,
    val categoryName: String?,
    val categoryColorArgb: Int,
    val createdAt: Long,
)

class SpotListViewModel(repository: SpotRepository, private val filter: CategoryFilter) : ViewModel() {
    val categories: StateFlow<List<CategoryEntity>> =
        repository.categories.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val selection: StateFlow<Set<Long>> =
        combine(filter.selected, repository.categories, CategoryFilter::effective)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** True when there are spots at all, so an empty filtered list can say why it is empty. */
    val hasSpots: StateFlow<Boolean> = repository.spots.map { it.isNotEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val items: StateFlow<List<SpotListItem>> =
        combine(repository.spots, repository.categories, filter.selected) { spots, categories, selected ->
            val byId = categories.associateBy { it.id }
            val active = CategoryFilter.effective(selected, categories)
            spots.filter { CategoryFilter.matches(it.categoryId, active) }.map { spot ->
                val category = spot.categoryId?.let(byId::get)
                SpotListItem(
                    id = spot.id,
                    position = GeoPoint(spot.latitude, spot.longitude),
                    description = spot.description,
                    categoryName = category?.name,
                    categoryColorArgb = category?.colorArgb ?: CategoryFilter.UNCATEGORIZED_COLOR,
                    createdAt = spot.createdAt,
                )
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun toggleFilter(key: Long) = filter.toggle(key)

    fun clearFilter() = filter.clear()

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val container = (this[APPLICATION_KEY] as ShotPinApp).container
                SpotListViewModel(container.spotRepository, container.categoryFilter)
            }
        }
    }
}
