/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.testing

import org.junit.runner.Description
import org.junit.runner.Runner
import org.junit.runner.manipulation.Filter
import org.junit.runner.manipulation.Filterable
import org.junit.runner.notification.RunNotifier
import org.robolectric.ParameterizedRobolectricTestRunner

/** What only these servers can do; for the others there is no such test, so that "skipped" means "was not run". */
@Target(AnnotationTarget.FUNCTION)
internal annotation class OnlyOn(vararg val kinds: String)

/** Runs a class once per server kind, without the tests that do not apply to a kind ([OnlyOn]). */
internal class RealServerRunner(type: Class<*>) : Runner(), Filterable {
    private val runner = ParameterizedRobolectricTestRunner(type).apply {
        filter(object : Filter() {
            override fun shouldRun(description: Description): Boolean {
                if (!description.isTest) return description.children.any(::shouldRun)
                val kinds = description.getAnnotation(OnlyOn::class.java)?.kinds ?: return true
                return kinds.any { description.methodName.endsWith("[$it]") }
            }

            override fun describe() = "tests that apply to the server"
        })
    }

    override fun getDescription(): Description = runner.description

    override fun run(notifier: RunNotifier) = runner.run(notifier)

    override fun filter(filter: Filter) = runner.filter(filter)
}
