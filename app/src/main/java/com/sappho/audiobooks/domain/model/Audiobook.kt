package com.sappho.audiobooks.domain.model

import com.google.gson.annotations.SerializedName

data class Audiobook(
    val id: Int,
    val title: String,
    val subtitle: String? = null,
    val author: String?,
    val narrator: String?,
    val series: String?,
    @SerializedName("series_position") val seriesPosition: Float?,
    val duration: Int?,
    val genre: String?,
    val tags: String? = null,
    @SerializedName("published_year") val publishYear: Int?,
    @SerializedName("copyright_year") val copyrightYear: Int? = null,
    val publisher: String? = null,
    val isbn: String?,
    val asin: String?,
    val language: String? = null,
    val rating: Float? = null,
    @SerializedName("user_rating") val userRating: Float? = null,
    @SerializedName("average_rating") val averageRating: Float? = null,
    val abridged: Int? = null,  // 0 = unabridged, 1 = abridged
    val description: String?,
    @SerializedName("cover_image") val coverImage: String?,
    @SerializedName("file_count") val fileCount: Int = 0,
    @SerializedName("file_path") val filePath: String? = null,
    @SerializedName("is_multi_file") val isMultiFile: Int? = null,
    @SerializedName("created_at") val createdAt: String? = null,
    val progress: Progress?,
    val chapters: List<Chapter>? = null,
    @SerializedName("is_favorite") val isFavorite: Boolean = false,
    @SerializedName("normalized_genre") val normalizedGenre: String? = null,
    @SerializedName("is_queued") val isQueued: Boolean = false,
    @SerializedName("is_available") val isAvailable: Int? = null,
    @SerializedName("last_seen_at") val lastSeenAt: String? = null,
    // Linked servers (server 0.16.0+). Older servers omit both: Gson then leaves
    // them null, which reads as "local and playable". Gson bypasses Kotlin
    // defaults, so neither field may be a non-null type.
    val source: BookSource? = null,
    val available: Boolean? = null,
    /** Only among a collection's books: this person may take it out. Null from an older server. */
    @SerializedName("can_remove") val canRemove: Int? = null
) {
    /** Mirrored from a linked server rather than stored on this one. */
    val isRemote: Boolean get() = source != null

    /** The linked server holding this book cannot serve it right now. */
    val isRemoteOffline: Boolean get() = isRemote && available == false
}

/** The linked server a remote book comes from; `name` is the admin-chosen label. */
data class BookSource(
    val id: Int,
    val name: String? = null
) {
    val displayName: String get() = name?.takeIf { it.isNotBlank() } ?: "Linked server"
}

/** An entry of GET /api/linked-servers/sources. */
data class LinkedSource(
    val id: Int,
    val name: String? = null,
    val available: Boolean? = null
) {
    val displayName: String get() = name?.takeIf { it.isNotBlank() } ?: "Linked server"
}

data class Progress(
    val id: Int? = null,
    @SerializedName("user_id") val userId: Int? = null,
    @SerializedName("audiobook_id") val audiobookId: Int? = null,
    val position: Int,
    val completed: Int,
    @SerializedName("last_listened") val lastListened: String? = null,
    @SerializedName("current_chapter") val currentChapter: Int? = null
)

data class Chapter(
    val id: Int,
    @SerializedName("audiobook_id") val audiobookId: Int,
    @SerializedName("file_id") val fileId: Int,
    @SerializedName("start_time") val startTime: Double,
    @SerializedName("end_time") val endTime: Double?,
    val title: String?,
    val duration: Double?
)

data class AudiobookFile(
    val id: Int,
    @SerializedName("audiobook_id") val audiobookId: Int,
    val filename: String,
    val filepath: String,
    val size: Long,
    val duration: Int?,
    @SerializedName("mime_type") val mimeType: String?
)

// Response from /api/audiobooks/{id}/directory-files endpoint
data class DirectoryFile(
    val name: String,
    val path: String,
    val size: Long,
    val extension: String
)

// Request body for DELETE /api/audiobooks/{id}/files
data class DeleteFileRequest(
    @SerializedName("file_path") val filePath: String
)

data class AuthResponse(
    val token: String? = null,
    val refreshToken: String? = null,
    val user: User? = null,
    @SerializedName("mfa_required") val mfaRequired: Boolean = false,
    @SerializedName("mfa_token") val mfaToken: String? = null
)

data class User(
    val id: Int = 0,
    val username: String? = null,
    val email: String? = null,
    @SerializedName("display_name") val displayName: String? = null,
    @SerializedName("is_admin") val isAdmin: Int = 0,
    val avatar: String? = null,
    @SerializedName("created_at") val createdAt: String? = null
)

data class UserStats(
    val totalListenTime: Long = 0,
    val booksStarted: Int = 0,
    val booksCompleted: Int = 0,
    val currentlyListening: Int = 0,
    val topAuthors: List<AuthorListenStat> = emptyList(),
    val topGenres: List<GenreListenStat> = emptyList(),
    val recentActivity: List<RecentActivityItem> = emptyList(),
    val activeDaysLast30: Int = 0,
    val currentStreak: Int = 0,
    val avgSessionLength: Float = 0f
)

data class AuthorListenStat(
    val author: String = "",
    val listenTime: Long = 0,
    val bookCount: Int = 0
)

data class GenreListenStat(
    val genre: String = "",
    val listenTime: Long = 0,
    val bookCount: Int = 0
)

data class RecentActivityItem(
    val id: Int,
    val title: String,
    val author: String?,
    @SerializedName("cover_image") val coverImage: String?,
    val position: Int,
    val duration: Int?,
    val completed: Int,
    @SerializedName("updated_at") val updatedAt: String?
)

data class SeriesInfo(
    val series: String,
    @SerializedName("book_count") val bookCount: Int,
    @SerializedName("cover_ids") val coverIds: List<String> = emptyList(),
    @SerializedName("completed_count") val completedCount: Int = 0,
    @SerializedName("average_rating") val averageRating: Float? = null,
    @SerializedName("rating_count") val ratingCount: Int = 0
)

data class AuthorInfo(
    val author: String,
    @SerializedName("book_count") val bookCount: Int,
    @SerializedName("cover_ids") val coverIds: List<String> = emptyList(),
    @SerializedName("completed_count") val completedCount: Int = 0
)

data class GenreInfo(
    val genre: String,
    val count: Int,
    @SerializedName("cover_ids") val coverIds: List<Int>
)

// Genre mappings response from server
data class GenreMappingsResponse(
    val genres: Map<String, GenreCategoryData>,
    val defaults: GenreMetadata
)

data class GenreCategoryData(
    val keywords: List<String>,
    val colors: List<String>,
    val icon: String
)

data class GenreMetadata(
    val colors: List<String>,
    val icon: String
)

data class AudiobooksResponse(
    val audiobooks: List<Audiobook>,
    // Matching books on the server, ignoring limit/offset. Null on servers that don't send it.
    val total: Int? = null
)

/** GET /api/audiobooks/meta/stats (server 0.11.4+; 404 before). */
data class LibraryStats(
    val totalBooks: Int,
    val totalDuration: Long? = null
)
