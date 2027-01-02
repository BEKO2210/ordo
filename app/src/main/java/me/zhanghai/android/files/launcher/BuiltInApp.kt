/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.launcher

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.StrictMode
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.defaultSharedPreferences
import me.zhanghai.android.files.util.withDiskAccessAllowed

/**
 * Ordo's built-in apps that can get their own launcher icon. Every style has an alias for
 * every colour. An app without [aliasPrefix] is announced in the settings but has no icon to switch on.
 * Nothing here is ever enabled by Ordo itself: only the user's switch does it.
 */
enum class BuiltInApp(val aliasPrefix: String?, @StringRes val labelRes: Int, @DrawableRes val iconRes: Int) {
    MUSIC("me.zhanghai.android.files.launcher.Music", R.string.launcher_music_label, R.drawable.audio_icon_white_24dp),
    VIDEO("me.zhanghai.android.files.launcher.Video", R.string.launcher_video_label, R.drawable.video_icon_white_24dp),
    IMAGES("me.zhanghai.android.files.launcher.Images", R.string.launcher_images_label, R.drawable.image_icon_white_24dp),
    TEXT("me.zhanghai.android.files.launcher.Text", R.string.ordo_text_title, R.drawable.text_file_icon_white_24dp),
    PDF("me.zhanghai.android.files.launcher.Pdf", R.string.launcher_pdf_label, R.drawable.pdf_app_icon_24dp);

    val isAvailable: Boolean
        get() = aliasPrefix != null

    companion object {
        /** The manifest declares every alias disabled; the icon only appears when the user switches it on. */
        const val ENABLED_BY_DEFAULT = false

        val available: List<BuiltInApp>
            get() = entries.filter { it.isAvailable }

        /** [PackageManager.getComponentEnabledSetting] answers DEFAULT as long as nobody changed the alias. */
        fun isEnabled(state: Int, byDefault: Boolean = ENABLED_BY_DEFAULT): Boolean =
            when (state) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> byDefault
                else -> false
            }
    }
}

/**
 * The background colours an icon can have, in the order of utils/launcher-icon-colors.py, which writes the
 * icons and aliases. Blue is the original colour and default; its aliases are the hand-written `HomeAlias`,
 * `MusicAlias` and `VideoAlias`.
 */
enum class IconColor(val aliasSuffix: String, @ColorRes val colorRes: Int, @StringRes val labelRes: Int) {
    BLUE("Alias", R.color.launcher_icon_blue, R.string.launcher_color_blue),
    TEAL("Teal", R.color.launcher_icon_teal, R.string.launcher_color_teal),
    GREEN("Green", R.color.launcher_icon_green, R.string.launcher_color_green),
    AMBER("Amber", R.color.launcher_icon_amber, R.string.launcher_color_amber),
    RED("Red", R.color.launcher_icon_red, R.string.launcher_color_red),
    PINK("Pink", R.color.launcher_icon_pink, R.string.launcher_color_pink),
    VIOLET("Violet", R.color.launcher_icon_violet, R.string.launcher_color_violet),
    GRAPHITE("Graphite", R.color.launcher_icon_graphite, R.string.launcher_color_graphite)
}

enum class IconStyle(val aliasSuffix: String, @StringRes val labelRes: Int) {
    PULSE("", R.string.launcher_icon_style_pulse),
    INLAY("Inlay", R.string.launcher_icon_style_inlay),
    FOLD("Fold", R.string.launcher_icon_style_fold)
}

/** Which alias belongs to which colour, and how to get from one to another. Pure, so it is tested without a device. */
object IconAliases {
    /** Ordo's own icon: always there, only its colour changes. */
    const val HOME = "me.zhanghai.android.files.launcher.Home"

    fun name(prefix: String, color: IconColor): String = prefix + color.aliasSuffix

    /** `MusicInlay` and `MusicFold` are blue: their names are from before the styles had colours and stay as they are. */
    fun name(prefix: String, color: IconColor, style: IconStyle): String =
        when {
            style == IconStyle.PULSE -> name(prefix, color)
            color == IconColor.BLUE -> prefix + style.aliasSuffix
            else -> prefix + style.aliasSuffix + color.aliasSuffix
        }

    /** Ordo's own icon has only one drawing. */
    private fun styles(prefix: String): List<IconStyle> =
        if (prefix == HOME) listOf(IconStyle.PULSE) else IconStyle.entries

    fun all(prefix: String): List<String> =
        styles(prefix).flatMap { style -> IconColor.entries.map { name(prefix, it, style) } }

    /** Only Ordo's blue icon is enabled in the manifest. */
    fun enabledByDefault(alias: String): Boolean = alias == name(HOME, IconColor.BLUE)

    /** The colour whose alias is on, or null when none is (a built-in app switched off). */
    fun current(prefix: String, isEnabled: (String) -> Boolean): IconColor? =
        IconColor.entries.firstOrNull { color -> styles(prefix).any { isEnabled(name(prefix, color, it)) } }

    fun currentStyle(prefix: String, isEnabled: (String) -> Boolean): IconStyle? =
        styles(prefix).firstOrNull { style -> IconColor.entries.any { isEnabled(name(prefix, it, style)) } }

    /**
     * The switches that leave exactly [color] on, in order: the new alias goes on before the others go off, so there
     * is never a moment without a launcher entry. Aliases already in the wanted state are left alone.
     */
    fun switchesFor(prefix: String, color: IconColor, isEnabled: (String) -> Boolean): List<Pair<String, Boolean>> =
        switchesFor(prefix, color, IconStyle.PULSE, isEnabled)

    fun switchesFor(
        prefix: String,
        color: IconColor,
        style: IconStyle,
        isEnabled: (String) -> Boolean
    ): List<Pair<String, Boolean>> =
        (listOf(name(prefix, color, style) to true) +
            all(prefix).filter { it != name(prefix, color, style) }.map { it to false })
            .filter { (alias, on) -> isEnabled(alias) != on }

    /** A saved colour differs from the one on the home screen (an icon switched off has none and is left alone). */
    fun needsReconcile(saved: IconColor?, current: IconColor?): Boolean =
        saved != null && current != null && saved != current

    /** Switching a built-in app off: every colour of it goes off. */
    fun switchesOff(prefix: String, isEnabled: (String) -> Boolean): List<Pair<String, Boolean>> =
        all(prefix).filter(isEnabled).map { it to false }
}

/** Reads and switches the launcher icons of Ordo and its built-in apps through the real component state. */
object LauncherIcons {
    private fun component(context: Context, alias: String) = ComponentName(context.packageName, alias)
    private const val STYLE_KEY = "launcher_icon_style"

    private fun isAliasEnabled(context: Context, alias: String): Boolean =
        BuiltInApp.isEnabled(
            context.packageManager.getComponentEnabledSetting(component(context, alias)),
            IconAliases.enabledByDefault(alias)
        )

    fun isEnabled(context: Context, app: BuiltInApp): Boolean =
        app.aliasPrefix?.let { style(context, it) } != null

    /** The colour on the home screen, or null while the icon is switched off. */
    fun color(context: Context, prefix: String): IconColor? =
        IconAliases.current(prefix) { isAliasEnabled(context, it) }

    /** The style on the home screen, or null while the icon is switched off. */
    fun style(context: Context, prefix: String): IconStyle? =
        IconAliases.currentStyle(prefix) { isAliasEnabled(context, it) }

    fun chosenStyle(context: Context): IconStyle =
        defaultSharedPreferences.getString(STYLE_KEY, null)
            ?.let { name -> IconStyle.entries.firstOrNull { it.name == name } }
            ?: IconStyle.PULSE

    /**
     * The colour the user chose: one still waiting for Ordo to go to the background, else the one on the home screen,
     * else for an icon switched off the one it will get (remembered, blue at first).
     */
    fun chosenColor(context: Context, prefix: String): IconColor =
        storedColor(prefix).takeIf { prefix in pending } ?: color(context, prefix) ?: storedColor(prefix)
            ?: IconColor.BLUE

    private fun storedColor(prefix: String): IconColor? =
        defaultSharedPreferences.getString(colorKey(prefix), null)
            ?.let { name -> IconColor.entries.firstOrNull { it.name == name } }

    /** Icons whose new colour is applied once Ordo is in the background; see [setColor]. */
    private val pending = mutableSetOf<String>()

    /** The same resources as the aliases, without PackageManager loading our APK again for each preview. */
    fun icon(context: Context, prefix: String, color: IconColor, style: IconStyle = chosenStyle(context)): Drawable? =
        iconRes(prefix, color, style)?.let { ContextCompat.getDrawable(context, it) }

    @DrawableRes
    fun monochromeIconRes(prefix: String, style: IconStyle): Int? =
        when (prefix) {
            "me.zhanghai.android.files.launcher.Music" -> when (style) {
                IconStyle.PULSE -> R.drawable.ic_launcher_music_pulse_monochrome
                IconStyle.INLAY -> R.drawable.ic_launcher_music_inlay_monochrome
                IconStyle.FOLD -> R.drawable.ic_launcher_music_fold_monochrome
            }
            "me.zhanghai.android.files.launcher.Video" -> when (style) {
                IconStyle.PULSE -> R.drawable.ic_launcher_video_pulse_monochrome
                IconStyle.INLAY -> R.drawable.ic_launcher_video_inlay_monochrome
                IconStyle.FOLD -> R.drawable.ic_launcher_video_fold_monochrome
            }
            else -> null
        }

    @DrawableRes
    internal fun iconRes(prefix: String, color: IconColor, style: IconStyle = IconStyle.PULSE): Int? {
        if (style != IconStyle.PULSE) {
            // In the order of IconColor.
            val icons = when (style) {
                IconStyle.PULSE -> null
                IconStyle.INLAY -> when (prefix) {
                    "me.zhanghai.android.files.launcher.Music" -> intArrayOf(
                        R.mipmap.ic_launcher_music_inlay, R.mipmap.ic_launcher_music_inlay_teal,
                        R.mipmap.ic_launcher_music_inlay_green, R.mipmap.ic_launcher_music_inlay_amber,
                        R.mipmap.ic_launcher_music_inlay_red, R.mipmap.ic_launcher_music_inlay_pink,
                        R.mipmap.ic_launcher_music_inlay_violet, R.mipmap.ic_launcher_music_inlay_graphite
                    )
                    "me.zhanghai.android.files.launcher.Video" -> intArrayOf(
                        R.mipmap.ic_launcher_video_inlay, R.mipmap.ic_launcher_video_inlay_teal,
                        R.mipmap.ic_launcher_video_inlay_green, R.mipmap.ic_launcher_video_inlay_amber,
                        R.mipmap.ic_launcher_video_inlay_red, R.mipmap.ic_launcher_video_inlay_pink,
                        R.mipmap.ic_launcher_video_inlay_violet, R.mipmap.ic_launcher_video_inlay_graphite
                    )
                    "me.zhanghai.android.files.launcher.Images" -> intArrayOf(
                        R.mipmap.ic_launcher_images_inlay, R.mipmap.ic_launcher_images_inlay_teal,
                        R.mipmap.ic_launcher_images_inlay_green, R.mipmap.ic_launcher_images_inlay_amber,
                        R.mipmap.ic_launcher_images_inlay_red, R.mipmap.ic_launcher_images_inlay_pink,
                        R.mipmap.ic_launcher_images_inlay_violet, R.mipmap.ic_launcher_images_inlay_graphite
                    )
                    "me.zhanghai.android.files.launcher.Text" -> intArrayOf(
                        R.mipmap.ic_launcher_text_inlay, R.mipmap.ic_launcher_text_inlay_teal,
                        R.mipmap.ic_launcher_text_inlay_green, R.mipmap.ic_launcher_text_inlay_amber,
                        R.mipmap.ic_launcher_text_inlay_red, R.mipmap.ic_launcher_text_inlay_pink,
                        R.mipmap.ic_launcher_text_inlay_violet, R.mipmap.ic_launcher_text_inlay_graphite
                    )
                    "me.zhanghai.android.files.launcher.Pdf" -> intArrayOf(
                        R.mipmap.ic_launcher_pdf_inlay, R.mipmap.ic_launcher_pdf_inlay_teal,
                        R.mipmap.ic_launcher_pdf_inlay_green, R.mipmap.ic_launcher_pdf_inlay_amber,
                        R.mipmap.ic_launcher_pdf_inlay_red, R.mipmap.ic_launcher_pdf_inlay_pink,
                        R.mipmap.ic_launcher_pdf_inlay_violet, R.mipmap.ic_launcher_pdf_inlay_graphite
                    )
                    else -> null
                }
                IconStyle.FOLD -> when (prefix) {
                    "me.zhanghai.android.files.launcher.Music" -> intArrayOf(
                        R.mipmap.ic_launcher_music_fold, R.mipmap.ic_launcher_music_fold_teal,
                        R.mipmap.ic_launcher_music_fold_green, R.mipmap.ic_launcher_music_fold_amber,
                        R.mipmap.ic_launcher_music_fold_red, R.mipmap.ic_launcher_music_fold_pink,
                        R.mipmap.ic_launcher_music_fold_violet, R.mipmap.ic_launcher_music_fold_graphite
                    )
                    "me.zhanghai.android.files.launcher.Video" -> intArrayOf(
                        R.mipmap.ic_launcher_video_fold, R.mipmap.ic_launcher_video_fold_teal,
                        R.mipmap.ic_launcher_video_fold_green, R.mipmap.ic_launcher_video_fold_amber,
                        R.mipmap.ic_launcher_video_fold_red, R.mipmap.ic_launcher_video_fold_pink,
                        R.mipmap.ic_launcher_video_fold_violet, R.mipmap.ic_launcher_video_fold_graphite
                    )
                    "me.zhanghai.android.files.launcher.Images" -> intArrayOf(
                        R.mipmap.ic_launcher_images_fold, R.mipmap.ic_launcher_images_fold_teal,
                        R.mipmap.ic_launcher_images_fold_green, R.mipmap.ic_launcher_images_fold_amber,
                        R.mipmap.ic_launcher_images_fold_red, R.mipmap.ic_launcher_images_fold_pink,
                        R.mipmap.ic_launcher_images_fold_violet, R.mipmap.ic_launcher_images_fold_graphite
                    )
                    "me.zhanghai.android.files.launcher.Text" -> intArrayOf(
                        R.mipmap.ic_launcher_text_fold, R.mipmap.ic_launcher_text_fold_teal,
                        R.mipmap.ic_launcher_text_fold_green, R.mipmap.ic_launcher_text_fold_amber,
                        R.mipmap.ic_launcher_text_fold_red, R.mipmap.ic_launcher_text_fold_pink,
                        R.mipmap.ic_launcher_text_fold_violet, R.mipmap.ic_launcher_text_fold_graphite
                    )
                    "me.zhanghai.android.files.launcher.Pdf" -> intArrayOf(
                        R.mipmap.ic_launcher_pdf_fold, R.mipmap.ic_launcher_pdf_fold_teal,
                        R.mipmap.ic_launcher_pdf_fold_green, R.mipmap.ic_launcher_pdf_fold_amber,
                        R.mipmap.ic_launcher_pdf_fold_red, R.mipmap.ic_launcher_pdf_fold_pink,
                        R.mipmap.ic_launcher_pdf_fold_violet, R.mipmap.ic_launcher_pdf_fold_graphite
                    )
                    else -> null
                }
            }
            return icons?.get(color.ordinal)
        }
        return when (prefix) {
            IconAliases.HOME -> when (color) {
                IconColor.BLUE -> R.mipmap.launcher_icon
                IconColor.TEAL -> R.mipmap.launcher_icon_teal
                IconColor.GREEN -> R.mipmap.launcher_icon_green
                IconColor.AMBER -> R.mipmap.launcher_icon_amber
                IconColor.RED -> R.mipmap.launcher_icon_red
                IconColor.PINK -> R.mipmap.launcher_icon_pink
                IconColor.VIOLET -> R.mipmap.launcher_icon_violet
                IconColor.GRAPHITE -> R.mipmap.launcher_icon_graphite
            }
            "me.zhanghai.android.files.launcher.Music" -> when (color) {
                IconColor.BLUE -> R.mipmap.ic_launcher_music
                IconColor.TEAL -> R.mipmap.ic_launcher_music_teal
                IconColor.GREEN -> R.mipmap.ic_launcher_music_green
                IconColor.AMBER -> R.mipmap.ic_launcher_music_amber
                IconColor.RED -> R.mipmap.ic_launcher_music_red
                IconColor.PINK -> R.mipmap.ic_launcher_music_pink
                IconColor.VIOLET -> R.mipmap.ic_launcher_music_violet
                IconColor.GRAPHITE -> R.mipmap.ic_launcher_music_graphite
            }
            "me.zhanghai.android.files.launcher.Images" -> when (color) {
                IconColor.BLUE -> R.mipmap.ic_launcher_images
                IconColor.TEAL -> R.mipmap.ic_launcher_images_teal
                IconColor.GREEN -> R.mipmap.ic_launcher_images_green
                IconColor.AMBER -> R.mipmap.ic_launcher_images_amber
                IconColor.RED -> R.mipmap.ic_launcher_images_red
                IconColor.PINK -> R.mipmap.ic_launcher_images_pink
                IconColor.VIOLET -> R.mipmap.ic_launcher_images_violet
                IconColor.GRAPHITE -> R.mipmap.ic_launcher_images_graphite
            }
            "me.zhanghai.android.files.launcher.Text" -> when (color) {
                IconColor.BLUE -> R.mipmap.ic_launcher_text
                IconColor.TEAL -> R.mipmap.ic_launcher_text_teal
                IconColor.GREEN -> R.mipmap.ic_launcher_text_green
                IconColor.AMBER -> R.mipmap.ic_launcher_text_amber
                IconColor.RED -> R.mipmap.ic_launcher_text_red
                IconColor.PINK -> R.mipmap.ic_launcher_text_pink
                IconColor.VIOLET -> R.mipmap.ic_launcher_text_violet
                IconColor.GRAPHITE -> R.mipmap.ic_launcher_text_graphite
            }
            "me.zhanghai.android.files.launcher.Pdf" -> when (color) {
                IconColor.BLUE -> R.mipmap.ic_launcher_pdf
                IconColor.TEAL -> R.mipmap.ic_launcher_pdf_teal
                IconColor.GREEN -> R.mipmap.ic_launcher_pdf_green
                IconColor.AMBER -> R.mipmap.ic_launcher_pdf_amber
                IconColor.RED -> R.mipmap.ic_launcher_pdf_red
                IconColor.PINK -> R.mipmap.ic_launcher_pdf_pink
                IconColor.VIOLET -> R.mipmap.ic_launcher_pdf_violet
                IconColor.GRAPHITE -> R.mipmap.ic_launcher_pdf_graphite
            }
            "me.zhanghai.android.files.launcher.Video" -> when (color) {
                IconColor.BLUE -> R.mipmap.ic_launcher_video
                IconColor.TEAL -> R.mipmap.ic_launcher_video_teal
                IconColor.GREEN -> R.mipmap.ic_launcher_video_green
                IconColor.AMBER -> R.mipmap.ic_launcher_video_amber
                IconColor.RED -> R.mipmap.ic_launcher_video_red
                IconColor.PINK -> R.mipmap.ic_launcher_video_pink
                IconColor.VIOLET -> R.mipmap.ic_launcher_video_violet
                IconColor.GRAPHITE -> R.mipmap.ic_launcher_video_graphite
            }
            else -> null
        }
    }

    /**
     * Remembers [color] for the icon with [prefix] and, while the icon is on (Ordo's always is), switches to it.
     * Returns false when the system refused; the caller then shows the real state again.
     */
    fun setColor(context: Context, prefix: String, color: IconColor): Boolean {
        defaultSharedPreferences.edit { putString(colorKey(prefix), color.name) }
        val style = style(context, prefix) ?: return true
        if (prefix == IconAliases.HOME) {
            // One UI (Galaxy Tab S9, measured 17.11.2026) closes Ordo's task when the alias that started it is
            // disabled, DONT_KILL_APP or not: Ordo's own icon changes only once Ordo is in the background.
            applyInBackground(context, prefix)
            return true
        }
        return apply(context, IconAliases.switchesFor(prefix, color, style) { isAliasEnabled(context, it) })
    }

    /** Changes active built-in app aliases without restarting Ordo; the home-screen icon is not included. */
    fun setStyle(context: Context, style: IconStyle): Boolean {
        val activeApps = BuiltInApp.available.mapNotNull { app ->
            val prefix = app.aliasPrefix ?: return@mapNotNull null
            val current = this.style(context, prefix) ?: return@mapNotNull null
            val color = chosenColor(context, prefix)
            // In 1.8.0 Inlay and Fold only had blue aliases. An explicit blue choice also saves blue.
            prefix to if (current != IconStyle.PULSE && color == IconColor.BLUE) storedColor(prefix) ?: color else color
        }
        val switches = activeApps.flatMap { (prefix, color) ->
            IconAliases.switchesFor(prefix, color, style) { isAliasEnabled(context, it) }
        }
        if (!apply(context, switches)) return false
        defaultSharedPreferences.edit {
            putString(STYLE_KEY, style.name)
            activeApps.forEach { (prefix, color) -> putString(colorKey(prefix), color.name) }
        }
        LauncherShortcuts.publish(context)
        return true
    }

    /**
     * At process start: a colour saved for Ordo's own icon but never applied (Ordo was killed before it went to the
     * background) is applied at this session's next ON_STOP, so a choice never gets lost.
     */
    fun reconcile(context: Context) {
        val prefix = IconAliases.HOME
        if (IconAliases.needsReconcile(storedColor(prefix), color(context, prefix))) applyInBackground(context, prefix)
    }

    private fun applyInBackground(context: Context, prefix: String) {
        if (!pending.add(prefix)) return
        val appContext = context.applicationContext
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) {
                owner.lifecycle.removeObserver(this)
                pending.remove(prefix)
                val chosen = storedColor(prefix) ?: return
                apply(appContext, IconAliases.switchesFor(prefix, chosen) { isAliasEnabled(appContext, it) })
                // The long-press entries belonged to the alias that just went off.
                LauncherShortcuts.publish(appContext)
            }
        })
    }

    /** True while Ordo's own new icon colour waits for Ordo to go to the background. */
    fun isPending(prefix: String): Boolean = prefix in pending

    /** Returns false when the system refused; the caller then shows the real state again. */
    fun setEnabled(context: Context, app: BuiltInApp, enabled: Boolean): Boolean {
        val prefix = app.aliasPrefix ?: return false
        val isEnabled = { alias: String -> isAliasEnabled(context, alias) }
        return apply(
            context,
            if (enabled) {
                IconAliases.switchesFor(prefix, chosenColor(context, prefix), chosenStyle(context), isEnabled)
            } else {
                IconAliases.switchesOff(prefix, isEnabled)
            }
        )
    }

    private fun apply(context: Context, switches: List<Pair<String, Boolean>>): Boolean =
        try {
            // The package manager reads the disk inside the binder call (A15, 15.12.2026); that read is not Ordo's.
            StrictMode::class.withDiskAccessAllowed {
                for ((alias, on) in switches) {
                    context.packageManager.setComponentEnabledSetting(
                        component(context, alias),
                        if (on) {
                            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                        } else {
                            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                        },
                        PackageManager.DONT_KILL_APP
                    )
                }
            }
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }

    private fun colorKey(prefix: String) = "launcher_color_${prefix.substringAfterLast('.')}"
}
