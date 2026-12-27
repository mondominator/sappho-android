package com.sappho.audiobooks.data.remote

import com.sappho.audiobooks.data.repository.Session
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient

/**
 * Work that takes several requests belongs to the person it was started for.
 * Requests of [SapphoApi] made in [run] carry that sign-in as their tag, and
 * fail without being sent once it is over (see NetworkModule).
 */
object OneAccount {
    private val current = ThreadLocal<Session?>()

    suspend fun <T> run(session: Session?, block: suspend () -> T): T =
        withContext(current.asContextElement(session ?: current.get())) { block() }

    /** Retrofit makes the call in the coroutine that asked for it, so [current] is the job's. */
    fun callFactory(client: OkHttpClient) = Call.Factory { request ->
        val session = current.get()
        client.newCall(
            if (session == null) request else request.newBuilder().tag(Session::class.java, session).build()
        )
    }
}
