/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.gallery

import android.content.Intent
import android.net.Uri
import java.net.URI
import java8.nio.file.Path
import java8.nio.file.Paths
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.fileProviderUri
import me.zhanghai.android.files.util.createSendStreamIntent
import me.zhanghai.android.files.util.withChooser

/** Use the same local/content path choice as the image viewer, including URI-only images. */
internal val GalleryImage.path: Path
    get() = filePath?.let { Paths.get(it) } ?: Paths.get(URI.create(uri))

internal fun Collection<GalleryImage>.createGalleryShareIntent(): Intent? {
    if (isEmpty()) return null
    val uris = map { image ->
        image.filePath?.let { Paths.get(it).fileProviderUri } ?: Uri.parse(image.uri)
    }
    // The file list's helper supplies SEND/SEND_MULTIPLE, ClipData and explicit read grants.
    return uris.createSendStreamIntent(map { MimeType(it.mimeType) }).withChooser()
}

/** Keep the existing date/album order while removing pending deletes, including empty groups. */
internal fun GalleryState.withVisibleImages(visible: List<GalleryImage>): GalleryState {
    if (visible === images) return this
    val uris = visible.mapTo(HashSet()) { it.uri }
    return copy(
        images = visible,
        sections = sections.mapNotNull { section ->
            section.images.filter { it.uri in uris }.takeIf { it.isNotEmpty() }
                ?.let { section.copy(images = it) }
        },
        albums = albums.mapNotNull { album ->
            album.images.filter { it.uri in uris }.takeIf { it.isNotEmpty() }
                ?.let { album.copy(cover = it.first(), images = it) }
        }
    )
}
