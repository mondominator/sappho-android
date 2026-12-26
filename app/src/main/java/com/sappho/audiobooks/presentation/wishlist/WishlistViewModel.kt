package com.sappho.audiobooks.presentation.wishlist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sappho.audiobooks.data.remote.SapphoApi
import com.sappho.audiobooks.data.remote.Wishlist
import com.sappho.audiobooks.data.remote.WishlistItem
import com.sappho.audiobooks.data.remote.WishlistItemRequest
import com.sappho.audiobooks.data.remote.WishlistOrderRequest
import com.sappho.audiobooks.data.remote.WishlistResponse
import com.sappho.audiobooks.data.remote.WishlistSettingsRequest
import com.sappho.audiobooks.util.parseApiErrorMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import retrofit2.Response
import javax.inject.Inject

data class WishlistUiState(
    /** Null: there is none, it is private for this person, or the server is too old. */
    val wishlist: Wishlist? = null,
    val canCreate: Boolean = false,
    /** The first load is over, well or not. */
    val hasAnswered: Boolean = false,
    val isSaving: Boolean = false,
    /** Why the last change failed. */
    val error: String? = null
)

/**
 * The wishlist as this person sees it, and every change to it. If a change
 * fails, the server's version is loaded again, so the screen never shows
 * something that was not saved.
 */
@HiltViewModel
class WishlistViewModel @Inject constructor(
    private val api: SapphoApi
) : ViewModel() {

    private val _state = MutableStateFlow(WishlistUiState())
    val state: StateFlow<WishlistUiState> = _state

    init {
        load()
    }

    fun load() {
        viewModelScope.launch { reload() }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    fun create(name: String, isPublic: Boolean, onSaved: () -> Unit) {
        change(onSaved) { show(api.createWishlist(WishlistSettingsRequest(name.trim(), isPublic)).required()) }
    }

    /**
     * Sends only what differs from [opened], the list as it was when the form
     * was opened: another admin may have changed the rest since.
     */
    fun saveSettings(name: String, isPublic: Boolean, opened: Wishlist, onSaved: () -> Unit) {
        val request = WishlistSettingsRequest(
            name = name.trim().takeIf { it != opened.name },
            isPublic = isPublic.takeIf { it != opened.isPublic }
        )
        if (request == WishlistSettingsRequest()) {
            onSaved()
            return
        }
        change(onSaved) { show(api.updateWishlist(request).required()) }
    }

    fun delete() {
        change {
            api.deleteWishlist().orThrow()
            _state.update { it.copy(wishlist = null) }
        }
    }

    fun add(text: String, onSaved: () -> Unit) {
        change(onSaved) {
            val added = api.addWishlistItem(WishlistItemRequest(text.trim())).required()
            updateItems { it + added }
        }
    }

    fun edit(item: WishlistItem, text: String) {
        if (text.trim() == item.text) return
        change {
            val saved = api.updateWishlistItem(item.id, WishlistItemRequest(text.trim())).required()
            updateItems { items -> items.map { if (it.id == saved.id) saved else it } }
        }
    }

    fun remove(item: WishlistItem) {
        change {
            api.removeWishlistItem(item.id).orThrow()
            updateItems { items -> items.filterNot { it.id == item.id } }
        }
    }

    /** Moves a line on screen only; [saveOrder] sends it once the drag is over. */
    fun move(from: Int, to: Int) {
        updateItems { items ->
            if (from !in items.indices || to !in items.indices) items
            else items.toMutableList().apply { add(to, removeAt(from)) }
        }
    }

    fun saveOrder() {
        val order = _state.value.wishlist?.items?.map { it.id } ?: return
        change { api.reorderWishlist(WishlistOrderRequest(order)).orThrow() }
    }

    private fun updateItems(transform: (List<WishlistItem>) -> List<WishlistItem>) {
        _state.update { it.copy(wishlist = it.wishlist?.copy(items = transform(it.wishlist.items))) }
    }

    private fun show(response: WishlistResponse) {
        _state.update { it.copy(wishlist = response.wishlist, canCreate = response.canCreate) }
    }

    /** A failed load keeps what is on screen; a 404 is an older server, so there is nothing to show. */
    private suspend fun reload() {
        try {
            val response = api.getWishlist()
            val body = response.body()
            if (response.isSuccessful && body != null) show(body)
            else if (response.code() == HTTP_NOT_FOUND) show(WishlistResponse(wishlist = null, canCreate = false))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Offline: the wishlist is an extra among the collections, which report it themselves.
        } finally {
            _state.update { it.copy(hasAnswered = true) }
        }
    }

    private fun change(onSaved: () -> Unit = {}, block: suspend () -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(isSaving = true, error = null) }
            try {
                block()
                onSaved()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reload()
                _state.update { it.copy(error = e.message ?: "Network error") }
            } finally {
                _state.update { it.copy(isSaving = false) }
            }
        }
    }

    private fun Response<*>.orThrow() {
        if (!isSuccessful) throw WishlistException(parseApiErrorMessage(this) ?: "Could not save the change")
    }

    private fun <T> Response<T>.required(): T {
        orThrow()
        return body() ?: throw WishlistException("The server sent an empty answer")
    }

    private class WishlistException(message: String) : Exception(message)

    private companion object {
        const val HTTP_NOT_FOUND = 404
    }
}
