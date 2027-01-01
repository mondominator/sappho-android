package com.sappho.audiobooks.presentation.detail

import android.widget.Toast
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sappho.audiobooks.presentation.components.BookSourceLine
import com.sappho.audiobooks.domain.model.Progress
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RemoveDone
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.StarHalf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.ui.window.Dialog
import com.sappho.audiobooks.data.remote.AudiobookUpdateRequest
import com.sappho.audiobooks.data.remote.ChapterUpdate
import com.sappho.audiobooks.data.remote.MetadataSearchResult
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.sappho.audiobooks.presentation.theme.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import coil.compose.AsyncImage
import com.sappho.audiobooks.data.remote.ReviewItem
import com.sappho.audiobooks.service.AudioPlaybackService
import com.sappho.audiobooks.service.DownloadService
import com.sappho.audiobooks.util.HapticPatterns
import com.sappho.audiobooks.util.formatRelativeTime

@Composable
fun AudiobookDetailScreen(
    audiobookId: Int,
    onBackClick: () -> Unit,
    onPlayClick: (Int, Int?) -> Unit = { _, _ -> },
    onAuthorClick: (String) -> Unit = {},
    onSeriesClick: (String) -> Unit = {},
    isAdmin: Boolean = false,
    viewModel: AudiobookDetailViewModel = hiltViewModel()
) {
    val requestNotificationPermission = com.sappho.audiobooks.presentation.components.rememberNotificationPermissionRequest()
    val audiobook by viewModel.audiobook.collectAsStateWithLifecycle()
    val progress by viewModel.progress.collectAsStateWithLifecycle()
    val isProgressLoading by viewModel.isProgressLoading.collectAsStateWithLifecycle()
    val chapters by viewModel.chapters.collectAsStateWithLifecycle()
    val files by viewModel.files.collectAsStateWithLifecycle()
    val serverUrl by viewModel.serverUrl.collectAsStateWithLifecycle()
    val coverVersion by viewModel.coverVersion.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val isOffline by viewModel.isOffline.collectAsStateWithLifecycle()
    val isFavorite by viewModel.isFavorite.collectAsStateWithLifecycle()
    val isTogglingFavorite by viewModel.isTogglingFavorite.collectAsStateWithLifecycle()
    val userRating by viewModel.userRating.collectAsStateWithLifecycle()
    val averageRating by viewModel.averageRating.collectAsStateWithLifecycle()
    val isUpdatingRating by viewModel.isUpdatingRating.collectAsStateWithLifecycle()
    val reviews by viewModel.reviews.collectAsStateWithLifecycle()
    val userReviewText by viewModel.userReviewText.collectAsStateWithLifecycle()
    val currentUserId by viewModel.currentUserId.collectAsStateWithLifecycle()
    val isSavingMetadata by viewModel.isSavingMetadata.collectAsStateWithLifecycle()
    val metadataSaveResult by viewModel.metadataSaveResult.collectAsStateWithLifecycle()
    val isSearchingMetadata by viewModel.isSearchingMetadata.collectAsStateWithLifecycle()
    val metadataSearchResults by viewModel.metadataSearchResults.collectAsStateWithLifecycle()
    val metadataSearchError by viewModel.metadataSearchError.collectAsStateWithLifecycle()
    val isEmbeddingMetadata by viewModel.isEmbeddingMetadata.collectAsStateWithLifecycle()
    val embedMetadataResult by viewModel.embedMetadataResult.collectAsStateWithLifecycle()
    val isSavingChapters by viewModel.isSavingChapters.collectAsStateWithLifecycle()
    val chapterSaveResult by viewModel.chapterSaveResult.collectAsStateWithLifecycle()
    val isFetchingChapters by viewModel.isFetchingChapters.collectAsStateWithLifecycle()
    val fetchChaptersResult by viewModel.fetchChaptersResult.collectAsStateWithLifecycle()
    val isDeletingFile by viewModel.isDeletingFile.collectAsStateWithLifecycle()
    val deleteFileError by viewModel.deleteFileError.collectAsStateWithLifecycle()
    var showChaptersDialog by remember { mutableStateOf(false) }
    var fileToDelete by remember { mutableStateOf<com.sappho.audiobooks.domain.model.DirectoryFile?>(null) }
    var showEditMetadataDialog by remember { mutableStateOf(false) }
    var showCollectionsDialog by remember { mutableStateOf(false) }
    var showDeleteBookDialog by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showRemoveDownloadConfirm by remember { mutableStateOf(false) }
    val isRefreshingMetadata by viewModel.isRefreshingMetadata.collectAsStateWithLifecycle()
    val refreshMetadataResult by viewModel.refreshMetadataResult.collectAsStateWithLifecycle()
    val isConverting by viewModel.isConverting.collectAsStateWithLifecycle()
    val convertResult by viewModel.convertResult.collectAsStateWithLifecycle()
    val conversionProgress by viewModel.conversionProgress.collectAsStateWithLifecycle()

    val collections by viewModel.collections.collectAsStateWithLifecycle()
    val bookCollections by viewModel.bookCollections.collectAsStateWithLifecycle()
    val lockedCollections by viewModel.lockedCollections.collectAsStateWithLifecycle()
    val isLoadingCollections by viewModel.isLoadingCollections.collectAsStateWithLifecycle()

    // AI Recap (Catch Up)
    val isAiConfigured by viewModel.isAiConfigured.collectAsStateWithLifecycle()
    val recap by viewModel.recap.collectAsStateWithLifecycle()
    val isLoadingRecap by viewModel.isLoadingRecap.collectAsStateWithLifecycle()
    val recapError by viewModel.recapError.collectAsStateWithLifecycle()
    val previousBookCompleted by viewModel.previousBookCompleted.collectAsStateWithLifecycle()
    var showRecapDialog by remember { mutableStateOf(false) }
    var isDescriptionExpanded by remember { mutableStateOf(false) }
    var showRatingPicker by remember { mutableStateOf(false) }
    var showReviewsDropdown by remember { mutableStateOf(false) }

    // Check if this audiobook is currently playing or loaded
    val currentAudiobook by viewModel.playerState.currentAudiobook.collectAsStateWithLifecycle()
    val isPlaying by viewModel.playerState.isPlaying.collectAsStateWithLifecycle()
    val currentPosition by viewModel.playerState.currentPosition.collectAsStateWithLifecycle()
    val isThisBookLoaded = currentAudiobook?.id == audiobookId
    val isThisBookPlaying = isThisBookLoaded && isPlaying

    // Download state
    val downloadStates by viewModel.downloadStates.collectAsStateWithLifecycle()
    val downloadState = downloadStates[audiobookId]
    val isDownloaded = viewModel.isDownloaded(audiobookId)
    val isDownloading = downloadState?.isDownloading == true
    val downloadProgress = downloadState?.progress ?: 0f
    val downloadError = downloadState?.error
    val hasDownloadError = !downloadError.isNullOrBlank() && !isDownloading
    val context = LocalContext.current

    // Books mirrored from a linked server are read-only here: the server
    // refuses edits, deletes, conversions and file changes (409).
    val canManageBook = isAdmin && audiobook?.isRemote != true
    // A downloaded copy still plays while the linked server is offline.
    val isRemoteOfflineHere = audiobook?.isRemoteOffline == true && !isDownloaded

    LaunchedEffect(audiobookId) {
        viewModel.loadAudiobook(audiobookId)
        viewModel.checkAiStatus()
        viewModel.checkPreviousBookStatus(audiobookId)
        if (isAdmin) viewModel.checkExistingConversion(audiobookId)
    }

    // Handle system back button
    BackHandler { onBackClick() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SapphoBackground)
    ) {
        if (isLoading) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = SapphoInfo)
            }
        } else {
            audiobook?.let { book ->
                // Adaptive layout for tablets
                val screenSize = rememberScreenSize()
                val horizontalPadding = when (screenSize) {
                    ScreenSize.COMPACT -> 0.dp
                    ScreenSize.MEDIUM -> 48.dp
                    ScreenSize.EXPANDED -> 120.dp
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 80.dp)
                        .padding(horizontal = horizontalPadding)
                ) {
                    // Back Button and Edit Button (admin only)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val backHaptic = HapticPatterns.navigationAction()
                        OutlinedButton(
                            onClick = { 
                                backHaptic()
                                onBackClick() 
                            },
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = SapphoIconDefault
                            ),
                            border = BorderStroke(1.dp, SapphoProgressTrack),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ArrowBack,
                                contentDescription = "Back",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Back", fontSize = 14.sp)
                        }

                        // Edit button (admin only)
                        if (canManageBook && !isOffline) {
                            val editHaptic = HapticPatterns.buttonPress()
                            OutlinedButton(
                                onClick = { 
                                    editHaptic()
                                    showEditMetadataDialog = true 
                                },
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = SapphoInfo
                                ),
                                border = BorderStroke(1.dp, SapphoInfo.copy(alpha = 0.3f)),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = "Edit",
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Edit", fontSize = 14.sp)
                            }
                        }
                    }

                    // Offline Banner
                    if (isOffline && isDownloaded) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .background(
                                    SapphoWarning.copy(alpha = 0.2f),
                                    RoundedCornerShape(8.dp)
                                )
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CloudOff,
                                contentDescription = SapphoAccessibility.ContentDescriptions.OFFLINE,
                                tint = SapphoWarning,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "Offline mode",
                                fontSize = 14.sp,
                                color = SapphoWarning
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                    }

                    // Download Error Banner
                    if (hasDownloadError) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .background(
                                    SapphoError.copy(alpha = 0.2f),
                                    RoundedCornerShape(8.dp)
                                )
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Download,
                                    contentDescription = "Download failed",
                                    tint = SapphoError,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column {
                                    Text(
                                        text = "Download failed",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = SapphoError
                                    )
                                    Text(
                                        text = downloadError ?: "Unknown error",
                                        fontSize = 12.sp,
                                        color = LegacyRedLight,
                                        maxLines = 2
                                    )
                                }
                            }
                            TextButton(
                                onClick = { viewModel.clearDownloadError(audiobookId) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Dismiss",
                                    tint = SapphoError,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                    }

                    // Cover Image with Progress
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier.size(320.dp)
                        ) {
                            // Cover with shadow
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .shadow(
                                        elevation = 60.dp,
                                        shape = RoundedCornerShape(20.dp),
                                        spotColor = Color.Black.copy(alpha = 0.6f)
                                    )
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(SapphoProgressTrack)
                            ) {
                                if (book.coverImage != null && serverUrl != null) {
                                    // Let Coil try to load - use coverVersion for cache busting after metadata updates
                                    val coverUrl = com.sappho.audiobooks.util.buildCoverUrl(
                                        serverUrl!!, book.id, com.sappho.audiobooks.util.COVER_WIDTH_DETAIL,
                                        if (coverVersion > 0) coverVersion.toString() else null
                                    )
                                    AsyncImage(
                                        model = coverUrl,
                                        contentDescription = book.title,
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Fit
                                    )
                                } else {
                                    // Show placeholder when no cover available
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = book.title.take(2),
                                            fontSize = 72.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = SapphoInfo
                                        )
                                    }
                                }
                            }

                            // Reading list button overlay (top-right)
                            if (!isOffline) {
                                IconButton(
                                    onClick = { viewModel.toggleFavorite() },
                                    enabled = !isTogglingFavorite,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(12.dp)
                                        .size(40.dp)
                                        .background(Color.Black.copy(alpha = 0.5f), CircleShape)
                                ) {
                                    if (isTogglingFavorite) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(20.dp),
                                            color = SapphoInfo,
                                            strokeWidth = 2.dp
                                        )
                                    } else {
                                        Icon(
                                            imageVector = if (isFavorite) Icons.Filled.BookmarkAdded else Icons.Filled.BookmarkBorder,
                                            contentDescription = if (isFavorite) "Remove from reading list" else "Add to reading list",
                                            tint = if (isFavorite) SapphoInfo else Color.White,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                            }

                            // Progress bar overlay at bottom - use live position when this book is playing
                            val progressData = if (isThisBookLoaded && currentPosition > 0) {
                                progress?.copy(position = currentPosition.toInt()) ?: Progress(position = currentPosition.toInt(), completed = 0)
                            } else {
                                progress
                            }
                            val hasProgress = progressData != null &&
                                              book.duration != null &&
                                              book.duration > 0 &&
                                              (progressData.position > 0 || progressData.completed == 1)

                            if (hasProgress && progressData != null) {
                                val duration = book.duration!!
                                val isCompleted = progressData.completed == 1
                                val progressPercent = if (isCompleted) {
                                    1f
                                } else {
                                    (progressData.position.toFloat() / duration.toFloat()).coerceIn(0.01f, 1f)
                                }

                                // Background bar (dark)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .align(Alignment.BottomCenter)
                                        .clip(RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp))
                                        .background(Color.Black.copy(alpha = 0.5f))
                                ) {
                                    // Progress fill bar (colored gradient)
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(progressPercent)
                                            .fillMaxHeight()
                                            .background(
                                                if (isCompleted) {
                                                    Brush.horizontalGradient(
                                                        listOf(SapphoSuccess, LegacyGreenLight)
                                                    )
                                                } else {
                                                    Brush.horizontalGradient(
                                                        listOf(SapphoInfo, LegacyBlueLight)
                                                    )
                                                }
                                            )
                                    )
                                }
                            }
                        }
                    }

                    // Linked-server source line (remote books only)
                    BookSourceLine(
                        book = book,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 24.dp, end = 24.dp, top = 16.dp)
                    )

                    // Rating Section (below cover, only when online)
                    if (!isOffline) {
                        // Close picker on back press
                        BackHandler(enabled = showRatingPicker) {
                            showRatingPicker = false
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            // Main row: Average rating + Rate button
                            Row(
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Show average rating
                                averageRating?.let { avg ->
                                    if (avg.count > 0) {
                                        Icon(
                                            imageVector = Icons.Filled.Star,
                                            contentDescription = null,
                                            tint = SapphoStarFilled,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = String.format(java.util.Locale.US, "%.1f", avg.average ?: 0f),
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = SapphoText
                                        )
                                        Spacer(modifier = Modifier.width(16.dp))
                                    }
                                }

                                // Rate button - filled star if rated, outline with "Rate" if not
                                Box(
                                    modifier = Modifier
                                        .border(
                                            width = 1.dp,
                                            color = if (userRating != null) SapphoStarFilled.copy(alpha = 0.5f) else SapphoTextMuted.copy(alpha = 0.3f),
                                            shape = RoundedCornerShape(16.dp)
                                        )
                                        .clip(RoundedCornerShape(16.dp))
                                        .clickable { showRatingPicker = !showRatingPicker }
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isUpdatingRating) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(14.dp),
                                            color = SapphoStarFilled,
                                            strokeWidth = 1.5.dp
                                        )
                                    } else if (userRating != null) {
                                        // Rated - just show filled star
                                        Icon(
                                            imageVector = Icons.Filled.Star,
                                            contentDescription = "Rated",
                                            tint = SapphoStarFilled,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    } else {
                                        // Not rated - show outline star + "Rate" text
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Filled.StarBorder,
                                                contentDescription = null,
                                                tint = SapphoTextMuted,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = "Rate",
                                                fontSize = 13.sp,
                                                color = SapphoTextMuted
                                            )
                                        }
                                    }
                                }

                                // Comment bubble with review count (only show if reviews have text)
                                val reviewsWithText = reviews.filter { !it.review.isNullOrBlank() }
                                if (reviewsWithText.isNotEmpty()) {
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Box(
                                        modifier = Modifier
                                            .border(
                                                width = 1.dp,
                                                color = if (showReviewsDropdown) SapphoInfo.copy(alpha = 0.5f) else SapphoTextMuted.copy(alpha = 0.3f),
                                                shape = RoundedCornerShape(16.dp)
                                            )
                                            .clip(RoundedCornerShape(16.dp))
                                            .clickable { showReviewsDropdown = !showReviewsDropdown }
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = if (showReviewsDropdown) Icons.Filled.ChatBubble else Icons.Outlined.ChatBubbleOutline,
                                                contentDescription = "Reviews",
                                                tint = if (showReviewsDropdown) SapphoInfo else SapphoTextMuted,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = "${reviewsWithText.size}",
                                                fontSize = 13.sp,
                                                color = if (showReviewsDropdown) SapphoInfo else SapphoTextMuted
                                            )
                                        }
                                    }
                                }
                            }

                            // Expandable star picker with animation
                            SapphoAnimatedVisibility(
                                visible = showRatingPicker,
                                enter = SapphoAnimations.normalFadeIn + SapphoAnimations.scaleInAnimation,
                                exit = SapphoAnimations.fastFadeOut + SapphoAnimations.scaleOutAnimation
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        for (starIndex in 1..5) {
                                            val isSelected = userRating != null && starIndex <= userRating!!

                                            Icon(
                                                imageVector = if (isSelected) Icons.Filled.Star else Icons.Filled.StarBorder,
                                                contentDescription = "Rate $starIndex stars",
                                                tint = if (isSelected) SapphoStarFilled else SapphoTextMuted.copy(alpha = 0.4f),
                                                modifier = Modifier
                                                    .size(32.dp)
                                                    .bouncyClickable(enabled = !isUpdatingRating) {
                                                        if (userRating == starIndex) {
                                                            viewModel.clearRating()
                                                        } else {
                                                            viewModel.setRating(starIndex, userReviewText)
                                                        }
                                                    }
                                            )
                                        }
                                    }
                                }
                            }

                            // Review text input (show when star picker is open)
                            SapphoAnimatedVisibility(
                                visible = showRatingPicker && userRating != null,
                                enter = SapphoAnimations.normalFadeIn + SapphoAnimations.scaleInAnimation,
                                exit = SapphoAnimations.fastFadeOut + SapphoAnimations.scaleOutAnimation
                            ) {
                                Column {
                                    Spacer(modifier = Modifier.height(12.dp))
                                    val focusManager = LocalFocusManager.current
                                    OutlinedTextField(
                                        value = userReviewText,
                                        onValueChange = { viewModel.updateUserReviewText(it) },
                                        placeholder = {
                                            Text(
                                                "Write a review (optional)",
                                                color = SapphoTextMuted
                                            )
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        minLines = 2,
                                        maxLines = 5,
                                        enabled = !isUpdatingRating,
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedTextColor = SapphoText,
                                            unfocusedTextColor = SapphoText,
                                            focusedBorderColor = SapphoInfo,
                                            unfocusedBorderColor = SapphoProgressTrack,
                                            focusedPlaceholderColor = SapphoTextMuted,
                                            unfocusedPlaceholderColor = SapphoTextMuted,
                                            cursorColor = SapphoInfo,
                                            disabledTextColor = SapphoTextMuted,
                                            disabledBorderColor = SapphoProgressTrack.copy(alpha = 0.5f)
                                        ),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Button(
                                        onClick = {
                                            viewModel.setRating(userRating!!, userReviewText)
                                            focusManager.clearFocus()
                                        },
                                        enabled = !isUpdatingRating && userReviewText.isNotBlank(),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = SapphoInfo,
                                            contentColor = Color.White,
                                            disabledContainerColor = SapphoInfo.copy(alpha = 0.4f),
                                            disabledContentColor = Color.White.copy(alpha = 0.5f)
                                        ),
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp)
                                    ) {
                                        if (isUpdatingRating) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                color = Color.White,
                                                strokeWidth = 2.dp
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                        }
                                        Text("Submit", fontSize = 14.sp)
                                    }
                                }
                            }

                            // Reviews dropdown (toggled by comment bubble)
                            SapphoAnimatedVisibility(
                                visible = showReviewsDropdown,
                                enter = SapphoAnimations.normalFadeIn + SapphoAnimations.scaleInAnimation,
                                exit = SapphoAnimations.fastFadeOut + SapphoAnimations.scaleOutAnimation
                            ) {
                                Column {
                                    Spacer(modifier = Modifier.height(12.dp))
                                    val allReviewsWithText = reviews.filter { !it.review.isNullOrBlank() }
                                    allReviewsWithText.forEach { review ->
                                        ReviewCard(review = review)
                                        Spacer(modifier = Modifier.height(8.dp))
                                    }
                                    if (allReviewsWithText.isEmpty()) {
                                        Text(
                                            text = "No written reviews yet",
                                            fontSize = 13.sp,
                                            color = SapphoTextMuted,
                                            modifier = Modifier.padding(vertical = 8.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }



                    Spacer(modifier = Modifier.height(24.dp))

                    // Play/Pause Button with download and overflow menu
                    // Disable button until progress is confirmed (unless book is already loaded in service)
                    val canPlay = isThisBookLoaded || (!isProgressLoading && !isRemoteOfflineHere)
                    val playButtonHaptic = HapticPatterns.playButtonPress()
                    val progressCheck = progress
                    val hasProgress = progressCheck != null && (progressCheck.position > 0 || progressCheck.completed == 1)
                    val hasChapters = book.isMultiFile == 1 && chapters.isNotEmpty()
                    val showDownloadButton = isDownloading || isDownloaded || !isOffline

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Download button (icon only)
                        if (showDownloadButton) {
                            val downloadStartHaptic = HapticPatterns.downloadStart()
                            val downloadCancelHaptic = HapticPatterns.downloadCancel()
                            IconButton(
                                onClick = {
                                    when {
                                        isDownloading -> {
                                            downloadCancelHaptic()
                                            DownloadService.cancelDownload(context, book.id)
                                        }
                                        isDownloaded -> {
                                            // No-op: deletion only available from Downloads screen
                                        }
                                        hasDownloadError -> {
                                            downloadStartHaptic()
                                            requestNotificationPermission()
                                            viewModel.downloadAudiobook()
                                        }
                                        else -> {
                                            downloadStartHaptic()
                                            requestNotificationPermission()
                                            viewModel.downloadAudiobook()
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .background(
                                        color = when {
                                            hasDownloadError -> SapphoError.copy(alpha = 0.15f)
                                            else -> SapphoSurfaceLight.copy(alpha = 0.5f)
                                        },
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .border(
                                        width = 1.dp,
                                        color = Color.White.copy(alpha = 0.1f),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                            ) {
                                Crossfade(
                                    targetState = when {
                                        isDownloading -> "downloading"
                                        isDownloaded -> "downloaded"
                                        hasDownloadError -> "error"
                                        else -> "idle"
                                    },
                                    animationSpec = tween(300),
                                    label = "download_icon"
                                ) { state ->
                                    when (state) {
                                        "downloading" -> {
                                            CircularProgressIndicator(
                                                progress = { downloadProgress },
                                                modifier = Modifier.size(20.dp),
                                                color = SapphoInfo,
                                                strokeWidth = 2.dp
                                            )
                                        }
                                        "downloaded" -> {
                                            Icon(
                                                imageVector = Icons.Default.Check,
                                                contentDescription = "Downloaded",
                                                modifier = Modifier.size(22.dp),
                                                tint = SapphoSuccess
                                            )
                                        }
                                        "error" -> {
                                            Icon(
                                                imageVector = Icons.Default.Refresh,
                                                contentDescription = "Retry download",
                                                modifier = Modifier.size(22.dp),
                                                tint = SapphoError
                                            )
                                        }
                                        else -> {
                                            Icon(
                                                imageVector = Icons.Default.Download,
                                                contentDescription = "Download",
                                                modifier = Modifier.size(22.dp),
                                                tint = SapphoIconDefault
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Overflow menu button (only show when online)
                        if (!isOffline) {
                            Box {
                                IconButton(
                                    onClick = { showOverflowMenu = true },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .background(
                                            color = SapphoSurfaceLight.copy(alpha = 0.5f),
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                        .border(
                                            width = 1.dp,
                                            color = Color.White.copy(alpha = 0.1f),
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.MoreVert,
                                        contentDescription = "More options",
                                        tint = SapphoIconDefault,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }

                                DropdownMenu(
                                    expanded = showOverflowMenu,
                                    onDismissRequest = { showOverflowMenu = false },
                                    modifier = Modifier.background(SapphoSurface)
                                ) {
                                    // Chapters (only for multi-file books)
                                    if (hasChapters) {
                                        DropdownMenuItem(
                                            text = { Text("${chapters.size} Chapters", color = SapphoText) },
                                            onClick = {
                                                showOverflowMenu = false
                                                showChaptersDialog = true
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Filled.List,
                                                    contentDescription = null,
                                                    tint = SapphoInfo
                                                )
                                            }
                                        )
                                    }

                                    // Collection
                                    DropdownMenuItem(
                                        text = { Text("Add to Collection", color = SapphoText) },
                                        onClick = {
                                            showOverflowMenu = false
                                            showCollectionsDialog = true
                                            viewModel.loadCollectionsForBook(book.id)
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Filled.LibraryBooks,
                                                contentDescription = null,
                                                tint = SapphoInfo
                                            )
                                        }
                                    )

                                    // Mark Finished, and off again
                                    FinishedMenuItem(
                                        isFinished = progress?.completed == 1,
                                        onMarkFinished = {
                                            showOverflowMenu = false
                                            viewModel.markFinished()
                                        },
                                        onMarkNotFinished = {
                                            showOverflowMenu = false
                                            viewModel.markNotFinished(onFailed = {
                                                Toast.makeText(
                                                    context,
                                                    "Couldn't mark the book as not finished",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            })
                                        }
                                    )

                                    // Clear Progress (only if has progress)
                                    if (hasProgress) {
                                        DropdownMenuItem(
                                            text = { Text("Clear Progress", color = SapphoText) },
                                            onClick = {
                                                showOverflowMenu = false
                                                viewModel.clearProgress()
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Filled.Close,
                                                    contentDescription = null,
                                                    tint = SapphoWarning
                                                )
                                            }
                                        )
                                    }

                                    // Remove Download (only if downloaded and not currently downloading)
                                    if (isDownloaded && !isDownloading) {
                                        DropdownMenuItem(
                                            text = { Text("Remove Download", color = SapphoText) },
                                            onClick = {
                                                showOverflowMenu = false
                                                showRemoveDownloadConfirm = true
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Filled.Delete,
                                                    contentDescription = null,
                                                    tint = SapphoError
                                                )
                                            }
                                        )
                                    }

                                    // Convert to M4B (for non-M4B files, or multifile M4B that can be consolidated)
                                    val currentFilePath = audiobook?.filePath
                                    val currentIsMultiFile = audiobook?.isMultiFile
                                    if (!book.isRemote && currentFilePath != null && (currentIsMultiFile == 1 || !currentFilePath.endsWith(".m4b", ignoreCase = true))) {
                                        DropdownMenuItem(
                                            text = { Text(if (isConverting) "Converting..." else "Convert to M4B", color = SapphoText) },
                                            onClick = {
                                                if (!isConverting) {
                                                    showOverflowMenu = false
                                                    viewModel.convertToM4B()
                                                }
                                            },
                                            enabled = !isConverting,
                                            leadingIcon = {
                                                if (isConverting) {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(20.dp),
                                                        color = SapphoIconDefault,
                                                        strokeWidth = 2.dp
                                                    )
                                                } else {
                                                    Icon(
                                                        imageVector = Icons.Filled.SwapHoriz,
                                                        contentDescription = null,
                                                        tint = SapphoIconDefault
                                                    )
                                                }
                                            }
                                        )
                                    }

                                    // Refresh Metadata (not for linked-server books)
                                    if (!book.isRemote) {
                                        DropdownMenuItem(
                                            text = { Text(if (isRefreshingMetadata) "Refreshing..." else "Refresh Metadata", color = SapphoText) },
                                            onClick = {
                                                if (!isRefreshingMetadata) {
                                                    showOverflowMenu = false
                                                    viewModel.refreshMetadata()
                                                }
                                            },
                                            enabled = !isRefreshingMetadata,
                                            leadingIcon = {
                                                if (isRefreshingMetadata) {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(20.dp),
                                                        color = SapphoIconDefault,
                                                        strokeWidth = 2.dp
                                                    )
                                                } else {
                                                    Icon(
                                                        imageVector = Icons.Filled.Refresh,
                                                        contentDescription = null,
                                                        tint = SapphoIconDefault
                                                    )
                                                }
                                            }
                                        )
                                    }

                                    // Delete (admin only, local books only)
                                    if (canManageBook) {
                                        HorizontalDivider(color = SapphoProgressTrack)
                                        DropdownMenuItem(
                                            text = { Text("Delete Audiobook", color = SapphoError) },
                                            onClick = {
                                                showOverflowMenu = false
                                                showDeleteBookDialog = true
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Filled.Delete,
                                                    contentDescription = null,
                                                    tint = SapphoError
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        // Play button (expands to fill remaining space)
                        Button(
                            onClick = {
                                if (!canPlay) return@Button
                                playButtonHaptic()
                                if (isThisBookLoaded) {
                                    // Cast receiver when casting, else the local player
                                    val playerHandled = viewModel.playbackController.togglePlayPause()
                                    if (!playerHandled) {
                                        val position = if (currentPosition > 0) currentPosition.toInt() else progress?.position
                                        onPlayClick(book.id, position)
                                    }
                                } else {
                                    onPlayClick(book.id, progress?.position)
                                }
                            },
                            enabled = canPlay,
                            modifier = Modifier
                                .weight(1f)
                                .height(56.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isThisBookPlaying) SapphoSuccess.copy(alpha = 0.15f) else SapphoInfo.copy(alpha = 0.15f),
                                contentColor = if (isThisBookPlaying) LegacyGreenPale else LegacyBluePale,
                                disabledContainerColor = SapphoSurface,
                                disabledContentColor = SapphoTextSecondary
                            ),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = if (canPlay) 0.1f else 0.05f))
                        ) {
                            if (isProgressLoading && !isThisBookLoaded) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    color = SapphoTextSecondary,
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Loading...",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            } else {
                                Icon(
                                    imageVector = if (isThisBookPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (isThisBookPlaying) "Pause" else if (isRemoteOfflineHere && !isThisBookLoaded) "Offline" else if (progress?.position ?: 0 > 0) "Continue" else "Play",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    // Conversion Progress Card
                    conversionProgress?.let { job ->
                        Spacer(modifier = Modifier.height(16.dp))

                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp),
                            shape = RoundedCornerShape(12.dp),
                            color = SapphoSurfaceLight.copy(alpha = 0.5f),
                            border = BorderStroke(1.dp, when (job.status) {
                                "completed" -> SapphoSuccess.copy(alpha = 0.3f)
                                "failed" -> SapphoError.copy(alpha = 0.3f)
                                else -> SapphoInfo.copy(alpha = 0.3f)
                            })
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "M4B Conversion",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = SapphoText
                                    )
                                    Text(
                                        text = when (job.status) {
                                            "completed" -> "Completed"
                                            "failed" -> "Failed"
                                            "cancelled" -> "Cancelled"
                                            else -> "${job.progress}%"
                                        },
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = when (job.status) {
                                            "completed" -> SapphoSuccess
                                            "failed" -> SapphoError
                                            "cancelled" -> SapphoTextMuted
                                            else -> SapphoInfo
                                        }
                                    )
                                }

                                if (job.status != "completed" && job.status != "failed" && job.status != "cancelled") {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    LinearProgressIndicator(
                                        progress = { (job.progress / 100f).coerceIn(0f, 1f) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(3.dp)),
                                        color = SapphoInfo,
                                        trackColor = SapphoProgressTrack,
                                    )
                                }

                                job.message?.let { msg ->
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = msg,
                                        fontSize = 12.sp,
                                        color = SapphoTextMuted
                                    )
                                }

                                if (job.status != "completed" && job.status != "failed" && job.status != "cancelled") {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    OutlinedButton(
                                        onClick = { viewModel.cancelConversion() },
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            contentColor = SapphoError
                                        ),
                                        border = BorderStroke(1.dp, SapphoError.copy(alpha = 0.3f)),
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                        modifier = Modifier.align(Alignment.End)
                                    ) {
                                        Text("Cancel", fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }

                    // Progress Section (above About)
                    // Use live player position when this book is loaded, otherwise server progress
                    val displayProgress = if (isThisBookLoaded && currentPosition > 0) {
                        progress?.copy(position = currentPosition.toInt()) ?: Progress(position = currentPosition.toInt(), completed = 0)
                    } else {
                        progress
                    }
                    displayProgress?.let { prog ->
                        if (prog.position > 0 || prog.completed == 1) {
                            Spacer(modifier = Modifier.height(24.dp))

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp)
                            ) {
                                Text(
                                    text = "Progress",
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = Color.White,
                                    modifier = Modifier.padding(bottom = 12.dp)
                                )

                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = SapphoSurfaceLight.copy(alpha = 0.5f),
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.1f))
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        // Time progress
                                        val progressHours = prog.position / 3600
                                        val progressMinutes = (prog.position % 3600) / 60
                                        val totalHours = (book.duration ?: 0) / 3600
                                        val totalMinutes = ((book.duration ?: 0) % 3600) / 60
                                        val percentage = book.duration?.let {
                                            if (it > 0) (prog.position.toFloat() / it * 100).toInt() else 0
                                        } ?: 0

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column {
                                                Text(
                                                    text = if (prog.completed == 1) "Completed" else "${progressHours}h ${progressMinutes}m listened",
                                                    fontSize = 16.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = if (prog.completed == 1) SapphoSuccess else Color.White
                                                )
                                                if (prog.completed != 1) {
                                                    Text(
                                                        text = "of ${totalHours}h ${totalMinutes}m total",
                                                        fontSize = 14.sp,
                                                        color = SapphoIconDefault
                                                    )
                                                }
                                            }
                                            if (prog.completed != 1) {
                                                Text(
                                                    text = "$percentage%",
                                                    style = MaterialTheme.typography.headlineSmall,
                                                    color = SapphoInfo
                                                )
                                            }
                                        }

                                        // Progress bar
                                        if (prog.completed != 1 && book.duration != null && book.duration > 0) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(6.dp)
                                                    .clip(RoundedCornerShape(3.dp))
                                                    .background(SapphoProgressTrack)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth(percentage / 100f)
                                                        .fillMaxHeight()
                                                        .background(
                                                            Brush.horizontalGradient(
                                                                listOf(SapphoInfo, LegacyBlueLight)
                                                            )
                                                        )
                                                )
                                            }
                                        }

                                        // Current chapter
                                        if (chapters.isNotEmpty() && prog.completed != 1) {
                                            val currentChapter = chapters.findLast { chapter ->
                                                chapter.startTime <= prog.position.toDouble()
                                            }
                                            val currentChapterIndex = chapters.indexOfFirst { it == currentChapter }

                                            currentChapter?.let { chapter ->
                                                Divider(
                                                    color = Color.White.copy(alpha = 0.1f),
                                                    thickness = 1.dp
                                                )
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Column(
                                                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                                                    ) {
                                                        Text(
                                                            text = "Current Chapter",
                                                            fontSize = 12.sp,
                                                            color = SapphoIconDefault
                                                        )
                                                        Text(
                                                            text = chapter.title ?: "Chapter ${currentChapterIndex + 1}",
                                                            fontSize = 14.sp,
                                                            fontWeight = FontWeight.Medium,
                                                            color = Color.White,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                    Text(
                                                        text = "${currentChapterIndex + 1} of ${chapters.size}",
                                                        fontSize = 14.sp,
                                                        color = SapphoIconDefault
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Description (About section)
                    book.description?.let { description ->
                        Spacer(modifier = Modifier.height(32.dp))

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp)
                        ) {
                            // Header row with About title and Catch Up button
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "About",
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = Color.White
                                )

                                // Show Catch Up button when AI is configured and either:
                                // - user has actual progress on this book (position > 0), OR
                                // - book has no progress but the immediately previous book in series is finished
                                val hasActualProgress = progress != null && progress!!.position > 0
                                val noProgressButPreviousFinished = !hasActualProgress && previousBookCompleted
                                if (isAiConfigured && (hasActualProgress || noProgressButPreviousFinished)) {
                                    TextButton(
                                        onClick = {
                                            showRecapDialog = true
                                            viewModel.loadRecap()
                                        },
                                        colors = ButtonDefaults.textButtonColors(
                                            contentColor = LegacyPurpleLight
                                        )
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.AutoAwesome,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Catch Up",
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }

                            // Description with animated expand/collapse
                            val isLongDescription = description.length > 200

                            Box {
                                Text(
                                    text = description,
                                    fontSize = 16.sp,
                                    color = SapphoTextLight,
                                    lineHeight = 28.8.sp,
                                    maxLines = if (isDescriptionExpanded || !isLongDescription) Int.MAX_VALUE else 4,
                                    overflow = TextOverflow.Clip
                                )

                                // Gradient fade overlay when collapsed
                                if (!isDescriptionExpanded && isLongDescription) {
                                    Box(
                                        modifier = Modifier
                                            .matchParentSize()
                                            .background(
                                                Brush.verticalGradient(
                                                    colors = listOf(
                                                        Color.Transparent,
                                                        Color.Transparent,
                                                        SapphoBackground.copy(alpha = 0.8f),
                                                        SapphoBackground
                                                    ),
                                                    startY = 0f,
                                                    endY = Float.POSITIVE_INFINITY
                                                )
                                            )
                                    )
                                }
                            }

                            // Show more/less button
                            if (isLongDescription) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { isDescriptionExpanded = !isDescriptionExpanded }
                                        .padding(vertical = 4.dp, horizontal = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (isDescriptionExpanded) "Show less" else "Show more",
                                        fontSize = 14.sp,
                                        color = SapphoInfo,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(
                                        imageVector = if (isDescriptionExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                        contentDescription = null,
                                        tint = SapphoInfo,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(32.dp))

                    // Metadata
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        book.author?.let { author ->
                            ClickableMetadataItem("Author", author) {
                                onAuthorClick(author)
                            }
                        }

                        book.narrator?.let { narrator ->
                            MetadataItem("Narrator", narrator)
                        }

                        book.series?.let { series ->
                            val seriesText = if (book.seriesPosition != null) {
                                "$series (Book ${formatSeriesPosition(book.seriesPosition)})"
                            } else {
                                series
                            }
                            ClickableMetadataItem("Series", seriesText) {
                                onSeriesClick(series)
                            }
                        }

                        book.genre?.let { genre ->
                            MetadataItem("Genre", genre)
                        }

                        book.publishYear?.let { year ->
                            MetadataItem("Published", year.toString())
                        }

                        book.duration?.let { duration ->
                            val hours = duration / 3600
                            val minutes = (duration % 3600) / 60
                            val durationText = if (hours > 0) {
                                "${hours}h ${minutes}m"
                            } else {
                                "${minutes}m"
                            }
                            MetadataItem("Duration", durationText)
                        }

                        // Format - derived from audiobook's file_path extension
                        book.filePath?.substringAfterLast('.')?.uppercase()?.let { format ->
                            val audioFormats = setOf("MP3", "M4A", "M4B", "MP4", "OGG", "FLAC", "OPUS", "AAC", "WAV", "WMA")
                            if (format in audioFormats) {
                                MetadataItem("Format", format)
                            }
                        }
                    }

                    // Files Dropdown (only show if has files)
                    if (files.isNotEmpty()) {
                        var filesExpanded by remember { mutableStateOf(false) }

                        Spacer(modifier = Modifier.height(24.dp))

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp)
                        ) {
                            // Files toggle button
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { filesExpanded = !filesExpanded },
                                shape = RoundedCornerShape(12.dp),
                                color = SapphoSurfaceLight.copy(alpha = 0.5f),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.1f))
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Description,
                                            contentDescription = null,
                                            tint = SapphoText,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Text(
                                            text = "${files.size} File${if (files.size != 1) "s" else ""}",
                                            color = SapphoText,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                    Icon(
                                        imageVector = if (filesExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                        contentDescription = null,
                                        tint = SapphoText,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }

                            // Files list (expanded)
                            if (filesExpanded) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    files.forEach { file ->
                                        Surface(
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = RoundedCornerShape(8.dp),
                                            color = SapphoSurfaceLight.copy(alpha = 0.3f)
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = if (canManageBook) 4.dp else 12.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = file.name,
                                                        color = SapphoText,
                                                        fontSize = 14.sp,
                                                        fontWeight = FontWeight.Medium
                                                    )
                                                    Text(
                                                        text = formatFileSize(file.size),
                                                        color = SapphoIconDefault,
                                                        fontSize = 12.sp
                                                    )
                                                }
                                                if (canManageBook) {
                                                    IconButton(
                                                        onClick = { fileToDelete = file },
                                                        modifier = Modifier.size(36.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Default.Close,
                                                            contentDescription = "Delete file",
                                                            tint = SapphoIconDefault,
                                                            modifier = Modifier.size(18.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                }
            }
        }

        // Delete File Confirmation Dialog
        fileToDelete?.let { file ->
            AlertDialog(
                onDismissRequest = { fileToDelete = null },
                title = { Text("Delete File", color = SapphoText) },
                text = {
                    Text(
                        "Are you sure you want to delete \"${file.name}\"? This cannot be undone.",
                        color = SapphoTextSecondary
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            audiobook?.let { book ->
                                viewModel.deleteFile(book.id, file.path)
                            }
                            fileToDelete = null
                        },
                        enabled = !isDeletingFile
                    ) {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { fileToDelete = null }) {
                        Text("Cancel", color = SapphoTextSecondary)
                    }
                },
                containerColor = SapphoSurface
            )
        }

        // Delete File Error Snackbar
        deleteFileError?.let { error ->
            LaunchedEffect(error) {
                kotlinx.coroutines.delay(3000)
                viewModel.clearDeleteFileError()
            }
            Snackbar(
                modifier = Modifier
                    .padding(16.dp)
                    .align(Alignment.BottomCenter),
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer
            ) {
                Text(error)
            }
        }

        // Convert Result Snackbar
        convertResult?.let { result ->
            LaunchedEffect(result) {
                kotlinx.coroutines.delay(3000)
                viewModel.clearConvertResult()
            }
            Snackbar(
                modifier = Modifier
                    .padding(16.dp)
                    .align(Alignment.BottomCenter),
                containerColor = if (result.contains("Failed", ignoreCase = true) || result.contains("Error", ignoreCase = true))
                    MaterialTheme.colorScheme.errorContainer else SapphoSurface,
                contentColor = if (result.contains("Failed", ignoreCase = true) || result.contains("Error", ignoreCase = true))
                    MaterialTheme.colorScheme.onErrorContainer else SapphoText
            ) {
                Text(result)
            }
        }

        // Chapters Dialog
        if (showChaptersDialog) {
            ChaptersDialog(
                chapters = chapters,
                audiobook = audiobook,
                currentAudiobook = currentAudiobook,
                currentPosition = currentPosition,
                isAdmin = canManageBook,
                isSavingChapters = isSavingChapters,
                chapterSaveResult = chapterSaveResult,
                isFetchingChapters = isFetchingChapters,
                fetchChaptersResult = fetchChaptersResult,
                onChapterClick = { chapter ->
                    audiobook?.let { book ->
                        val controller = viewModel.playbackController
                        val canControl = controller.isCasting() || AudioPlaybackService.instance != null
                        if (currentAudiobook?.id == book.id && canControl) {
                            controller.seekToAndPlay(chapter.startTime.toLong())
                        } else {
                            onPlayClick(book.id, chapter.startTime.toInt())
                        }
                    }
                    showChaptersDialog = false
                },
                onSaveChapters = { chapterUpdates ->
                    viewModel.updateChapters(chapterUpdates) {}
                },
                onFetchChapters = { asin ->
                    viewModel.fetchChaptersFromAudnexus(asin) {}
                },
                onClearChapterSaveResult = { viewModel.clearChapterSaveResult() },
                onClearFetchChaptersResult = { viewModel.clearFetchChaptersResult() },
                onDismiss = { showChaptersDialog = false }
            )
        }


        // AI Recap Dialog (Catch Up)
        if (showRecapDialog) {
            Dialog(
                onDismissRequest = {
                    showRecapDialog = false
                    viewModel.dismissRecap()
                }
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 200.dp, max = 500.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = SapphoSurfaceLight
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp)
                    ) {
                        // Header
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.AutoAwesome,
                                    contentDescription = null,
                                    tint = LegacyPurpleLight,
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = "Catch Up",
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = Color.White
                                )
                            }
                            IconButton(
                                onClick = {
                                    showRecapDialog = false
                                    viewModel.dismissRecap()
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Close",
                                    tint = SapphoIconDefault
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        // Content
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        ) {
                            when {
                                isLoadingRecap -> {
                                    Column(
                                        modifier = Modifier.fillMaxSize(),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        CircularProgressIndicator(
                                            color = LegacyPurpleLight,
                                            modifier = Modifier.size(40.dp)
                                        )
                                        Spacer(modifier = Modifier.height(16.dp))
                                        Text(
                                            text = "Generating recap...",
                                            fontSize = 14.sp,
                                            color = SapphoIconDefault
                                        )
                                        Text(
                                            text = "This may take a moment",
                                            fontSize = 12.sp,
                                            color = SapphoTextMuted
                                        )
                                    }
                                }
                                recapError != null -> {
                                    Column(
                                        modifier = Modifier.fillMaxSize(),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        Text(
                                            text = "Failed to load recap",
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = SapphoError
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            text = recapError ?: "Unknown error",
                                            fontSize = 14.sp,
                                            color = SapphoIconDefault,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                                recap != null -> {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .verticalScroll(rememberScrollState())
                                    ) {
                                        Text(
                                            text = recap!!.recap,
                                            fontSize = 15.sp,
                                            color = SapphoTextLight,
                                            lineHeight = 24.sp
                                        )
                                        if (recap!!.cached == true) {
                                            Spacer(modifier = Modifier.height(16.dp))
                                            Text(
                                                text = "Cached recap",
                                                fontSize = 12.sp,
                                                color = SapphoTextMuted,
                                                fontStyle = androidx.compose.ui.text.font.FontStyle.Italic
                                            )
                                        }
                                    }
                                }
                                else -> {
                                    Text(
                                        text = "No recap available",
                                        fontSize = 14.sp,
                                        color = SapphoIconDefault,
                                        modifier = Modifier.align(Alignment.Center)
                                    )
                                }
                            }
                        }

                        // Regenerate button (only show when recap is loaded)
                        if (recap != null && !isLoadingRecap) {
                            Spacer(modifier = Modifier.height(16.dp))
                            TextButton(
                                onClick = {
                                    viewModel.clearRecap()
                                    viewModel.loadRecap()
                                },
                                modifier = Modifier.align(Alignment.End)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = SapphoInfo
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Regenerate",
                                    color = SapphoInfo
                                )
                            }
                        }
                    }
                }
            }
        }

        // Add to Collection Dialog
        if (showCollectionsDialog) {
            audiobook?.let { book ->
                AddToCollectionDialog(
                    collections = collections,
                    bookCollections = bookCollections,
                    lockedCollections = lockedCollections,
                    isLoading = isLoadingCollections,
                    onDismiss = { showCollectionsDialog = false },
                    onToggleCollection = { collectionId ->
                        viewModel.toggleBookInCollection(collectionId, book.id)
                    },
                    onCreateCollection = { name, isPublic, allowAdds ->
                        viewModel.createCollectionAndAddBook(name, book.id, isPublic, allowAdds)
                    }
                )
            }
        }

        // Delete Book Confirmation Dialog
        if (showDeleteBookDialog) {
            AlertDialog(
                onDismissRequest = { showDeleteBookDialog = false },
                title = { Text("Delete Audiobook", color = Color.White) },
                text = {
                    Text(
                        "Delete \"${audiobook?.title}\"? This action cannot be undone.",
                        color = SapphoTextLight
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showDeleteBookDialog = false
                            viewModel.deleteAudiobook {
                                onBackClick()
                            }
                        }
                    ) {
                        Text("Delete", color = SapphoError)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteBookDialog = false }) {
                        Text("Cancel", color = SapphoInfo)
                    }
                },
                containerColor = SapphoSurfaceLight
            )
        }

        // Remove Download Confirmation Dialog
        if (showRemoveDownloadConfirm) {
            AlertDialog(
                onDismissRequest = { showRemoveDownloadConfirm = false },
                title = { Text("Remove Download", color = Color.White) },
                text = {
                    Text(
                        "Remove \"${audiobook?.title ?: "this book"}\" from downloads? This will only delete the local file - your listening progress on the server will not be affected.",
                        color = SapphoTextLight
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            viewModel.deleteDownload()
                            showRemoveDownloadConfirm = false
                        }
                    ) {
                        Text("Remove", color = SapphoError)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showRemoveDownloadConfirm = false }) {
                        Text("Cancel", color = SapphoInfo)
                    }
                },
                containerColor = SapphoSurfaceLight
            )
        }

        // Edit Metadata Dialog (admin only)
        if (showEditMetadataDialog) {
            audiobook?.let { book ->
                EditMetadataDialog(
                    audiobook = book,
                    isSaving = isSavingMetadata,
                    isSearching = isSearchingMetadata,
                    isEmbedding = isEmbeddingMetadata,
                    isFetchingChapters = isFetchingChapters,
                    searchResults = metadataSearchResults,
                    searchError = metadataSearchError,
                    embedResult = embedMetadataResult,
                    fetchChaptersResult = fetchChaptersResult,
                    onDismiss = {
                        showEditMetadataDialog = false
                        viewModel.clearMetadataSearchResults()
                        viewModel.clearEmbedMetadataResult()
                        viewModel.clearFetchChaptersResult()
                    },
                    onSave = { request ->
                        viewModel.updateMetadata(request) {
                            showEditMetadataDialog = false
                            viewModel.clearMetadataSearchResults()
                        }
                    },
                    onSaveAndEmbed = { request ->
                        viewModel.updateMetadata(request) {
                            viewModel.embedMetadata()
                        }
                    },
                    onSearch = { searchTitle, searchAuthor ->
                        viewModel.searchMetadata(searchTitle, searchAuthor)
                    },
                    onClearSearch = {
                        viewModel.clearMetadataSearchResults()
                    },
                    onFetchChapters = { asin ->
                        viewModel.fetchChaptersFromAudnexus(asin) {}
                    }
                )
            }
        }

        // Close dialog on successful embed
        LaunchedEffect(embedMetadataResult) {
            if (embedMetadataResult?.contains("success", ignoreCase = true) == true) {
                kotlinx.coroutines.delay(1500)
                showEditMetadataDialog = false
                viewModel.clearMetadataSearchResults()
                viewModel.clearEmbedMetadataResult()
            }
        }

        // Show snackbar for save result
        metadataSaveResult?.let { result ->
            LaunchedEffect(result) {
                kotlinx.coroutines.delay(3000)
                viewModel.clearMetadataSaveResult()
            }
        }
    }
}

@Composable
private fun ClickableMetadataItem(label: String, value: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label.uppercase(),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = SapphoIconDefault,
            letterSpacing = 0.5.sp
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = value,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            color = SapphoInfo // Blue color to indicate clickable
        )
    }
}

@Composable
private fun MetadataItem(label: String, value: String) {
    Column(
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = label.uppercase(),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = SapphoIconDefault,
            letterSpacing = 0.5.sp
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = value,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            color = Color.White
        )
    }
}

@Composable
private fun ChapterItem(chapter: com.sappho.audiobooks.domain.model.Chapter, index: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(SapphoSurface, RoundedCornerShape(8.dp))
            .border(1.dp, SapphoProgressTrack, RoundedCornerShape(8.dp))
            .padding(12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = chapter.title ?: "Chapter $index",
            fontSize = 14.sp,
            color = SapphoTextLight,
            modifier = Modifier.weight(1f).padding(end = 8.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        // Use duration field if available, otherwise calculate from endTime
        val duration = chapter.duration ?: chapter.endTime?.let { (it - chapter.startTime).toDouble() }
        duration?.let {
            val totalSeconds = it.toInt()
            val hours = totalSeconds / 3600
            val minutes = (totalSeconds % 3600) / 60
            val durationText = if (hours > 0) {
                "${hours}h ${minutes}m"
            } else {
                "${minutes}m"
            }
            Text(
                text = durationText,
                fontSize = 12.sp,
                color = SapphoIconDefault
            )
        }
    }
}

@Composable
private fun FileItem(file: com.sappho.audiobooks.domain.model.AudiobookFile) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(SapphoSurface, RoundedCornerShape(8.dp))
            .border(1.dp, SapphoProgressTrack, RoundedCornerShape(8.dp))
            .padding(12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = file.filename,
            fontSize = 14.sp,
            color = SapphoTextLight,
            modifier = Modifier.weight(1f)
        )

        // Format file size
        val sizeText = when {
            file.size >= 1_073_741_824 -> String.format(java.util.Locale.US, "%.2f GB", file.size / 1_073_741_824.0)
            file.size >= 1_048_576 -> String.format(java.util.Locale.US, "%.2f MB", file.size / 1_048_576.0)
            file.size >= 1_024 -> String.format(java.util.Locale.US, "%.2f KB", file.size / 1_024.0)
            else -> "$file.size B"
        }

        Text(
            text = sizeText,
            fontSize = 12.sp,
            color = SapphoIconDefault
        )
    }
}

private fun formatFileSize(size: Long): String {
    return when {
        size >= 1_073_741_824 -> String.format(java.util.Locale.US, "%.2f GB", size / 1_073_741_824.0)
        size >= 1_048_576 -> String.format(java.util.Locale.US, "%.2f MB", size / 1_048_576.0)
        size >= 1_024 -> String.format(java.util.Locale.US, "%.2f KB", size / 1_024.0)
        else -> "$size B"
    }
}

private fun formatTime(seconds: Long): String {
    val hours = seconds / 3600
    val mins = (seconds % 3600) / 60
    val secs = seconds % 60
    return if (hours > 0) {
        String.format(java.util.Locale.US, "%d:%02d:%02d", hours, mins, secs)
    } else {
        String.format(java.util.Locale.US, "%d:%02d", mins, secs)
    }
}

private fun formatSeriesPosition(position: Float?): String {
    if (position == null) return "?"
    // Check if it's a whole number
    return if (position == position.toLong().toFloat()) {
        position.toLong().toString()
    } else {
        position.toString()
    }
}

@Composable
private fun StarRatingBar(
    rating: Int?,
    onRatingChanged: (Int?) -> Unit,
    modifier: Modifier = Modifier,
    isLoading: Boolean = false
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 5 clickable stars
        for (starIndex in 1..5) {
            val isSelected = rating != null && starIndex <= rating

            IconButton(
                onClick = {
                    if (!isLoading) {
                        // If clicking the same star that's already selected, clear the rating
                        if (rating == starIndex) {
                            onRatingChanged(null)
                        } else {
                            onRatingChanged(starIndex)
                        }
                    }
                },
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = if (isSelected) Icons.Filled.Star else Icons.Filled.StarBorder,
                    contentDescription = "Star $starIndex",
                    tint = if (isSelected) SapphoStarFilled else SapphoTextMuted,
                    modifier = Modifier.size(32.dp)
                )
            }
        }

        if (isLoading) {
            Spacer(modifier = Modifier.width(8.dp))
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                color = SapphoStarFilled,
                strokeWidth = 2.dp
            )
        }
    }
}

@Composable
private fun CompactStarRating(
    rating: Int?,
    onRatingChanged: (Int?) -> Unit,
    modifier: Modifier = Modifier,
    isLoading: Boolean = false
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 5 clickable stars (smaller)
        for (starIndex in 1..5) {
            val isSelected = rating != null && starIndex <= rating

            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clickable(enabled = !isLoading) {
                        if (rating == starIndex) {
                            onRatingChanged(null)
                        } else {
                            onRatingChanged(starIndex)
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isSelected) Icons.Filled.Star else Icons.Filled.StarBorder,
                    contentDescription = "Star $starIndex",
                    tint = if (isSelected) SapphoStarFilled else SapphoTextMuted,
                    modifier = Modifier.size(26.dp)
                )
            }
        }

        if (isLoading) {
            Spacer(modifier = Modifier.width(4.dp))
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                color = SapphoStarFilled,
                strokeWidth = 2.dp
            )
        }
    }
}

@Composable
private fun AverageRatingDisplay(
    average: Float,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Show 5 stars representing the average
        for (starIndex in 1..5) {
            val fillAmount = (average - starIndex + 1).coerceIn(0f, 1f)

            Icon(
                imageVector = when {
                    fillAmount >= 1f -> Icons.Filled.Star
                    fillAmount >= 0.5f -> Icons.Filled.StarHalf
                    else -> Icons.Filled.StarBorder
                },
                contentDescription = null,
                tint = if (fillAmount > 0f) SapphoStarFilled else SapphoTextMuted,
                modifier = Modifier.size(16.dp)
            )
        }

        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = String.format(java.util.Locale.US, "%.1f", average),
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = SapphoStarFilled
        )
    }
}

@Composable
private fun ReviewsSection(reviews: List<ReviewItem>) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
    ) {
        Text(
            text = "Reviews (${reviews.size})",
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = SapphoText
        )
        Spacer(modifier = Modifier.height(12.dp))
        reviews.forEach { review ->
            ReviewCard(review = review)
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun ReviewCard(review: ReviewItem) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                SapphoSurface,
                RoundedCornerShape(12.dp)
            )
            .border(
                width = 1.dp,
                color = SapphoSurfaceBorder,
                shape = RoundedCornerShape(12.dp)
            )
            .padding(12.dp)
    ) {
        // Header row: name + date
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = review.displayName ?: review.username ?: "Anonymous",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = SapphoText,
                modifier = Modifier.weight(1f)
            )
            val relativeDate = formatRelativeTime(review.updatedAt ?: review.createdAt)
            if (relativeDate.isNotEmpty()) {
                Text(
                    text = relativeDate,
                    fontSize = 12.sp,
                    color = SapphoTextMuted
                )
            }
        }

        // Star rating
        review.rating?.let { rating ->
            Spacer(modifier = Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                for (i in 1..5) {
                    Icon(
                        imageVector = if (i <= rating) Icons.Filled.Star else Icons.Filled.StarBorder,
                        contentDescription = null,
                        tint = if (i <= rating) SapphoStarFilled else SapphoTextMuted.copy(alpha = 0.3f),
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }

        // Review text
        review.review?.let { text ->
            if (text.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = text,
                    fontSize = 14.sp,
                    color = SapphoTextLight,
                    lineHeight = 20.sp
                )
            }
        }
    }
}

/** One item for both: it takes the mark off a finished book. */
@Composable
internal fun FinishedMenuItem(
    isFinished: Boolean,
    onMarkFinished: () -> Unit,
    onMarkNotFinished: () -> Unit
) {
    DropdownMenuItem(
        text = { Text(if (isFinished) "Mark as not finished" else "Mark Finished", color = SapphoText) },
        onClick = if (isFinished) onMarkNotFinished else onMarkFinished,
        leadingIcon = {
            Icon(
                imageVector = if (isFinished) Icons.Filled.RemoveDone else Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = LegacyGreen
            )
        }
    )
}
