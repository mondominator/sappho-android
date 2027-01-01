package com.sappho.audiobooks.presentation.components

import android.util.Log
import com.sappho.audiobooks.data.remote.AddToCollectionRequest
import com.sappho.audiobooks.data.remote.Collection
import com.sappho.audiobooks.data.remote.CreateCollectionRequest
import com.sappho.audiobooks.data.remote.SapphoApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Shared "add book to collection" state and actions used by the collection
 * picker sheet on both the Home and Audiobook Detail screens. ViewModels
 * instantiate this with their own [viewModelScope][androidx.lifecycle.viewModelScope]
 * and delegate to it, so the logic lives in exactly one place.
 */
class BookCollectionsController(
    private val api: SapphoApi,
    private val scope: CoroutineScope,
    private val tag: String
) {
    private val _collections = MutableStateFlow<List<Collection>>(emptyList())
    val collections: StateFlow<List<Collection>> = _collections

    private val _bookCollections = MutableStateFlow<Set<Int>>(emptySet())
    val bookCollections: StateFlow<Set<Int>> = _bookCollections

    /** Collections that hold the book but where this person may not take it out. */
    private val _lockedCollections = MutableStateFlow<Set<Int>>(emptySet())
    val lockedCollections: StateFlow<Set<Int>> = _lockedCollections

    private val _isLoadingCollections = MutableStateFlow(false)
    val isLoadingCollections: StateFlow<Boolean> = _isLoadingCollections

    fun loadCollectionsForBook(bookId: Int) {
        scope.launch {
            _isLoadingCollections.value = true
            try {
                val collectionsResponse = api.getCollections()
                val bookCollectionsResponse = api.getCollectionsForBook(bookId)

                if (bookCollectionsResponse.isSuccessful) {
                    val holding = (bookCollectionsResponse.body() ?: emptyList()).filter { it.containsBook == 1 }
                    _bookCollections.value = holding.map { it.id }.toSet()
                    _lockedCollections.value = holding.filter { it.canRemove == 0 }.map { it.id }.toSet()
                }
                if (collectionsResponse.isSuccessful) {
                    _collections.value =
                        pickableCollections(collectionsResponse.body() ?: emptyList(), _bookCollections.value)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(tag, "Failed to load collections for book", e)
            } finally {
                _isLoadingCollections.value = false
            }
        }
    }

    fun toggleBookInCollection(collectionId: Int, bookId: Int) {
        if (collectionId in _lockedCollections.value) return
        scope.launch {
            val isInCollection = _bookCollections.value.contains(collectionId)
            try {
                if (isInCollection) {
                    val response = api.removeFromCollection(collectionId, bookId)
                    if (response.isSuccessful) {
                        _bookCollections.value = _bookCollections.value - collectionId
                        // One that can't be added to is only offered while it holds the book.
                        _collections.value = pickableCollections(_collections.value, _bookCollections.value)
                    }
                } else {
                    val response = api.addToCollection(collectionId, AddToCollectionRequest(bookId))
                    if (response.isSuccessful) {
                        _bookCollections.value = _bookCollections.value + collectionId
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(tag, "Failed to toggle book in collection", e)
            }
        }
    }

    fun createCollectionAndAddBook(name: String, bookId: Int, isPublic: Boolean = false, allowAdds: Boolean = false) {
        scope.launch {
            try {
                val createResponse = api.createCollection(
                    CreateCollectionRequest(name, null, isPublic, allowAdds = isPublic && allowAdds)
                )
                if (createResponse.isSuccessful) {
                    val newCollection = createResponse.body()
                    if (newCollection != null) {
                        val addResponse = api.addToCollection(newCollection.id, AddToCollectionRequest(bookId))
                        if (addResponse.isSuccessful) {
                            _collections.value = listOf(newCollection) + _collections.value
                            _bookCollections.value = _bookCollections.value + newCollection.id
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(tag, "Failed to create collection and add book", e)
            }
        }
    }
}
