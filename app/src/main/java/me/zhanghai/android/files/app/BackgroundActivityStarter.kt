/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.app

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.annotation.MainThread
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import me.zhanghai.android.files.R
import me.zhanghai.android.files.util.NotificationChannelTemplate
import me.zhanghai.android.files.util.NotificationTemplate
import me.zhanghai.android.files.util.startActivitySafe

val backgroundActivityStartNotificationTemplate =
    NotificationTemplate(
        NotificationChannelTemplate(
            "background_activity_start",
            R.string.notification_channel_background_activity_start_name,
            NotificationManagerCompat.IMPORTANCE_HIGH,
            descriptionRes = R.string.notification_channel_background_activity_start_description,
            showBadge = false
        ),
        colorRes = R.color.color_primary,
        smallIcon = R.drawable.notification_icon,
        ongoing = true,
        autoCancel = true,
        category = NotificationCompat.CATEGORY_ERROR,
        priority = NotificationCompat.PRIORITY_HIGH
    )

object BackgroundActivityStarter {
    private const val EXTRA_QUESTION_ID = "me.zhanghai.android.files.extra.QUESTION_ID"

    // Questions nobody has seen yet. A notification can be swiped away or forbidden, and Android drops a dialog that
    // is started just when the user leaves; the job behind it would wait forever. They are asked again once Ordo is on
    // screen. Main thread only.
    private val openQuestions = linkedMapOf<Int, Intent>()

    // Every question a job still waits for, seen or not. Main thread only.
    private val waiting = mutableSetOf<Int>()

    // Long enough for a dialog that was just started to appear.
    private const val ASK_AGAIN_DELAY_MILLIS = 1500L

    private val mainHandler = Handler(Looper.getMainLooper())

    private val askAgain = Runnable {
        if (!isInForeground) return@Runnable
        // Android can drop this start too. Only creation confirms that the question reached a window.
        for (intent in openQuestions.values.toList()) application.startActivitySafe(intent)
    }

    @MainThread
    fun initialize(application: Application) {
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            // Opened from its notification: that is the answer to come, it must not be asked twice.
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                val id = activity.intent?.getIntExtra(EXTRA_QUESTION_ID, 0) ?: return
                val question = openQuestions[id] ?: return
                if (question.component != activity.componentName) return
                openQuestions -= id
                notificationManager.cancel(id)
            }

            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityResumed(activity: Activity) {
                mainHandler.removeCallbacks(askAgain)
                mainHandler.postDelayed(askAgain, ASK_AGAIN_DELAY_MILLIS)
            }

            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}

            // Taken down for its memory, not answered. Whoever then opens Ordo from the launcher clears the task without
            // this activity hearing of it, and the job would wait forever (Galaxy A15, 29.12.2026).
            override fun onActivityDestroyed(activity: Activity) {
                if (activity.isFinishing || activity.isChangingConfigurations) return
                val intent = activity.intent ?: return
                val id = intent.getIntExtra(EXTRA_QUESTION_ID, 0)
                if (id in waiting) openQuestions[id] = Intent(intent)
            }
        })
    }

    /** The job that asked with [intent] has its answer or no longer waits for one. */
    fun cancel(intent: Intent) {
        val id = intent.getIntExtra(EXTRA_QUESTION_ID, 0)
        if (id == 0) return
        mainHandler.post {
            waiting -= id
            openQuestions -= id
        }
        notificationManager.cancel(id)
    }

    /**
     * [isQuestion]: a job waits for the answer of [intent], which is one of Ordo's own dialogs. Only such an intent
     * is kept to be shown again; opening a file, sharing or installing must never happen a second time.
     */
    fun startActivity(
        intent: Intent,
        title: CharSequence,
        text: CharSequence?,
        context: Context,
        isQuestion: Boolean = false
    ) {
        // TODO: Only use new task when in background?
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val id = intent.hashCode()
        if (isQuestion && intent.component?.packageName == context.packageName) {
            intent.putExtra(EXTRA_QUESTION_ID, id)
            mainHandler.post {
                waiting += id
                openQuestions[id] = intent
            }
        }
        if (isInForeground) {
            context.startActivitySafe(intent)
        } else {
            notifyStartActivity(intent, id, title, text, context)
        }
    }

    val isInForeground: Boolean
        get() = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(
            Lifecycle.State.STARTED
        )

    // Without the permission to post notifications this shows nothing, and [openQuestions] asks later.
    @SuppressLint("MissingPermission")
    private fun notifyStartActivity(
        intent: Intent,
        id: Int,
        title: CharSequence,
        text: CharSequence?,
        context: Context
    ) {
        val pendingIntent = PendingIntent.getActivity(
            context, id, intent, PendingIntent.FLAG_ONE_SHOT or
                PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = backgroundActivityStartNotificationTemplate.createBuilder(context)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pendingIntent)
            .build()
        notificationManager.notify(id, notification)
    }
}
