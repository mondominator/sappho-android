package com.sappho.audiobooks.download

import android.content.Context
import com.google.common.truth.Truth.assertThat
import com.sappho.audiobooks.domain.model.Audiobook
import com.sappho.audiobooks.domain.model.Chapter
import com.sappho.audiobooks.domain.model.Progress
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import com.sappho.audiobooks.data.repository.AuthRepository
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class DownloadManagerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var downloadManager: DownloadManager
    private val context = mockk<Context>(relaxed = true)
    private val authRepository = mockk<AuthRepository>(relaxed = true)
    private val testDispatcher = StandardTestDispatcher()
    private var account: String? = "https://server-a#1"

    @Before
    fun setup() {
        every { context.filesDir } returns tmp.root
        every { authRepository.getAccountKeySync() } answers { account }

        downloadManager = DownloadManager(context, authRepository)
    }

    private fun newManager() = DownloadManager(context, authRepository)

    @Test
    fun `should track download state correctly`() = runTest(testDispatcher) {
        // Given
        val audiobookId = 123

        // When
        downloadManager.updateDownloadStateExternal(audiobookId, DownloadState(
            audiobookId = audiobookId,
            progress = 0.5f,
            isDownloading = true,
            isCompleted = false
        ))

        // Then
        val states = downloadManager.downloadStates.value
        assertThat(states[audiobookId]?.progress).isEqualTo(0.5f)
        assertThat(states[audiobookId]?.isDownloading).isTrue()
    }

    @Test
    fun `should clear download error correctly`() = runTest(testDispatcher) {
        // Given
        val audiobookId = 123
        downloadManager.updateDownloadStateExternal(audiobookId, DownloadState(
            audiobookId = audiobookId,
            progress = 0f,
            isDownloading = false,
            isCompleted = false,
            error = "Download failed"
        ))

        // When
        downloadManager.clearDownloadError(audiobookId)

        // Then
        val states = downloadManager.downloadStates.value
        assertThat(states[audiobookId]?.error).isNull()
    }

    @Test
    fun `should clear all download errors correctly`() = runTest(testDispatcher) {
        // Given
        downloadManager.updateDownloadStateExternal(123, DownloadState(
            audiobookId = 123,
            progress = 0f,
            isDownloading = false,
            isCompleted = false,
            error = "Error 1"
        ))
        downloadManager.updateDownloadStateExternal(456, DownloadState(
            audiobookId = 456,
            progress = 0f,
            isDownloading = false,
            isCompleted = false,
            error = "Error 2"
        ))

        // When
        downloadManager.clearAllDownloadErrors()

        // Then
        val states = downloadManager.downloadStates.value
        assertThat(states[123]?.error).isNull()
        assertThat(states[456]?.error).isNull()
    }

    @Test
    fun `should save offline progress correctly`() = runTest(testDispatcher) {
        // Given
        val audiobookId = 123
        val position = 1500

        // When
        downloadManager.saveOfflineProgress(audiobookId, position)

        // Then
        val pendingProgress = downloadManager.pendingProgress.value
        assertThat(pendingProgress[audiobookId]?.position).isEqualTo(position)
        assertThat(downloadManager.getPendingProgressCount()).isEqualTo(1)
    }

    @Test
    fun `should clear pending progress correctly`() = runTest(testDispatcher) {
        // Given
        val audiobookId = 123
        downloadManager.saveOfflineProgress(audiobookId, 1500)

        // When
        downloadManager.clearPendingProgress(audiobookId)

        // Then
        assertThat(downloadManager.getPendingProgressCount()).isEqualTo(0)
    }

    @Test
    fun `should check download status correctly`() {
        // Given
        val audiobook = createSampleAudiobook(123)
        downloadManager.saveDownloadedBook(
            audiobook = audiobook,
            filePath = "/path/to/file.m4b",
            fileSize = 1000000L,
            chapters = emptyList()
        )

        // When & Then
        assertThat(downloadManager.isDownloaded(123)).isTrue()
        assertThat(downloadManager.isDownloaded(456)).isFalse()
        assertThat(downloadManager.getLocalFilePath(123)).isEqualTo("/path/to/file.m4b")
        assertThat(downloadManager.getLocalFilePath(456)).isNull()
    }

    @Test
    fun `should delete download correctly`() = runTest(testDispatcher) {
        // Given
        val audiobook = createSampleAudiobook(123)
        val mockFile = mockk<File> {
            every { exists() } returns true
            every { delete() } returns true
        }
        
        downloadManager.saveDownloadedBook(
            audiobook = audiobook,
            filePath = "/path/to/file.m4b",
            fileSize = 1000000L,
            chapters = emptyList()
        )

        // When
        val result = downloadManager.deleteDownload(123)

        // Then
        assertThat(result).isTrue()
        assertThat(downloadManager.isDownloaded(123)).isFalse()
    }

    // --- Account scoping (queue + downloads tied to server + user) ---

    @Test
    fun `pending progress is tagged with the account and hidden from other accounts`() {
        downloadManager.saveOfflineProgress(7, 1200)
        assertThat(downloadManager.getPendingProgressList().single().accountKey).isEqualTo("https://server-a#1")

        // A different user signs in on the same install
        account = "https://server-a#2"
        downloadManager.onAccountChanged()

        assertThat(downloadManager.getPendingProgressList()).isEmpty()
        assertThat(downloadManager.pendingProgress.value).isEmpty()
    }

    @Test
    fun `pending progress survives a restart and returns when the same account signs back in`() {
        downloadManager.saveOfflineProgress(7, 1200)
        account = null
        downloadManager.onAccountChanged()
        assertThat(downloadManager.getPendingProgressList()).isEmpty()

        account = "https://server-a#1"
        val restarted = newManager()
        assertThat(restarted.getPendingProgressList().map { it.audiobookId to it.position })
            .containsExactly(7 to 1200)
    }

    @Test
    fun `logout clears only the signed-out account's queue`() {
        downloadManager.saveOfflineProgress(7, 1200)
        account = "https://server-b#1"
        downloadManager.onAccountChanged()
        downloadManager.saveOfflineProgress(7, 50)

        downloadManager.clearPendingProgressForAccount("https://server-b#1")
        assertThat(downloadManager.getPendingProgressList()).isEmpty()

        account = "https://server-a#1"
        downloadManager.onAccountChanged()
        assertThat(downloadManager.getPendingProgressList().single().position).isEqualTo(1200)
    }

    @Test
    fun `no account means nothing is queued`() {
        account = null
        downloadManager.onAccountChanged()
        downloadManager.saveOfflineProgress(7, 1200)
        assertThat(downloadManager.getPendingProgressCount()).isEqualTo(0)
    }

    @Test
    fun `clearPendingProgressIfUnchanged keeps a newer position recorded during the sync`() {
        downloadManager.saveOfflineProgress(7, 100)
        val sent = downloadManager.getPendingProgressList().single()
        Thread.sleep(2) // distinct timestamp
        downloadManager.saveOfflineProgress(7, 200) // recorded while the replay was in flight

        downloadManager.clearPendingProgressIfUnchanged(sent)

        assertThat(downloadManager.getPendingProgressList().single().position).isEqualTo(200)
    }

    @Test
    fun `downloads are scoped per account and same book id on two servers does not collide`() {
        val fileA = tmp.newFile("a.m4b")
        downloadManager.saveDownloadedBook(createSampleAudiobook(5), fileA.absolutePath, 1, emptyList())
        assertThat(downloadManager.getLocalFilePath(5)).isEqualTo(fileA.absolutePath)

        account = "https://server-b#1"
        downloadManager.onAccountChanged()
        assertThat(downloadManager.isDownloaded(5)).isFalse()
        assertThat(downloadManager.getLocalFilePath(5)).isNull()

        // Kept on disk, back when account A returns
        account = "https://server-a#1"
        downloadManager.onAccountChanged()
        assertThat(downloadManager.getLocalFilePath(5)).isEqualTo(fileA.absolutePath)
    }

    @Test
    fun `account download dirs differ per account`() {
        val dirA = downloadManager.downloadsDirForCurrentAccount()
        account = "https://server-b#1"
        val dirB = downloadManager.downloadsDirForCurrentAccount()
        assertThat(dirA).isNotEqualTo(dirB)
        assertThat(dirA!!.parentFile!!.name).isEqualTo("audiobooks")
    }

    @Test
    fun `legacy untagged entries are adopted by the signed-in account`() {
        val file = tmp.newFile("legacy.m4b")
        File(tmp.root, "downloads_metadata.json").writeText(
            com.google.gson.Gson().toJson(listOf(mapOf(
                "audiobook" to createSampleAudiobook(9),
                "filePath" to file.absolutePath,
                "fileSize" to 1,
                "downloadedAt" to 1
            )))
        )
        File(tmp.root, "pending_progress.json").writeText(
            """[{"audiobookId":9,"position":321,"timestamp":1}]"""
        )

        val manager = newManager()

        assertThat(manager.getLocalFilePath(9)).isEqualTo(file.absolutePath)
        assertThat(manager.getPendingProgressList().single().accountKey).isEqualTo("https://server-a#1")
    }

    @Test
    fun `stale download is skipped for playback until replaced`() {
        val file = tmp.newFile("b.m4b")
        downloadManager.saveDownloadedBook(createSampleAudiobook(5), file.absolutePath, 1, emptyList())
        downloadManager.markStale(5)
        assertThat(downloadManager.getLocalFilePath(5)).isNull()

        downloadManager.saveDownloadedBook(createSampleAudiobook(5), file.absolutePath, 2, emptyList())
        assertThat(downloadManager.getLocalFilePath(5)).isEqualTo(file.absolutePath)
    }

    @Test
    fun `orphan sweep removes untracked files and old partial ones`() {
        val root = File(tmp.root, "audiobooks/abc").apply { mkdirs() }
        val weeksAgo = System.currentTimeMillis() - 14 * 24 * 60 * 60 * 1000L
        fun file(name: String) = File(root, name).apply { writeText("x") }
        val tracked = file("audiobook_1.m4b").apply { setLastModified(weeksAgo) }
        file("audiobook_2.m4b")
        file("audiobook_3.m4b.part")
        file("audiobook_3.m4b.part.etag").setLastModified(weeksAgo)
        file("audiobook_4.m4b.part").setLastModified(weeksAgo)
        file("audiobook_4.m4b.part.etag").setLastModified(weeksAgo)
        downloadManager.saveDownloadedBook(createSampleAudiobook(1), tracked.absolutePath, 1, emptyList())

        downloadManager.sweepOrphanedFiles()

        assertThat(root.list()).asList()
            .containsExactly("audiobook_1.m4b", "audiobook_3.m4b.part", "audiobook_3.m4b.part.etag")
    }

    @Test
    fun `the lists on disk are replaced, never written over`() {
        val file = tmp.newFile("b.m4b")
        for (name in listOf("downloads_metadata.json", "pending_progress.json")) {
            val onDisk = File(tmp.root, name).apply { writeText("[]") }
            // Stays with the old file when a new one takes its place
            val old = File(tmp.root, "$name.old")
            Files.createLink(old.toPath(), onDisk.toPath())

            downloadManager.saveDownloadedBook(createSampleAudiobook(5), file.absolutePath, 1, emptyList())
            downloadManager.saveOfflineProgress(5, 100)

            assertThat(old.readText()).isEqualTo("[]")
            assertThat(onDisk.readText()).contains("position")
        }
    }

    @Test
    fun `the download played last comes first, for each account its own`() {
        fun download(id: Int, position: Int = 0, completed: Int = 0) = downloadManager.saveDownloadedBook(
            createSampleAudiobook(id).copy(progress = Progress(position = position, completed = completed)),
            tmp.newFile("$account-$id.m4b".replace('/', '_')).absolutePath, 1, emptyList()
        )
        download(1)
        download(2)
        assertThat(downloadManager.lastPlayedDownload()).isNull() // nobody has listened yet
        download(3, position = 50) // listened to before this was remembered
        assertThat(downloadManager.lastPlayedDownload()!!.audiobook.id).isEqualTo(3)

        downloadManager.markPlayed(2)
        Thread.sleep(5)
        downloadManager.markPlayed(1)
        val reopened = newManager()
        assertThat(reopened.lastPlayedDownload()!!.audiobook.id).isEqualTo(1)
        assertThat(reopened.playableDownloads().map { it.audiobook.id }).containsExactly(1, 2, 3).inOrder()

        downloadManager.saveOfflineFinished(1)
        assertThat(downloadManager.lastPlayedDownload()!!.audiobook.id).isEqualTo(2)

        account = "https://server-b#1"
        downloadManager.onAccountChanged()
        assertThat(downloadManager.playableDownloads()).isEmpty()
        assertThat(downloadManager.lastPlayedDownload()).isNull()
    }

    @Test
    fun `taking the finished mark off drops the queue and resets the downloaded copy`() {
        val file = File(tmp.root, "book.m4b").apply { writeText("x") }
        val finished = createSampleAudiobook(7).copy(progress = Progress(position = 0, completed = 1))
        downloadManager.saveDownloadedBook(finished, file.absolutePath, 1, emptyList())
        downloadManager.saveOfflineProgress(7, 3_590)

        downloadManager.onFinishedMarkRemoved(7, 1_200)

        assertThat(downloadManager.getPendingProgressList()).isEmpty()
        assertThat(newManager().getPendingProgressList()).isEmpty()
        val progress = newManager().getDownloadedBook(7)!!.audiobook.progress!!
        assertThat(progress.position to progress.completed).isEqualTo(1_200 to 0)
    }

    @Test
    fun `a book finished offline stays finished whatever is played after`() {
        val file = File(tmp.root, "book.m4b").apply { writeText("x") }
        downloadManager.saveDownloadedBook(createSampleAudiobook(7), file.absolutePath, 1, emptyList())
        downloadManager.saveOfflineProgress(7, 3_500)

        downloadManager.saveOfflineFinished(7)
        assertThat(newManager().getPendingProgressList().single().let { it.position to it.completed }).isEqualTo(0 to 1)
        assertThat(newManager().getDownloadedBook(7)!!.audiobook.progress!!.completed).isEqualTo(1)

        downloadManager.saveOfflineProgress(7, 90) // listening again, still offline
        assertThat(downloadManager.getPendingProgressList().single().let { it.position to it.completed }).isEqualTo(90 to 1)

        downloadManager.onPlaceSaved(7, 120) // the server has the place, not that it was finished
        assertThat(downloadManager.getPendingProgressList().single().let { it.position to it.completed }).isEqualTo(120 to 1)
    }

    @Test
    fun `a place the server has does not wait any more`() {
        downloadManager.saveOfflineProgress(7, 3_500)
        downloadManager.onPlaceSaved(7, 3_510)
        assertThat(newManager().getPendingProgressList()).isEmpty()
    }

    @Test
    fun `what the server has is remembered, and a replay never takes it back`() {
        downloadManager.onReplayed(PendingProgress(7, 3_000, timestamp = 1, accountKey = account))
        assertThat(downloadManager.knownServerPlace(7)).isNull() // it may have a further one

        downloadManager.onPlaceSaved(7, 3_600)
        downloadManager.onReplayed(PendingProgress(7, 3_100, timestamp = 1, accountKey = account))
        downloadManager.onPlaceSaved(7, 3_200, isReplay = true)
        assertThat(downloadManager.knownServerPlace(7)).isEqualTo(3_600)
        downloadManager.onReplayed(PendingProgress(7, 4_000, timestamp = 1, accountKey = account))
        assertThat(downloadManager.knownServerPlace(7)).isEqualTo(4_000)

        account = "https://server-b#1"
        assertThat(downloadManager.knownServerPlace(7)).isNull()
    }

    private fun createSampleAudiobook(id: Int): Audiobook {
        return Audiobook(
            id = id,
            title = "Test Audiobook",
            author = "Test Author",
            duration = 3600,
            coverImage = null,
            description = null,
            progress = Progress(position = 0, completed = 0),
            isMultiFile = 0,
            narrator = null,
            series = null,
            seriesPosition = null,
            genre = null,
            tags = null,
            publishYear = null,
            copyrightYear = null,
            publisher = null,
            isbn = null,
            asin = null,
            language = null,
            rating = null,
            subtitle = null,
            abridged = null,
            fileCount = 1,
            createdAt = "2024-01-01"
        )
    }
}