/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import me.zhanghai.android.files.app.defaultSharedPreferences

internal interface RecipeClipboardPreferences {
    fun read(): String?
    fun write(value: String): Boolean
}

internal class RecipeClipboardStore(private val preferences: RecipeClipboardPreferences) {
    @Volatile
    private var cachedRecipe: EditRecipe? = null

    fun copy(recipe: EditRecipe): Boolean {
        require(recipe.operations.isNotEmpty())
        if (!preferences.write(recipe.toJson())) return false
        cachedRecipe = recipe
        return true
    }

    fun load(): EditRecipe? {
        cachedRecipe?.let { return it }
        val json = preferences.read() ?: return null
        return EditRecipe.parse(json).recipe.also { cachedRecipe = it }
    }
}

internal object EditRecipeClipboard {
    private const val KEY = "image_edit_recipe_clipboard"

    private val store by lazy {
        RecipeClipboardStore(object : RecipeClipboardPreferences {
            override fun read(): String? = defaultSharedPreferences.getString(KEY, null)

            // apply(): "Copy settings" runs on the main thread, and a recipe with brush masks is hundreds of KB.
            override fun write(value: String): Boolean {
                defaultSharedPreferences.edit().putString(KEY, value).apply()
                return true
            }
        })
    }

    fun copy(recipe: EditRecipe): Boolean = store.copy(recipe)
    fun load(): EditRecipe? = store.load()
}

fun EditRecipe.forPaste(includeCropAndRotation: Boolean): EditRecipe =
    copy(operations = operations.filterNot { operation ->
        operation is HealOperation || (!includeCropAndRotation &&
            (operation is CropOperation || operation is RotateOperation || operation is FlipOperation))
    })
