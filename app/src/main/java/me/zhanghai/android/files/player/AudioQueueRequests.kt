/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.player

import java.net.URI
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java8.nio.file.Path
import java8.nio.file.Paths
import me.zhanghai.android.files.viewer.PathChanges
import me.zhanghai.android.files.viewer.Renamed

/**
 * The queue Ordo's own screens hand to a player. AudioPlayerActivity and VideoPlayerActivity are exported, so the
 * queue never travels in the intent: the intent only carries a random token for a request kept in this process.
 * Another app cannot forge one, and after the process is gone the token is void.
 */
object AudioQueueRequests {
    class Request(
        val paths: List<Path>, val startIndex: Int, val uris: List<String> = emptyList(),
        val playlist: Boolean = false, val shuffle: Boolean = false, val shuffleOrder: IntArray? = null
    )

    private val pending = ConcurrentHashMap<String, Request>()

    /** Keeps [request] for the player about to open and returns its token. */
    fun register(request: Request): String =
        UUID.randomUUID().toString().also { pending[it] = request }

    fun from(token: String?): Request? = token?.let { pending[it] }

    /** Replaces the queue for an open player (e.g. after a delete) while the token stays the same. */
    fun update(token: String?, transform: (Request) -> Request) {
        if (token == null) return
        pending.computeIfPresent(token) { _, request -> transform(request) }
    }

    /** The path list may still be waiting for a controller. Running video queues maintain their own URI lists. */
    internal fun follow(changes: PathChanges) {
        for (token in pending.keys) update(token) { request ->
            var start = 0
            val paths = request.paths.mapIndexedNotNull { index, path ->
                val next = changes(path.toUri().toString())
                if (next == Renamed.Gone) return@mapIndexedNotNull null
                if (index < request.startIndex) ++start
                if (next is Renamed.To) Paths.get(URI.create(next.name)) else path
            }
            if (paths == request.paths) request else Request(
                paths, start.coerceAtMost(paths.lastIndex.coerceAtLeast(0)), request.uris,
                request.playlist, request.shuffle, request.shuffleOrder?.takeIf { paths.size == request.paths.size }
            )
        }
    }

    internal fun forget(uris: Set<String>) {
        for (token in pending.keys) update(token) { request ->
            val kept = request.paths.indices.filter { request.paths[it].toUri().toString() !in uris }
            if (kept.size == request.paths.size) return@update request
            val start = kept.count { it < request.startIndex }.coerceAtMost(kept.lastIndex.coerceAtLeast(0))
            Request(kept.map(request.paths::get), start, request.uris, request.playlist, request.shuffle)
        }
    }

    /** The player has taken the queue over (or is gone for good): the token is void. */
    fun release(token: String?) {
        token?.let { pending.remove(it) }
    }
}
