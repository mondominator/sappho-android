package com.sappho.audiobooks.data.remote

import com.sappho.audiobooks.data.repository.Session

/**
 * Tag of a request nobody is waiting for. It stays with the [session] it was
 * started with: that server, that sign-in. An expired access token is still
 * renewed, but when the server refuses that, or somebody else has signed in by
 * then, the request just fails: tokens stay as they are and nobody is signed
 * out. The app finds out when it is used.
 */
class QuietAuth(val session: Session)
