package com.sappho.audiobooks.presentation.wrap

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sappho.audiobooks.data.remote.SapphoApi
import com.sappho.audiobooks.data.repository.UserPreferencesRepository
import com.sappho.audiobooks.domain.model.Wrap
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.TimeZone
import javax.inject.Inject

data class WrapUiState(
    val wrap: Wrap? = null,
    val showBanner: Boolean = false,
    val showProfileEntry: Boolean = false
)

/**
 * Loads the year-end wrap for the Home banner and the Profile entry.
 * Anything other than a usable wrap (404 from an older server, an error,
 * ineligible, window closed for a member) leaves both hidden, silently.
 */
@HiltViewModel
class WrapViewModel internal constructor(
    private val api: SapphoApi,
    private val prefs: UserPreferencesRepository,
    private val timeZoneId: () -> String
) : ViewModel() {

    @Inject
    constructor(api: SapphoApi, prefs: UserPreferencesRepository) :
        this(api, prefs, { TimeZone.getDefault().id })

    private val _state = MutableStateFlow(WrapUiState())
    val state: StateFlow<WrapUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            val isAdmin = async { fetchIsAdmin() }
            val wrap = fetchWrap()
            _state.value = stateFor(wrap, isAdmin.await())
        }
    }

    fun dismissBanner() {
        val wrap = _state.value.wrap ?: return
        prefs.dismissWrap(wrap.year)
        _state.value = _state.value.copy(showBanner = false)
    }

    private fun stateFor(wrap: Wrap?, isAdmin: Boolean): WrapUiState {
        if (wrap == null || !wrapEntryVisible(wrap, isAdmin)) return WrapUiState()
        return WrapUiState(
            wrap = wrap,
            showBanner = !prefs.isWrapDismissed(wrap.year),
            showProfileEntry = true
        )
    }

    private suspend fun fetchWrap(): Wrap? = try {
        val response = api.getWrap(tz = timeZoneId())
        if (response.isSuccessful) response.body() else null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Wrap unavailable", e)
        null
    }

    private suspend fun fetchIsAdmin(): Boolean = try {
        val response = api.getProfile()
        response.isSuccessful && response.body()?.isAdmin == 1
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Profile unavailable for wrap admin check", e)
        false
    }

    private companion object {
        const val TAG = "WrapViewModel"
    }
}
