package com.polynasia.shotpin.ui.categories

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.polynasia.shotpin.ShotPinApp
import com.polynasia.shotpin.data.SpotRepository
import com.polynasia.shotpin.data.db.CategoryEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class CategoriesViewModel(
    private val repository: SpotRepository,
    private val saveScope: CoroutineScope,
) : ViewModel() {
    /** Null until loaded, so a dialog restored after process death is not taken for stale. */
    val categories: StateFlow<List<CategoryEntity>?> =
        repository.categories.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Name check for the dialog: not blank and not used by another category (any case). */
    fun isNameValid(name: String, editing: CategoryEntity?): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return false
        return categories.value.orEmpty().none { it.id != editing?.id && it.name.equals(trimmed, ignoreCase = true) }
    }

    fun save(editing: CategoryEntity?, name: String, colorArgb: Int) {
        if (!isNameValid(name, editing)) return
        saveScope.launch {
            if (editing == null) {
                repository.addCategory(name, colorArgb)
            } else {
                repository.updateCategory(editing, name, colorArgb)
            }
        }
    }

    fun move(category: CategoryEntity, direction: Int) {
        saveScope.launch { repository.moveCategory(category.id, direction) }
    }

    fun delete(category: CategoryEntity) {
        saveScope.launch { repository.deleteCategory(category) }
    }

    companion object {
        /** Colors offered for categories; distinct as map marker hues. */
        val PALETTE: List<Int> = listOf(
            0xFF2E7D32, 0xFFF9A825, 0xFF1565C0, 0xFF6D4C41, 0xFF757575,
            0xFF6A1B9A, 0xFF00838F, 0xFFEF6C00, 0xFFAD1457, 0xFF9E9D24,
        ).map { it.toInt() }

        val Factory = viewModelFactory {
            initializer {
                val container = (this[APPLICATION_KEY] as ShotPinApp).container
                CategoriesViewModel(container.spotRepository, container.appScope)
            }
        }
    }
}
