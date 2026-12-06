package io.github.wg2038.qinggallery.ui.navigation

import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory

/**
 * Resolves a [ViewModel] scoped to the current navigation back stack entry's
 * [androidx.lifecycle.ViewModelStore], ensuring `viewModelScope` cancellation
 * and `onCleared()` run reliably when the destination is popped.
 */
@Composable
inline fun <reified VM : ViewModel> qingViewModel(
    key: String? = null,
    crossinline creator: () -> VM,
): VM = viewModel(
    key = key,
    factory = viewModelFactory {
        initializer { creator() }
    },
)
