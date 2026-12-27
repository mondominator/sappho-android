package com.sappho.audiobooks.presentation.wishlist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sappho.audiobooks.data.remote.OneAccount
import com.sappho.audiobooks.data.remote.SapphoApi
import com.sappho.audiobooks.data.remote.Wishlist
import com.sappho.audiobooks.data.remote.WishlistItem
import com.sappho.audiobooks.data.remote.WishlistItemRequest
import com.sappho.audiobooks.data.remote.WishlistOrderRequest
import com.sappho.audiobooks.data.remote.WishlistResponse
import com.sappho.audiobooks.data.remote.WishlistSettingsRequest
import com.sappho.audiobooks.data.repository.AuthRepository
import com.sappho.audiobooks.util.parseApiErrorMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import retrofit2.Response
import java.io.IOException
import javax.inject.Inject

data class WishlistUiState(
    /** Null: there is none, it is private for this person, or the server is too old. */
    val wishlist: Wishlist? = null,
    val canCreate: Boolean = false,
    /** The first load is over, well or not. */
    val hasAnswered: Boolean = false,
    /** Why nothing could be loaded. Null as soon as there is an answer. */
    val loadError: String? = null,
    val isAdding: Boolean = false,
    /** Any other change than adding a line. */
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
    private val api: SapphoApi,
    private val authRepository: AuthRepository
) : ViewModel() {

    private val _state = MutableStateFlow(WishlistUiState())
    val state: StateFlow<WishlistUiState> = _state

    /** Counts saved changes, to notice a load that is older than one of them. */
    private var changesSaved = 0

    /**
     * Adds that failed: the text, and the lines there were when it was sent.
     * Only the answer may have been lost, so the line can be there all the same.
     */
    private val unconfirmed = mutableMapOf<String, Set<Int>>()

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

    /**
     * Never adds a line twice because an answer got lost: after a failure, the
     * list decides whether it was saved.
     */
    fun add(text: String, onSaved: () -> Unit) {
        if (_state.value.isAdding) return
        val line = text.oneSpaced()
        viewModelScope.launch {
            val session = authRepository.currentSession()
            _state.update { it.copy(isAdding = true, error = null) }
            try {
                if (!wasSavedBefore(line)) {
                    unconfirmed.getOrPut(line) { _state.value.wishlist?.items.orEmpty().map { it.id }.toSet() }
                    val added = OneAccount.run(session) { api.addWishlistItem(WishlistItemRequest(text.trim())) }.required()
                    unconfirmed.remove(line)
                    changesSaved++
                    updateItems { it.with(added) }
                }
                onSaved()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reload()
                if (isSavedAfterAll(line)) onSaved()
                else _state.update { it.copy(error = e.reason()) }
            } finally {
                _state.update { it.copy(isAdding = false) }
            }
        }
    }

    fun edit(item: WishlistItem, text: String, onSaved: () -> Unit) {
        if (text.trim() == item.text) {
            onSaved()
            return
        }
        change(onSaved) {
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

    /** By id: a reload may have shown this line already. */
    private fun List<WishlistItem>.with(item: WishlistItem) =
        if (any { it.id == item.id }) map { if (it.id == item.id) item else it } else this + item

    /** An earlier try whose fate is unknown: look before sending the line again. */
    private suspend fun wasSavedBefore(line: String): Boolean {
        if (line !in unconfirmed) return false
        show(currentWishlist())
        return isSavedAfterAll(line)
    }

    /** Whether the list has a new line of this person with the text of a failed add. */
    private fun isSavedAfterAll(line: String): Boolean {
        val known = unconfirmed[line] ?: return false
        val wishlist = _state.value.wishlist ?: return false
        val isThere = wishlist.items.any { it.id !in known && it.text.oneSpaced() == line && wishlist.isMine(it) }
        if (isThere) unconfirmed.remove(line)
        return isThere
    }

    /** Only an admin may edit other people's lines too; then the name decides. */
    private fun Wishlist.isMine(item: WishlistItem): Boolean {
        val name = authRepository.getCachedDisplayName()?.trim()?.ifEmpty { null } ?: authRepository.getCachedUsername()
        return item.canEdit && (!canManage || name == null || item.addedBy == name)
    }

    private fun show(response: WishlistResponse) {
        _state.update { it.copy(wishlist = response.wishlist, canCreate = response.canCreate, loadError = null) }
    }

    /**
     * What the server has; a 404 is an older server, so there is nothing to show.
     * An answer that was on its way while a change was saved may lack that
     * change, so then it asks again.
     */
    private suspend fun currentWishlist(): WishlistResponse {
        while (true) {
            val before = changesSaved
            val response = api.getWishlist()
            val current =
                if (response.code() == HTTP_NOT_FOUND) WishlistResponse(wishlist = null, canCreate = false)
                else response.required()
            if (changesSaved == before) return current
        }
    }

    /** A failed load keeps what is on screen. */
    private suspend fun reload() {
        try {
            show(currentWishlist())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { if (it.wishlist == null) it.copy(loadError = e.reason()) else it }
        } finally {
            _state.update { it.copy(hasAnswered = true) }
        }
    }

    private fun change(onSaved: () -> Unit = {}, block: suspend () -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(isSaving = true, error = null) }
            try {
                block()
                changesSaved++
                onSaved()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reload()
                _state.update { it.copy(error = e.reason()) }
            } finally {
                _state.update { it.copy(isSaving = false) }
            }
        }
    }

    private fun Exception.reason() = if (this is IOException) NETWORK_ERROR else message ?: NETWORK_ERROR

    private fun Response<*>.orThrow() {
        if (!isSuccessful) throw WishlistException(parseApiErrorMessage(this) ?: "The server answered with an error (${code()})")
    }

    private fun <T> Response<T>.required(): T {
        orThrow()
        return body() ?: throw WishlistException("The server sent an empty answer")
    }

    private class WishlistException(message: String) : Exception(message)

    private companion object {
        const val HTTP_NOT_FOUND = 404
        const val NETWORK_ERROR = "Can't reach the server. Check your connection."

        /** The server stores any run of spaces as one. */
        fun String.oneSpaced() = trim().replace(Regex("\\s+"), " ")
    }
}
