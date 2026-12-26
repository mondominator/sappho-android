package com.sappho.audiobooks.presentation.notifications

import org.json.JSONObject

/** Where a notification leads. */
sealed interface NotificationTarget {
    data object Wishlist : NotificationTarget
    data class Book(val id: Int) : NotificationTarget
    data class Collection(val id: Int) : NotificationTarget

    companion object {
        /** Somebody added lines to the server's wishlist. */
        const val WISHLIST_ADDED = "wishlist_added"

        /** Null for a kind this app does not know, or one that leads nowhere. */
        fun of(type: String, metadata: String?): NotificationTarget? {
            if (type == WISHLIST_ADDED) return Wishlist
            val json = try {
                JSONObject(metadata.orEmpty())
            } catch (_: Exception) {
                return null
            }
            val bookId = json.optInt("audiobook_id")
            val collectionId = json.optInt("collection_id")
            return when {
                bookId > 0 -> Book(bookId)
                collectionId > 0 -> Collection(collectionId)
                else -> null
            }
        }
    }
}
