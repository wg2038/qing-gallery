package io.github.wg2038.qinggallery.core.mvi

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Marker interface for immutable screen UI state in MVI.
 */
interface UiState

/**
 * Marker interface for user/system intents dispatched to a ViewModel.
 */
interface UiIntent

/**
 * Marker interface for one-shot side effects (navigation, system dialogs, snackbars).
 */
interface UiEffect

/**
 * Base MVI ViewModel enforcing unidirectional data flow:
 * Intent -> State reduction / async work -> immutable [StateFlow] + buffered [UiEffect] channel.
 */
abstract class MviViewModel<S : UiState, I : UiIntent, E : UiEffect>(
    initialState: S,
) : ViewModel() {

    private val _uiState = MutableStateFlow(initialState)
    val uiState: StateFlow<S> = _uiState.asStateFlow()

    private val _effects = Channel<E>(capacity = Channel.BUFFERED)
    val effects: Flow<E> = _effects.receiveAsFlow()

    protected val currentState: S
        get() = _uiState.value

    /**
     * Entry point for all UI actions and lifecycle triggers.
     */
    abstract fun onIntent(intent: I)

    protected fun setState(reducer: S.() -> S) {
        _uiState.update(reducer)
    }

    protected fun sendEffect(effect: E) {
        viewModelScope.launch {
            _effects.send(effect)
        }
    }
}
