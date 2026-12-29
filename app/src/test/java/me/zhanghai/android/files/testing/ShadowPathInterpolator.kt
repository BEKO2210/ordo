/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.testing

import android.graphics.Path
import android.view.animation.PathInterpolator
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadow.api.Shadow
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/**
 * Robolectric's native graphics now and then read a number of a path past the end of its text: a curve of Android's round
 * progress drawable that ends at 1 then ends at 1.1, Android refuses it, and every screen with that drawable fails for the
 * rest of the process (15 tests of the film player, 29.12.2026, seen with 34 and 36). Such a curve ends at 1 again here.
 */
@Implements(PathInterpolator::class)
class ShadowPathInterpolator {
    @RealObject
    private lateinit var real: PathInterpolator

    @Implementation
    protected fun initPath(path: Path) {
        val points = path.approximate(0.002f)
        val x = FloatArray(points.size / 3) { points[it * 3 + 1] }
        val y = FloatArray(points.size / 3) { points[it * 3 + 2] }
        if (x.first() == 0f && y.first() == 0f && x.last() in 1f..1.2f && y.last() in 1f..1.2f && x.last() + y.last() > 2f) {
            x[x.lastIndex] = 1f
            y[y.lastIndex] = 1f
            ReflectionHelpers.setField(real, "mX", x)
            ReflectionHelpers.setField(real, "mY", y)
            return
        }
        Shadow.directlyOn<Any?, PathInterpolator>(
            real, PathInterpolator::class.java, "initPath", ClassParameter.from(Path::class.java, path)
        )
    }
}
