/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import me.zhanghai.android.files.R

/** The home screen's sections in their default order; [id] is what the settings store. */
enum class HomeSection(val id: String, @StringRes val titleRes: Int, @DrawableRes val iconRes: Int) {
    RECENT("recent", R.string.home_recent, R.drawable.history_icon_white_24dp),
    CATEGORIES("categories", R.string.home_categories, R.drawable.design_grid_icon_24dp),
    STORAGE("storage", R.string.home_storage, R.drawable.device_icon_white_24dp),
    QUICK_ACCESS("quick_access", R.string.home_quick_access, R.drawable.directory_icon_white_24dp)
}

/**
 * The sections in the [stored] order (ids, comma-separated): unknown ids are dropped, a repeated one counts once
 * and the ones left out follow in their default order, so a section added later shows up by itself.
 */
fun homeSectionOrder(stored: String): List<HomeSection> =
    (stored.split(',').mapNotNull { id -> HomeSection.entries.find { it.id == id } } + HomeSection.entries).distinct()

private const val TABLET_MIN_WIDTH_DP = 600
private const val WIDE_MIN_WIDTH_DP = 840
// A phone on its side at 560 dpi is about 309 dp tall; 480 keeps tablets and portrait on the two-row grid.
private const val SHORT_WINDOW_HEIGHT_DP = 480
private const val TABLET_TILE_MIN_WIDTH_DP = 148

// The wider of the two ordoCardListGutter, and home_card_margin
private const val LIST_PADDING_DP = 13
private const val CARD_MARGIN_DP = 8

private fun tabletTileColumns(widthDp: Int, maximum: Int): Int {
    val tileFootprint = TABLET_TILE_MIN_WIDTH_DP + 2 * CARD_MARGIN_DP
    return ((widthDp - 2 * LIST_PADDING_DP) / tileFootprint).coerceIn(3, maximum)
}

// Text width of the longest tile title ("Screenshots", measured 73 sp) with a little air; titles are single words
// and a word never breaks, so a tile narrower than this can only cut it off.
private const val TILE_TITLE_WIDTH_SP = 76
private const val TILE_PADDING_DP = 8

/**
 * Phones keep three columns while a tile still holds its title at [fontScale], else two (320 dp wide, or large
 * text); tablet tiles never shrink below their readable 148 dp content width.
 */
// shortcut: two columns is the floor, so above about 1.5x text on 320 dp a title is cut again; add a one-column
// strip list if such a device shows up.
fun homeCategoryColumns(widthDp: Int, fontScale: Float = 1f): Int = when {
    widthDp >= TABLET_MIN_WIDTH_DP -> tabletTileColumns(widthDp, 6)
    (widthDp - 2 * LIST_PADDING_DP) / 3 - 2 * (CARD_MARGIN_DP + TILE_PADDING_DP) >= TILE_TITLE_WIDTH_SP * fontScale -> 3
    else -> 2
}

/**
 * Columns of the new design, whose tiles are all of one size: the most that still hold their titles and fill every
 * row. Only when no such number exists does the last row share the width.
 */
fun homeGoldenColumns(count: Int, widthDp: Int, fontScale: Float = 1f): Int {
    val gap = 8
    val tile = GOLDEN_TILE_MIN_WIDTH_SP * fontScale + GOLDEN_TILE_PADDING_DP
    val most = ((widthDp - 2 * GOLDEN_EDGE_DP + gap) / (tile + gap)).toInt().coerceIn(2, 12)
    return (most downTo 3).firstOrNull { count % it == 0 } ?: minOf(most, 3)
}

private const val GOLDEN_EDGE_DP = 21
private const val GOLDEN_TILE_MIN_WIDTH_SP = 80
private const val GOLDEN_TILE_PADDING_DP = 10

/**
 * Span count of the category grid: the smallest number every row of 1 to [columns] tiles divides evenly, so a
 * shorter last row can share the full width (3 columns: 6, 4: 12, 5 and 6: 60).
 */
fun homeTileSpanCount(columns: Int): Int = (1..columns).fold(1) { lcm, n -> lcm / gcd(lcm, n) * n }

private tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)

/** How many of [count] tiles are left for a last row that [columns] do not fill; 0 when every row is full. */
fun homeTileLastRowCount(count: Int, columns: Int): Int = count % columns

/** A tile of the incomplete last row is drawn as a strip (icon left, text beside it) like the tools row below. */
fun homeTileIsStrip(position: Int, count: Int, columns: Int): Boolean =
    position >= count - homeTileLastRowCount(count, columns)

/** Full rows give each tile one column; the tiles of an incomplete last row share the whole width equally. */
fun homeTileSpanSize(position: Int, count: Int, columns: Int): Int =
    homeTileSpanCount(columns) /
        if (homeTileIsStrip(position, count, columns)) homeTileLastRowCount(count, columns) else columns

fun homeRecentColumns(widthDp: Int, newDesign: Boolean = false): Int =
    if (widthDp < TABLET_MIN_WIDTH_DP) (if (newDesign) 3 else 4) else tabletTileColumns(widthDp, 8)

internal fun homeRecentRowWidth(available: Int, margins: Int, columns: Int, newDesign: Boolean): Int =
    ((if (newDesign) available / (columns - 0.4f) else available.toFloat() / columns).toInt() - margins).coerceAtLeast(1)

internal fun homeRecentImageHeight(
    width: Int, windowHeight: Int, legacyWidth: Int, shortWindow: Boolean, captionHeight: Int
): Int = if (shortWindow) phiTileHeight(legacyWidth)
    else minOf(width * 4 / 3, windowHeight / 3 - captionHeight).coerceAtLeast(1)

internal fun homeRecentShortWindow(heightDp: Int): Boolean = heightDp < SHORT_WINDOW_HEIGHT_DP

fun homeRecentNameLines(widthDp: Int, newDesign: Boolean = false): Int =
    if (widthDp < TABLET_MIN_WIDTH_DP && !newDesign) 1 else 2

fun homeQuickAccessColumns(widthDp: Int): Int = when {
    widthDp < TABLET_MIN_WIDTH_DP -> 3
    widthDp < WIDE_MIN_WIDTH_DP -> 5
    else -> 8
}

/** Two rows of recents hide the categories on a short landscape phone; one row leaves them on screen. */
fun homeRecentGridRows(heightDp: Int, newDesign: Boolean = false, fontScale: Float = 1f): Int =
    if (homeRecentShortWindow(heightDp) || newDesign && heightDp / fontScale.coerceAtLeast(1f) < SHORT_WINDOW_HEIGHT_DP) 1 else 2

fun homeStorageColumns(widthDp: Int, storageCount: Int): Int =
    if (widthDp >= WIDE_MIN_WIDTH_DP && storageCount >= 2) 2 else 1

/**
 * How much glass the search bar shows, 0 to 1: it fades in over the first [edgePx] of content that lies under the
 * bar. At the top that is how far the page is scrolled down; at the bottom, how much page is left below.
 */
fun homeHeaderGlassAmount(atBottom: Boolean, scrollY: Int, scrollRange: Int, edgePx: Float): Float =
    ((if (atBottom) scrollRange - scrollY else scrollY) / edgePx).coerceIn(0f, 1f)

/**
 * Top and bottom padding of the home page's scroll area: the search bar covers [barHeight] at the top or the
 * bottom, so the last tile ends above it whichever side it is on.
 */
fun homeScrollPadding(
    atBottom: Boolean,
    insetTop: Int,
    insetBottom: Int,
    barHeight: Int,
    basePaddingBottom: Int
): Pair<Int, Int> =
    if (atBottom) insetTop to basePaddingBottom + insetBottom + barHeight
    else insetTop + barHeight to basePaddingBottom + insetBottom
