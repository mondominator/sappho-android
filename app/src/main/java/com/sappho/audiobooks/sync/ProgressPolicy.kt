package com.sappho.audiobooks.sync

import com.sappho.audiobooks.domain.model.Progress
import com.sappho.audiobooks.download.PendingProgress
import kotlin.math.abs

/** A place in a book that is safe: the server has it, or the queue on this phone. */
data class SavedPlace(val audiobookId: Int, val position: Int, val playing: Boolean)

/**
 * Pure rules for when playback counts as "finished" and when a position is
 * too close to the end to sync. Kept free of Android types so it can be unit
 * tested directly.
 */
object ProgressPolicy {

    /**
     * A book is finished only when playback stops within this many seconds of
     * the KNOWN total duration (the server's book duration).
     */
    const val FINISHED_THRESHOLD_SECONDS = 60

    /** Positions this close to the end are not synced as "in progress". */
    const val NEAR_END_SECONDS = 30

    /** The server answers that it is fine and ignores positions before this. */
    const val MIN_SAVED_SECONDS = 5

    /**
     * Decide whether reaching the end of the media should mark the book
     * finished.
     *
     * The player's own duration is not trusted: for a multi-file book the
     * stream (and therefore any download) is part 1 only, so the player hits
     * STATE_ENDED long before the book is over. We require the end position to
     * be within [FINISHED_THRESHOLD_SECONDS] of the book's server duration. If
     * that duration is unknown we never auto-finish; the user can still mark
     * the book finished by hand.
     *
     * @param endPositionSeconds where the player stopped
     * @param bookDurationSeconds the server's total duration for the book, or null
     */
    fun shouldMarkFinished(endPositionSeconds: Long, bookDurationSeconds: Int?): Boolean {
        val total = bookDurationSeconds ?: return false
        if (total <= 0 || endPositionSeconds <= 0) return false
        return endPositionSeconds >= total - FINISHED_THRESHOLD_SECONDS
    }

    /**
     * True when [positionSeconds] is within [NEAR_END_SECONDS] of [durationSeconds].
     * An unknown duration (<= 0) is never "near the end".
     */
    fun isNearEnd(positionSeconds: Long, durationSeconds: Long): Boolean =
        durationSeconds > 0 && (durationSeconds - positionSeconds) < NEAR_END_SECONDS

    /**
     * Clamp a seek target (seconds) into the playable range. Seeking past the
     * end makes ExoPlayer report STATE_ENDED; an unknown duration leaves the
     * target unclamped except for the lower bound.
     */
    fun clampSeekSeconds(targetSeconds: Long, durationSeconds: Long): Long {
        val lower = targetSeconds.coerceAtLeast(0)
        return if (durationSeconds > 0) lower.coerceAtMost(durationSeconds) else lower
    }

    /**
     * Length of the loaded book in seconds: what the player measured, else what
     * the server stored, else 0 for "not known yet". The player answers with a
     * negative number (C.TIME_UNSET) while it doesn't know.
     */
    fun bookLengthSeconds(playerDurationMs: Long, storedSeconds: Int?): Long =
        if (playerDurationMs > 0) playerDurationMs / 1000 else (storedSeconds ?: 0).coerceAtLeast(0).toLong()

    /**
     * Where letting go of a position bar at [fraction] of its width leads, in
     * seconds. Null while the length is unknown: a fraction of nothing is the
     * start of the book, and nobody asked to go there.
     */
    fun seekTargetSeconds(fraction: Float, durationSeconds: Long): Long? =
        if (durationSeconds > 0) (fraction.coerceIn(0f, 1f) * durationSeconds).toLong() else null

    /**
     * Whether [now] is worth sending. A player that didn't move since [saved]
     * has nothing new to say, and would overwrite what was listened to on
     * another device since. Only that it stopped playing is still news.
     */
    fun isNews(now: SavedPlace, saved: SavedPlace?): Boolean =
        saved == null ||
            now.audiobookId != saved.audiobookId ||
            now.position != saved.position ||
            (saved.playing && !now.playing)

    /**
     * Where a book is, from what the server says and what waits on this phone
     * to be sent. The further place wins, as it does on the server when the
     * queue arrives. A book finished here is finished.
     */
    fun latestPlace(server: Progress?, waiting: PendingProgress?): Progress? = when {
        waiting == null -> server
        waiting.completed == 1 || server == null ->
            (server ?: Progress(position = 0, completed = 0))
                .copy(position = waiting.position, completed = maxOf(waiting.completed, server?.completed ?: 0))
        else -> server.copy(position = maxOf(server.position, waiting.position))
    }

    /** Closer than this, two places are the same one: nobody needs to be moved. */
    private const val SAME_PLACE_SECONDS = 2

    /**
     * Where a player waiting at [here] goes on after a while. It moves only when
     * the book went on elsewhere. It stays put when the server can't be asked
     * ([server] null), knows no place, has the book as finished, or still has
     * the place this player [saved] last or [known] it to have: then the
     * listener went back here, and the server hasn't heard of it.
     */
    fun placeToResume(here: Int, saved: Int?, known: Int?, server: Progress?, waiting: PendingProgress?): Int {
        if (server == null) return here
        val latest = latestPlace(server, waiting)
        if (latest == null || latest.completed == 1 || latest.position <= 0) return here
        val ours = listOfNotNull(here, saved, known)
        return if (ours.any { isSamePlace(it, latest.position) || isSamePlace(it, server.position) }) here else latest.position
    }

    /**
     * Whether a player at [here] may overwrite what the [server] has: nothing
     * happened elsewhere since the place it was [known] to have, or it is not
     * ahead. Otherwise its saves may only move the book forward.
     */
    fun mayOverwrite(here: Int, known: Int?, server: Progress): Boolean =
        server.position <= here || (known != null && isSamePlace(known, server.position))

    private fun isSamePlace(a: Int, b: Int) = abs(a - b) <= SAME_PLACE_SECONDS
}
