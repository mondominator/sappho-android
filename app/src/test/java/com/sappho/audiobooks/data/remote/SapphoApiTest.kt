package com.sappho.audiobooks.data.remote

import com.google.common.truth.Truth.assertThat
import com.google.gson.Gson
import com.sappho.audiobooks.data.repository.AuthRepository
import com.sappho.audiobooks.data.repository.Session
import com.sappho.audiobooks.di.NetworkModule
import com.sappho.audiobooks.domain.model.AuthResponse
import com.sappho.audiobooks.domain.model.Progress
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

class SapphoApiTest {

    private lateinit var mockWebServer: MockWebServer
    private lateinit var api: SapphoApi
    private lateinit var authRepository: AuthRepository
    private val gson = Gson()
    
    @Before
    fun setup() {
        mockWebServer = MockWebServer()
        authRepository = mockk()
        
        // Mock auth repository
        every { authRepository.getServerUrlSync() } returns mockWebServer.url("/").toString()
        every { authRepository.getTokenSync() } returns "test-token"
        every { authRepository.currentSession() } returns Session(mockWebServer.url("/").toString(), "test-token", null)
        
        // Create API with mock server. The refresh API is unused by these tests
        // (no 401s are enqueued), so a relaxed mock is sufficient.
        val refreshApi = mockk<SapphoApi>(relaxed = true)
        val okHttpClient = NetworkModule.provideOkHttpClient(mockk(relaxed = true), authRepository, refreshApi)
        val retrofit = Retrofit.Builder()
            .baseUrl(mockWebServer.url("/"))
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create(gson))
            .build()
            
        api = retrofit.create(SapphoApi::class.java)
    }
    
    @After
    fun tearDown() {
        mockWebServer.shutdown()
    }
    
    @Test
    fun `every request identifies the device and app version`() = runBlocking {
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody("{}"))

        api.updateProgress(1, ProgressUpdateRequest(position = 120, completed = 0, state = "playing"))

        val recorded = mockWebServer.takeRequest()
        // The server records X-Device-Name on listening sessions (else "Unknown")
        assertThat(recorded.getHeader("X-Device-Name")).isNotEmpty()
        assertThat(recorded.getHeader("X-App-Version")).isNotEmpty()
        assertThat(recorded.getHeader("User-Agent")).startsWith("Sappho-Android/")
    }

    @Test
    fun `login request sends correct data`() = runBlocking {
        // Given
        val loginRequest = LoginRequest("testuser", "testpass")
        val authResponse = AuthResponse(
            token = "test-token",
            user = createTestUser()
        )
        
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(gson.toJson(authResponse))
        )
        
        // When
        val response = api.login(loginRequest)
        
        // Then
        assertThat(response.isSuccessful).isTrue()
        assertThat(response.body()?.token).isEqualTo("test-token")
        assertThat(response.body()?.user?.username).isEqualTo("testuser")
        
        // Verify request
        val recordedRequest = mockWebServer.takeRequest()
        assertThat(recordedRequest.method).isEqualTo("POST")
        assertThat(recordedRequest.path).isEqualTo("/api/auth/login")
        assertThat(recordedRequest.getHeader("Content-Type")).contains("application/json")
        
        val requestBody = gson.fromJson(recordedRequest.body.readUtf8(), LoginRequest::class.java)
        assertThat(requestBody.username).isEqualTo("testuser")
        assertThat(requestBody.password).isEqualTo("testpass")
    }
    
    @Test
    fun `getAudiobook includes auth header`() = runBlocking {
        // Given
        val audiobook = createTestAudiobook()
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(gson.toJson(audiobook))
        )
        
        // When
        val response = api.getAudiobook(123)
        
        // Then
        assertThat(response.isSuccessful).isTrue()
        assertThat(response.body()?.id).isEqualTo(123)
        
        // Verify auth header
        val recordedRequest = mockWebServer.takeRequest()
        assertThat(recordedRequest.getHeader("Authorization")).isEqualTo("Bearer test-token")
    }
    
    @Test
    fun `updateProgress sends correct data`() = runBlocking {
        // Given
        val progressRequest = ProgressUpdateRequest(
            position = 1500,
            completed = 0,
            state = "playing"
        )
        
        mockWebServer.enqueue(MockResponse().setResponseCode(200))
        
        // When
        val response = api.updateProgress(123, progressRequest)
        
        // Then
        assertThat(response.isSuccessful).isTrue()
        
        // Verify request
        val recordedRequest = mockWebServer.takeRequest()
        assertThat(recordedRequest.method).isEqualTo("POST")
        assertThat(recordedRequest.path).isEqualTo("/api/audiobooks/123/progress")
        
        val requestBody = gson.fromJson(recordedRequest.body.readUtf8(), ProgressUpdateRequest::class.java)
        assertThat(requestBody.position).isEqualTo(1500)
        assertThat(requestBody.state).isEqualTo("playing")
    }
    
    @Test
    fun `getInProgress handles empty response`() = runBlocking {
        // Given
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("[]")
        )
        
        // When
        val response = api.getInProgress(10)
        
        // Then
        assertThat(response.isSuccessful).isTrue()
        assertThat(response.body()).isEmpty()
    }
    
    private fun createTestUser() = com.sappho.audiobooks.domain.model.User(
        id = 1,
        username = "testuser",
        email = "test@example.com",
        displayName = "Test User",
        isAdmin = 0,
        avatar = null,
        createdAt = "2024-01-01"
    )
    
    private fun createTestAudiobook() = com.sappho.audiobooks.domain.model.Audiobook(
        id = 123,
        title = "Test Book",
        subtitle = null,
        author = "Test Author",
        narrator = "Test Narrator",
        series = null,
        seriesPosition = null,
        duration = 3600,
        genre = "Fiction",
        tags = null,
        publishYear = 2024,
        copyrightYear = null,
        publisher = null,
        isbn = null,
        asin = null,
        language = "en",
        rating = null,
        userRating = null,
        averageRating = null,
        abridged = 0,
        description = "Test description",
        coverImage = null,
        fileCount = 1,
        isMultiFile = 0,
        createdAt = "2024-01-01",
        progress = null,
        chapters = null,
        isFavorite = false
    )

    private suspend fun sent(call: suspend () -> Unit): String {
        mockWebServer.enqueue(MockResponse().setBody("{}"))
        call()
        return mockWebServer.takeRequest().let { "${it.method} ${it.path} ${it.body.readUtf8()}".trim() }
    }

    @Test
    fun `taking the finished mark off answers the place the book is back at`() = runBlocking {
        mockWebServer.enqueue(MockResponse().setBody("""{"position": 1234, "completed": 0}"""))

        assertThat(api.removeFinished(7).body()).isEqualTo(Progress(position = 1234, completed = 0))

        val request = mockWebServer.takeRequest()
        assertThat("${request.method} ${request.path}").isEqualTo("DELETE /api/audiobooks/7/finished")
    }

    @Test
    fun `collections say who may add and remove, and older servers leave it out`() = runBlocking {
        fun answer(body: String) = mockWebServer.enqueue(MockResponse().setBody(body))

        answer("""[{"id": 1, "name": "A", "user_id": 2, "is_public": 1, "is_owner": 0, "allow_adds": 1, "can_add": 1},
                   {"id": 2, "name": "B", "user_id": 2, "is_public": 1, "is_owner": 0}]""")
        val (open, older) = api.getCollections().body()!!
        assertThat(listOf(open.allowAdds, open.canAdd)).containsExactly(1, 1)
        assertThat(listOf(older.allowAdds, older.canAdd)).containsExactly(null, null)

        answer("""{"id": 1, "name": "A", "user_id": 2, "is_public": 1, "is_owner": 0, "allow_adds": 0, "can_add": 0,
                   "books": [{"id": 5, "title": "T", "can_remove": 1}, {"id": 6, "title": "U", "can_remove": 0},
                             {"id": 7, "title": "V"}]}""")
        val detail = api.getCollection(1).body()!!
        assertThat(listOf(detail.allowAdds, detail.canAdd)).containsExactly(0, 0)
        assertThat(detail.books.map { it.canRemove }).containsExactly(1, 0, null).inOrder()

        answer("""[{"id": 1, "name": "A", "contains_book": 1, "allow_adds": 1, "can_add": 1, "can_remove": 0},
                   {"id": 2, "name": "B", "contains_book": 0}]""")
        assertThat(api.getCollectionsForBook(5).body()).containsExactly(
            CollectionForBook(1, "A", containsBook = 1, allowAdds = 1, canAdd = 1, canRemove = 0),
            CollectionForBook(2, "B", containsBook = 0)
        ).inOrder()
    }

    @Test
    fun `collections are saved with who may add`() = runBlocking {
        assertThat(sent { api.createCollection(CreateCollectionRequest("A", isPublic = true, allowAdds = true)) })
            .isEqualTo("""POST /api/collections {"name":"A","is_public":true,"allow_adds":true}""")
        assertThat(sent { api.updateCollection(3, UpdateCollectionRequest("A", isPublic = true, allowAdds = false)) })
            .isEqualTo("""PUT /api/collections/3 {"name":"A","is_public":true,"allow_adds":false}""")
        // Not known from an older server, so not sent to it either
        assertThat(sent { api.updateCollection(3, UpdateCollectionRequest("A", isPublic = true)) })
            .isEqualTo("""PUT /api/collections/3 {"name":"A","is_public":true}""")
    }

    @Test
    fun `wishlist is read with names, rights and no list for people who may not see it`() = runBlocking {
        mockWebServer.enqueue(MockResponse().setBody("""
            {"wishlist": {"name": "Wishlist", "is_public": true, "can_manage": false, "items": [
              {"id": 7, "text": "Tin Harbour", "added_by": "Ann", "can_edit": true, "created_at": "2026-12-25"},
              {"id": 8, "text": "Salt and Lantern", "added_by": null, "can_edit": false}]},
             "can_create": false}
        """))
        mockWebServer.enqueue(MockResponse().setBody("""{"wishlist": null, "can_create": true}"""))

        assertThat(api.getWishlist().body()).isEqualTo(
            WishlistResponse(
                wishlist = Wishlist(
                    name = "Wishlist",
                    isPublic = true,
                    canManage = false,
                    items = listOf(
                        WishlistItem(7, "Tin Harbour", "Ann", canEdit = true),
                        WishlistItem(8, "Salt and Lantern", null, canEdit = false)
                    )
                ),
                canCreate = false
            )
        )
        assertThat(mockWebServer.takeRequest().path).isEqualTo("/api/wishlist")
        assertThat(api.getWishlist().body()).isEqualTo(WishlistResponse(wishlist = null, canCreate = true))
    }

    @Test
    fun `wishlist changes go to their endpoints and leave out what was not changed`() = runBlocking {
        assertThat(sent { api.createWishlist(WishlistSettingsRequest("Wishlist", false)) })
            .isEqualTo("""POST /api/wishlist {"name":"Wishlist","is_public":false}""")
        assertThat(sent { api.updateWishlist(WishlistSettingsRequest(name = "Wishes")) })
            .isEqualTo("""PUT /api/wishlist {"name":"Wishes"}""")
        assertThat(sent { api.updateWishlist(WishlistSettingsRequest(isPublic = false)) })
            .isEqualTo("""PUT /api/wishlist {"is_public":false}""")
        assertThat(sent { api.deleteWishlist() }).isEqualTo("DELETE /api/wishlist")
        assertThat(sent { api.reorderWishlist(WishlistOrderRequest(listOf(3, 1, 2))) })
            .isEqualTo("""PUT /api/wishlist/order {"order":[3,1,2]}""")
        assertThat(sent { api.addWishlistItem(WishlistItemRequest("New")) })
            .isEqualTo("""POST /api/wishlist/items {"text":"New"}""")
        assertThat(sent { api.updateWishlistItem(7, WishlistItemRequest("Newer")) })
            .isEqualTo("""PUT /api/wishlist/items/7 {"text":"Newer"}""")
        assertThat(sent { api.removeWishlistItem(7) }).isEqualTo("DELETE /api/wishlist/items/7")
    }
}
