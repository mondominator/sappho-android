package com.sappho.audiobooks.data.remote

import com.sappho.audiobooks.data.repository.Session
import com.sappho.audiobooks.domain.model.*
import okhttp3.MultipartBody
import okhttp3.RequestBody
import retrofit2.Response
import retrofit2.http.*

interface SapphoApi {

    // Authentication
    @POST("api/auth/login")
    suspend fun login(
        @Body credentials: LoginRequest
    ): Response<AuthResponse>

    @POST("api/auth/verify-mfa")
    suspend fun verifyMfa(
        @Body request: MfaVerifyRequest
    ): Response<AuthResponse>

    @POST("api/auth/check-lockout")
    suspend fun checkLockout(
        @Body request: CheckLockoutRequest
    ): Response<LockoutStatusResponse>

    @POST("api/auth/request-unlock")
    suspend fun requestUnlock(
        @Body request: RequestUnlockRequest
    ): Response<MessageResponse>

    @POST("api/auth/register")
    suspend fun register(
        @Body credentials: RegisterRequest
    ): Response<AuthResponse>

    // Non-suspend, Call-returning refresh endpoint. The TokenAuthenticator runs
    // synchronously (off the OkHttp dispatcher) and must call .execute(), so a
    // suspend function cannot be used here.
    @POST("api/auth/refresh")
    fun refreshTokenCall(
        @Body request: RefreshTokenRequest,
        @Tag session: Session? = null
    ): retrofit2.Call<AuthResponse>

    // Revokes the access token and (when supplied) the refresh-token family
    // server-side. Called on logout so the stored refresh token can't be reused.
    @POST("api/auth/logout")
    suspend fun logout(@Body request: LogoutRequest): Response<MessageResponse>

    // Audiobooks
    @GET("api/audiobooks")
    suspend fun getAudiobooks(
        @Query("search") search: String? = null,
        @Query("status") status: String? = null,
        @Query("sort") sort: String? = null,
        @Query("limit") limit: Int? = null,
        // Linked servers: "local", a link id, or null for all (older servers ignore it).
        @Query("source") source: String? = null,
        @Query("offset") offset: Int? = null
    ): Response<AudiobooksResponse>

    // Library totals without fetching the books. Honours `source`. 404 on older servers.
    @GET("api/audiobooks/meta/stats")
    suspend fun getLibraryStats(@Query("source") source: String? = null): Response<LibraryStats>

    // Enabled linked servers, for the Source filter. 404 on servers before 0.16.0.
    @GET("api/linked-servers/sources")
    suspend fun getLinkedSources(): Response<List<LinkedSource>>

    @GET("api/audiobooks/{id}")
    suspend fun getAudiobook(@Path("id") id: Int): Response<Audiobook>

    @GET("api/audiobooks/meta/recent")
    suspend fun getRecentlyAdded(@Query("limit") limit: Int = 10): Response<List<Audiobook>>

    @GET("api/audiobooks/meta/in-progress")
    suspend fun getInProgress(@Query("limit") limit: Int = 10): Response<List<Audiobook>>

    @GET("api/audiobooks/meta/finished")
    suspend fun getFinished(@Query("limit") limit: Int = 10): Response<List<Audiobook>>

    @GET("api/audiobooks/meta/up-next")
    suspend fun getUpNext(@Query("limit") limit: Int = 10): Response<List<Audiobook>>

    @GET("api/audiobooks/meta/series")
    suspend fun getSeries(): Response<List<SeriesInfo>>

    @GET("api/audiobooks/meta/authors")
    suspend fun getAuthors(): Response<List<AuthorInfo>>

    @GET("api/audiobooks/meta/genres")
    suspend fun getGenres(): Response<List<GenreInfo>>

    @GET("api/audiobooks/meta/genre-mappings")
    suspend fun getGenreMappings(): Response<GenreMappingsResponse>

    // Favorites
    @GET("api/audiobooks/favorites")
    suspend fun getFavorites(@Query("sort") sort: String = "custom"): Response<List<Audiobook>>

    @POST("api/audiobooks/{id}/favorite/toggle")
    suspend fun toggleFavorite(@Path("id") audiobookId: Int): Response<FavoriteResponse>

    @PUT("api/audiobooks/favorites/reorder")
    suspend fun reorderFavorites(@Body request: ReorderFavoritesRequest): Response<Unit>

    @DELETE("api/audiobooks/{id}/favorite")
    suspend fun removeFavorite(@Path("id") audiobookId: Int): Response<Unit>

    // Progress
    @GET("api/audiobooks/{id}/progress")
    suspend fun getProgress(@Path("id") audiobookId: Int): Response<Progress>

    @GET("api/audiobooks/{id}/sessions")
    suspend fun getListeningSessions(
        @Path("id") audiobookId: Int,
        @Query("limit") limit: Int = 50
    ): Response<ListeningSessionsResponse>

    @POST("api/audiobooks/{id}/progress")
    suspend fun updateProgress(
        @Path("id") audiobookId: Int,
        @Body request: ProgressUpdateRequest
    ): Response<Unit>

    // Mark Finished - sends position: 0, completed: 1
    @POST("api/audiobooks/{id}/progress")
    suspend fun markFinished(
        @Path("id") audiobookId: Int,
        @Body request: ProgressUpdateRequest = ProgressUpdateRequest(0, 1, "stopped")
    ): Response<Unit>

    /** Takes the finished mark off again. Answers where the book is then: the place it was at before. */
    @DELETE("api/audiobooks/{id}/finished")
    suspend fun removeFinished(@Path("id") audiobookId: Int): Response<com.sappho.audiobooks.domain.model.Progress>

    // Clear Progress - deletes the progress record entirely
    @DELETE("api/audiobooks/{id}/progress")
    suspend fun clearProgress(@Path("id") audiobookId: Int): Response<Unit>

    // Chapters
    @GET("api/audiobooks/{id}/chapters")
    suspend fun getChapters(@Path("id") audiobookId: Int): Response<List<Chapter>>

    // Update Chapter Titles (Admin)
    @PUT("api/audiobooks/{id}/chapters")
    suspend fun updateChapters(
        @Path("id") audiobookId: Int,
        @Body request: ChapterUpdateRequest
    ): Response<ChapterUpdateResponse>

    // Fetch Chapters from Audnexus by ASIN (Admin)
    @POST("api/audiobooks/{id}/fetch-chapters")
    suspend fun fetchChapters(
        @Path("id") audiobookId: Int,
        @Body request: FetchChaptersRequest
    ): Response<FetchChaptersResponse>

    // Directory Files
    @GET("api/audiobooks/{id}/directory-files")
    suspend fun getFiles(@Path("id") audiobookId: Int): Response<List<DirectoryFile>>

    // Delete file from audiobook directory (admin only)
    @HTTP(method = "DELETE", path = "api/audiobooks/{id}/files", hasBody = true)
    suspend fun deleteFile(
        @Path("id") audiobookId: Int,
        @Body body: DeleteFileRequest
    ): Response<Map<String, String>>

    // Delete
    @DELETE("api/audiobooks/{id}")
    suspend fun deleteAudiobook(@Path("id") audiobookId: Int): Response<Unit>

    // Refresh Metadata
    @POST("api/audiobooks/{id}/refresh-metadata")
    suspend fun refreshMetadata(@Path("id") audiobookId: Int): Response<RefreshMetadataResponse>

    // Convert to M4B
    @POST("api/audiobooks/{id}/convert-to-m4b")
    suspend fun convertToM4B(@Path("id") audiobookId: Int): Response<ConvertToM4BResponse>

    // Conversion status polling
    @GET("api/audiobooks/{id}/conversion-status")
    suspend fun getConversionStatus(@Path("id") audiobookId: Int): Response<com.sappho.audiobooks.domain.model.ConversionStatusResponse>

    // Cancel conversion job
    @DELETE("api/audiobooks/jobs/conversion/{jobId}")
    suspend fun cancelConversionJob(@Path("jobId") jobId: String): Response<MessageResponse>

    // User Profile
    @GET("api/profile")
    suspend fun getProfile(): Response<User>

    @GET("api/profile/stats")
    suspend fun getProfileStats(): Response<UserStats>

    /** Year-end story. 404 on servers older than 0.17.9. */
    @GET("api/profile/wrap")
    suspend fun getWrap(
        @Query("year") year: Int? = null,
        @Query("tz") tz: String
    ): Response<Wrap>

    @PUT("api/profile")
    suspend fun updateProfile(@Body request: ProfileUpdateRequest): Response<User>

    @PUT("api/profile/password")
    suspend fun updatePassword(@Body request: PasswordUpdateRequest): Response<Unit>

    @Multipart
    @PUT("api/profile")
    suspend fun updateProfileWithAvatar(
        @Part displayName: okhttp3.MultipartBody.Part?,
        @Part email: okhttp3.MultipartBody.Part?,
        @Part avatar: okhttp3.MultipartBody.Part?
    ): Response<User>

    @DELETE("api/profile/avatar")
    suspend fun deleteAvatar(): Response<Unit>

    // Health/Version
    @GET("api/health")
    suspend fun getHealth(): Response<HealthResponse>

    // Admin - User Management
    @GET("api/users")
    suspend fun getUsers(): Response<List<UserInfo>>

    @POST("api/users")
    suspend fun createUser(@Body request: CreateUserRequest): Response<UserInfo>

    @DELETE("api/users/{id}")
    suspend fun deleteUser(@Path("id") id: Int): Response<Unit>

    // Admin - Maintenance
    @POST("api/maintenance/scan-library")
    suspend fun scanLibraryMaintenance(): Response<ScanResult>

    @POST("api/maintenance/force-rescan")
    suspend fun forceRescan(): Response<ScanResult>

    // Series Recap (Catch Me Up)
    @GET("api/settings/ai/status")
    suspend fun getAiStatus(): Response<AiStatusResponse>

    @GET("api/series/{seriesName}/recap")
    suspend fun getSeriesRecap(@Path("seriesName", encoded = true) seriesName: String): Response<SeriesRecapResponse>

    @DELETE("api/series/{seriesName}/recap")
    suspend fun clearSeriesRecap(@Path("seriesName", encoded = true) seriesName: String): Response<Unit>

    // Audiobook Recap (Catch Up)
    @GET("api/audiobooks/{id}/recap")
    suspend fun getAudiobookRecap(@Path("id") audiobookId: Int): Response<AudiobookRecapResponse>

    @DELETE("api/audiobooks/{id}/recap")
    suspend fun clearAudiobookRecap(@Path("id") audiobookId: Int): Response<Unit>

    // Previous Book Status (for Catch Up button visibility)
    @GET("api/audiobooks/{id}/previous-book-status")
    suspend fun getPreviousBookStatus(@Path("id") audiobookId: Int): Response<PreviousBookStatusResponse>

    // Ratings
    @GET("api/ratings/audiobook/{audiobookId}")
    suspend fun getUserRating(@Path("audiobookId") audiobookId: Int): Response<UserRating?>

    @GET("api/ratings/audiobook/{audiobookId}/average")
    suspend fun getAverageRating(@Path("audiobookId") audiobookId: Int): Response<AverageRating>

    @POST("api/ratings/audiobook/{audiobookId}")
    suspend fun setRating(
        @Path("audiobookId") audiobookId: Int,
        @Body request: RatingRequest
    ): Response<UserRating>

    @GET("api/ratings/audiobook/{audiobookId}/all")
    suspend fun getAllRatings(@Path("audiobookId") audiobookId: Int): Response<List<ReviewItem>>

    @DELETE("api/ratings/audiobook/{audiobookId}")
    suspend fun deleteRating(@Path("audiobookId") audiobookId: Int): Response<Unit>

    // Audiobook Update (Admin)
    @PUT("api/audiobooks/{id}")
    suspend fun updateAudiobook(
        @Path("id") id: Int,
        @Body request: AudiobookUpdateRequest
    ): Response<com.sappho.audiobooks.domain.model.Audiobook>

    // Metadata Lookup (Admin)
    @GET("api/audiobooks/{id}/search-audnexus")
    suspend fun searchMetadata(
        @Path("id") id: Int,
        @Query("title") title: String? = null,
        @Query("author") author: String? = null,
        @Query("asin") asin: String? = null
    ): Response<MetadataSearchResponse>

    // Embed Metadata into file tags (Admin)
    @POST("api/audiobooks/{id}/embed-metadata")
    suspend fun embedMetadata(@Path("id") id: Int): Response<EmbedMetadataResponse>

    // Upload Endpoints
    @Multipart
    @POST("api/upload")
    suspend fun uploadAudiobook(
        @Part file: MultipartBody.Part,
        @Part("title") title: RequestBody? = null,
        @Part("author") author: RequestBody? = null,
        @Part("narrator") narrator: RequestBody? = null
    ): Response<UploadResponse>

    @Multipart
    @POST("api/upload/batch")
    suspend fun uploadBatch(
        @Part files: List<MultipartBody.Part>
    ): Response<BatchUploadResponse>

    @Multipart
    @POST("api/upload/multifile")
    suspend fun uploadMultiFile(
        @Part files: List<MultipartBody.Part>,
        @Part("title") title: RequestBody? = null,
        @Part("author") author: RequestBody? = null
    ): Response<UploadResponse>

    // Wishlist Endpoints. Older servers have none and answer 404.
    @GET("api/wishlist")
    suspend fun getWishlist(): Response<WishlistResponse>

    @POST("api/wishlist")
    suspend fun createWishlist(@Body request: WishlistSettingsRequest): Response<WishlistResponse>

    @PUT("api/wishlist")
    suspend fun updateWishlist(@Body request: WishlistSettingsRequest): Response<WishlistResponse>

    @DELETE("api/wishlist")
    suspend fun deleteWishlist(): Response<Unit>

    @PUT("api/wishlist/order")
    suspend fun reorderWishlist(@Body request: WishlistOrderRequest): Response<Unit>

    @POST("api/wishlist/items")
    suspend fun addWishlistItem(@Body request: WishlistItemRequest): Response<WishlistItem>

    @PUT("api/wishlist/items/{id}")
    suspend fun updateWishlistItem(
        @Path("id") id: Int,
        @Body request: WishlistItemRequest
    ): Response<WishlistItem>

    @DELETE("api/wishlist/items/{id}")
    suspend fun removeWishlistItem(@Path("id") id: Int): Response<Unit>

    // Collections Endpoints
    @GET("api/collections")
    suspend fun getCollections(): Response<List<Collection>>

    @POST("api/collections")
    suspend fun createCollection(@Body request: CreateCollectionRequest): Response<Collection>

    @GET("api/collections/{id}")
    suspend fun getCollection(@Path("id") id: Int): Response<CollectionDetail>

    @PUT("api/collections/{id}")
    suspend fun updateCollection(
        @Path("id") id: Int,
        @Body request: UpdateCollectionRequest
    ): Response<Collection>

    @DELETE("api/collections/{id}")
    suspend fun deleteCollection(@Path("id") id: Int): Response<Unit>

    @POST("api/collections/{id}/items")
    suspend fun addToCollection(
        @Path("id") collectionId: Int,
        @Body request: AddToCollectionRequest
    ): Response<Unit>

    @DELETE("api/collections/{id}/items/{bookId}")
    suspend fun removeFromCollection(
        @Path("id") collectionId: Int,
        @Path("bookId") bookId: Int
    ): Response<Unit>

    @PUT("api/collections/{id}/items/reorder")
    suspend fun reorderCollection(
        @Path("id") collectionId: Int,
        @Body request: ReorderCollectionRequest
    ): Response<Unit>

    @GET("api/collections/for-book/{bookId}")
    suspend fun getCollectionsForBook(@Path("bookId") bookId: Int): Response<List<CollectionForBook>>

    // Batch Actions Endpoints
    @POST("api/audiobooks/batch/mark-finished")
    suspend fun batchMarkFinished(@Body request: BatchActionRequest): Response<BatchActionResponse>

    @POST("api/audiobooks/batch/clear-progress")
    suspend fun batchClearProgress(@Body request: BatchActionRequest): Response<BatchActionResponse>

    @POST("api/audiobooks/batch/add-to-reading-list")
    suspend fun batchAddToReadingList(@Body request: BatchActionRequest): Response<BatchActionResponse>

    @POST("api/audiobooks/batch/remove-from-reading-list")
    suspend fun batchRemoveFromReadingList(@Body request: BatchActionRequest): Response<BatchActionResponse>

    @POST("api/audiobooks/batch/add-to-collection")
    suspend fun batchAddToCollection(@Body request: BatchAddToCollectionRequest): Response<BatchActionResponse>

    @POST("api/audiobooks/batch/delete")
    suspend fun batchDelete(@Body request: BatchDeleteRequest): Response<BatchActionResponse>

    // Notifications
    @GET("api/notifications")
    suspend fun getNotifications(@Query("limit") limit: Int = 50): Response<List<NotificationItem>>

    /** The same in the background: [quiet] keeps a refused sign-in from signing the person out. */
    @GET("api/notifications")
    suspend fun checkNotifications(
        @Query("limit") limit: Int,
        @Tag quiet: QuietAuth
    ): Response<List<NotificationItem>>

    @GET("api/notifications/unread-count")
    suspend fun getUnreadNotificationCount(): Response<UnreadCount>

    @POST("api/notifications/{id}/read")
    suspend fun markNotificationRead(@Path("id") id: Int): Response<Unit>

    @POST("api/notifications/read-all")
    suspend fun markAllNotificationsRead(): Response<Unit>
}

data class ProfileUpdateRequest(
    val displayName: String?,
    val email: String?
)

data class PasswordUpdateRequest(
    val currentPassword: String,
    val newPassword: String
)

data class ScanResult(
    val message: String?,
    val stats: ScanStats
)

data class ScanStats(
    val imported: Int,
    val skipped: Int,
    val errors: Int,
    val scanning: Boolean?,
    val metadataRefreshed: Int?,
    val metadataErrors: Int?,
    val totalFiles: Int?
)

data class LoginRequest(
    val username: String,
    val password: String
)

data class RegisterRequest(
    val username: String,
    val password: String,
    val email: String? = null
)

// Serializes to {"refreshToken":"..."} — camelCase, NO @SerializedName.
data class RefreshTokenRequest(val refreshToken: String)

data class LogoutRequest(val refreshToken: String?)

data class MfaVerifyRequest(
    @com.google.gson.annotations.SerializedName("mfa_token")
    val mfaToken: String,
    val token: String  // The TOTP code or backup code
)

data class CheckLockoutRequest(
    val username: String
)

data class LockoutStatusResponse(
    val locked: Boolean = false,
    @com.google.gson.annotations.SerializedName("locked_until")
    val lockedUntil: String? = null,
    @com.google.gson.annotations.SerializedName("has_email")
    val hasEmail: Boolean = false
)

data class RequestUnlockRequest(
    val email: String
)

data class ProgressUpdateRequest(
    val position: Int,
    val completed: Int,
    val state: String = "stopped",
    // True when re-sending a position captured earlier (offline queue). The
    // server then applies its forward-only guard (progress.js) so a stale
    // replay can't overwrite a newer position set on another device.
    val isReplay: Boolean = false
)

data class HealthResponse(
    val status: String,
    val message: String,
    val version: String?
)

data class AiStatusResponse(
    val configured: Boolean,
    val provider: String?
)

data class SeriesRecapResponse(
    val recap: String,
    val cached: Boolean,
    val cachedAt: String?,
    val booksIncluded: List<RecapBookInfo>
)

data class RecapBookInfo(
    val id: Int,
    val title: String,
    val position: Float?
)

data class AudiobookRecapResponse(
    val recap: String,
    val cached: Boolean?,
    @com.google.gson.annotations.SerializedName("cached_at")
    val cachedAt: String?,
    @com.google.gson.annotations.SerializedName("books_included")
    val booksIncluded: List<RecapBookInfo>?
)

data class PreviousBookStatusResponse(
    @com.google.gson.annotations.SerializedName("previousBookCompleted")
    val previousBookCompleted: Boolean,
    @com.google.gson.annotations.SerializedName("previousBook")
    val previousBook: PreviousBookInfo?
)

data class PreviousBookInfo(
    val id: Int,
    val title: String,
    @com.google.gson.annotations.SerializedName("series_position")
    val seriesPosition: Float?
)

data class FavoriteResponse(
    val success: Boolean,
    @com.google.gson.annotations.SerializedName("is_favorite")
    val isFavorite: Boolean
)

data class ReorderFavoritesRequest(
    val order: List<Int>
)

data class UserInfo(
    val id: Int,
    val username: String,
    val email: String?,
    @com.google.gson.annotations.SerializedName("is_admin")
    val isAdmin: Int,
    @com.google.gson.annotations.SerializedName("account_disabled")
    val accountDisabled: Boolean = false,
    @com.google.gson.annotations.SerializedName("created_at")
    val createdAt: String?,
    // Kept raw so an older server that omits the key (Kotlin null) is
    // distinguishable from a user with no listening (JSON null -> JsonNull).
    // Value is UTC "YYYY-MM-DD HH:MM:SS".
    @com.google.gson.annotations.SerializedName("last_listened_at")
    val lastListenedAtRaw: com.google.gson.JsonElement? = null,
    @com.google.gson.annotations.SerializedName("last_listened_title")
    val lastListenedTitle: String? = null,
    @com.google.gson.annotations.SerializedName("last_login_at")
    val lastLoginAt: String? = null
) {
    /** False when the server predates listening activity on GET /api/users. */
    val reportsListening: Boolean get() = lastListenedAtRaw != null

    val lastListenedAt: String?
        get() = lastListenedAtRaw?.takeIf { it.isJsonPrimitive }?.asString
}

data class CreateUserRequest(
    val username: String,
    val password: String,
    @com.google.gson.annotations.SerializedName("is_admin")
    val isAdmin: Boolean = false
)

// Rating Data Classes
data class UserRating(
    val id: Int,
    @com.google.gson.annotations.SerializedName("user_id")
    val userId: Int,
    @com.google.gson.annotations.SerializedName("audiobook_id")
    val audiobookId: Int,
    val rating: Int?,
    val review: String?,
    @com.google.gson.annotations.SerializedName("created_at")
    val createdAt: String?,
    @com.google.gson.annotations.SerializedName("updated_at")
    val updatedAt: String?
)

data class ReviewItem(
    val id: Int,
    @com.google.gson.annotations.SerializedName("user_id") val userId: Int,
    @com.google.gson.annotations.SerializedName("audiobook_id") val audiobookId: Int,
    val rating: Int?,
    val review: String?,
    val username: String?,
    @com.google.gson.annotations.SerializedName("display_name") val displayName: String?,
    @com.google.gson.annotations.SerializedName("created_at") val createdAt: String?,
    @com.google.gson.annotations.SerializedName("updated_at") val updatedAt: String?
)

data class AverageRating(
    val average: Float?,
    val count: Int
)

data class RatingRequest(
    val rating: Int?,
    val review: String? = null
)

// Audiobook Update Request
data class AudiobookUpdateRequest(
    val title: String? = null,
    val subtitle: String? = null,
    val author: String? = null,
    val narrator: String? = null,
    val description: String? = null,
    val genre: String? = null,
    val tags: String? = null,
    val series: String? = null,
    @com.google.gson.annotations.SerializedName("series_position")
    val seriesPosition: Float? = null,
    @com.google.gson.annotations.SerializedName("published_year")
    val publishedYear: Int? = null,
    @com.google.gson.annotations.SerializedName("copyright_year")
    val copyrightYear: Int? = null,
    val publisher: String? = null,
    val isbn: String? = null,
    val asin: String? = null,
    val language: String? = null,
    val rating: Float? = null,
    val abridged: Boolean? = null,
    @com.google.gson.annotations.SerializedName("cover_url")
    val coverUrl: String? = null
)

// Collections Data Classes
data class Collection(
    val id: Int,
    val name: String,
    val description: String?,
    @com.google.gson.annotations.SerializedName("user_id")
    val userId: Int,
    @com.google.gson.annotations.SerializedName("book_count")
    val bookCount: Int?,
    @com.google.gson.annotations.SerializedName("first_cover")
    val firstCover: String?,
    @com.google.gson.annotations.SerializedName("book_ids")
    val bookIds: List<Int>?,
    @com.google.gson.annotations.SerializedName("is_public")
    val isPublic: Int?,
    @com.google.gson.annotations.SerializedName("is_owner")
    val isOwner: Int?,
    @com.google.gson.annotations.SerializedName("creator_username")
    val creatorUsername: String?,
    @com.google.gson.annotations.SerializedName("created_at")
    val createdAt: String?,
    @com.google.gson.annotations.SerializedName("updated_at")
    val updatedAt: String?,
    /** The owner lets everyone add to this public collection. Null from a server without the setting. */
    @com.google.gson.annotations.SerializedName("allow_adds")
    val allowAdds: Int? = null,
    /** This person may add books. Null from an older server. */
    @com.google.gson.annotations.SerializedName("can_add")
    val canAdd: Int? = null
)

data class CollectionDetail(
    val id: Int,
    val name: String,
    val description: String?,
    @com.google.gson.annotations.SerializedName("user_id")
    val userId: Int,
    val books: List<com.sappho.audiobooks.domain.model.Audiobook>,
    @com.google.gson.annotations.SerializedName("is_public")
    val isPublic: Int?,
    @com.google.gson.annotations.SerializedName("is_owner")
    val isOwner: Int?,
    @com.google.gson.annotations.SerializedName("creator_username")
    val creatorUsername: String?,
    @com.google.gson.annotations.SerializedName("created_at")
    val createdAt: String?,
    @com.google.gson.annotations.SerializedName("updated_at")
    val updatedAt: String?,
    /** The owner lets everyone add to this public collection. Null from a server without the setting. */
    @com.google.gson.annotations.SerializedName("allow_adds")
    val allowAdds: Int? = null,
    /** This person may add books. Null from an older server. */
    @com.google.gson.annotations.SerializedName("can_add")
    val canAdd: Int? = null
)

/**
 * The server's one wishlist: plain lines of text for books people would like.
 * Not a collection, and never compared with the library.
 */
data class Wishlist(
    val name: String,
    @com.google.gson.annotations.SerializedName("is_public") val isPublic: Boolean,
    /** An admin: may rename, publish, order and delete it, and change any line. */
    @com.google.gson.annotations.SerializedName("can_manage") val canManage: Boolean,
    val items: List<WishlistItem>
)

data class WishlistItem(
    val id: Int,
    val text: String,
    /** Display name of the person who added it; null once their account is gone. */
    @com.google.gson.annotations.SerializedName("added_by") val addedBy: String?,
    @com.google.gson.annotations.SerializedName("can_edit") val canEdit: Boolean
)

/** `wishlist` is null when there is none, or when it is private and this person is not an admin. */
data class WishlistResponse(
    val wishlist: Wishlist?,
    @com.google.gson.annotations.SerializedName("can_create") val canCreate: Boolean
)

/** A null value is left out of the JSON, so the server keeps what it has. */
data class WishlistSettingsRequest(
    val name: String? = null,
    @com.google.gson.annotations.SerializedName("is_public") val isPublic: Boolean? = null
)

data class WishlistItemRequest(val text: String)

data class WishlistOrderRequest(val order: List<Int>)

data class CreateCollectionRequest(
    val name: String,
    val description: String? = null,
    @com.google.gson.annotations.SerializedName("is_public")
    val isPublic: Boolean = false,
    @com.google.gson.annotations.SerializedName("allow_adds")
    val allowAdds: Boolean = false
)

data class UpdateCollectionRequest(
    val name: String,
    val description: String? = null,
    @com.google.gson.annotations.SerializedName("is_public")
    val isPublic: Boolean? = null,
    /** Null is left out of the JSON, so the server keeps what it has. */
    @com.google.gson.annotations.SerializedName("allow_adds")
    val allowAdds: Boolean? = null
)

data class AddToCollectionRequest(
    @com.google.gson.annotations.SerializedName("audiobook_id")
    val audiobookId: Int
)

data class ReorderCollectionRequest(
    val order: List<Int>
)

data class CollectionForBook(
    val id: Int,
    val name: String,
    @com.google.gson.annotations.SerializedName("contains_book")
    val containsBook: Int,
    /** The owner lets everyone add to this public collection. Null from a server without the setting. */
    @com.google.gson.annotations.SerializedName("allow_adds")
    val allowAdds: Int? = null,
    /** This person may add books. Null from an older server. */
    @com.google.gson.annotations.SerializedName("can_add")
    val canAdd: Int? = null,
    /** This person may take the book out of this collection. Null from an older server. */
    @com.google.gson.annotations.SerializedName("can_remove")
    val canRemove: Int? = null
)

// Upload Data Classes
data class UploadResponse(
    val success: Boolean,
    val audiobook: com.sappho.audiobooks.domain.model.Audiobook?,
    val message: String?,
    val error: String?
)

data class BatchUploadResponse(
    val results: List<BatchUploadResult>?
)

data class BatchUploadResult(
    val success: Boolean,
    val filename: String?,
    val audiobook: com.sappho.audiobooks.domain.model.Audiobook?,
    val error: String?
)

// Metadata Search Data Classes
data class MetadataSearchResponse(
    val results: List<MetadataSearchResult>
)

data class EmbedMetadataResponse(
    val message: String?
)

data class RefreshMetadataResponse(
    val message: String?,
    val audiobook: com.sappho.audiobooks.domain.model.Audiobook?
)

data class MetadataSearchResult(
    val source: String,
    val asin: String?,
    val title: String?,
    val subtitle: String?,
    val author: String?,
    val narrator: String?,
    val series: String?,
    @com.google.gson.annotations.SerializedName("series_position")
    val seriesPosition: Float?,
    val publisher: String?,
    @com.google.gson.annotations.SerializedName("published_year")
    val publishedYear: Int?,
    @com.google.gson.annotations.SerializedName("copyright_year")
    val copyrightYear: Int?,
    val isbn: String?,
    val description: String?,
    val genre: String?,
    val tags: String?,
    val rating: Float?,
    val image: String?,
    val language: String?,
    val abridged: Int?,
    val hasChapters: Boolean?
)

// Chapter Update Data Classes
data class ChapterUpdate(
    val id: Int,
    val title: String
)

data class ChapterUpdateRequest(
    val chapters: List<ChapterUpdate>
)

data class ChapterUpdateResponse(
    val message: String?
)

data class FetchChaptersRequest(
    val asin: String
)

data class FetchChaptersResponse(
    val message: String?,
    val chapters: List<com.sappho.audiobooks.domain.model.Chapter>?
)

// Batch Action Data Classes
data class BatchActionRequest(
    @com.google.gson.annotations.SerializedName("audiobook_ids")
    val audiobookIds: List<Int>
)

data class BatchAddToCollectionRequest(
    @com.google.gson.annotations.SerializedName("audiobook_ids")
    val audiobookIds: List<Int>,
    @com.google.gson.annotations.SerializedName("collection_id")
    val collectionId: Int
)

data class BatchDeleteRequest(
    @com.google.gson.annotations.SerializedName("audiobook_ids")
    val audiobookIds: List<Int>,
    @com.google.gson.annotations.SerializedName("delete_files")
    val deleteFiles: Boolean = true
)

data class BatchActionResponse(
    val success: Boolean,
    val count: Int?
)

data class MessageResponse(
    val message: String?,
    val error: String?
)

data class ConvertToM4BResponse(
    val message: String?,
    val jobId: String?,
    val status: String?,
    val error: String?
)

// Notification Data Classes
data class NotificationItem(
    val id: Int,
    val type: String,
    val title: String,
    val message: String,
    val metadata: String?,
    @com.google.gson.annotations.SerializedName("created_at") val createdAt: String,
    @com.google.gson.annotations.SerializedName("is_read") val isRead: Int
)

data class UnreadCount(val count: Int)
