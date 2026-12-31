/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.video.seek

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.content.getSystemService
import androidx.core.view.isVisible
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.VideoPlayerActivityBinding
import me.zhanghai.android.files.design.clipToRoundRect
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.WordLabel
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.viewer.image.ImageViewerActivity
import me.zhanghai.android.files.viewer.video.raisedPane
import me.zhanghai.android.files.viewer.video.videoAccent
import me.zhanghai.android.files.viewer.video.videoInk

/** Both views belong to the controls, so hiding or locking the player leaves just the film. */
internal class SnapshotControls(
    private val binding: VideoPlayerActivityBinding,
    private val frameBar: View,
    private val zoom: View,
    save: () -> Unit,
    private val launch: (Intent) -> Unit,
    private val afterTimeout: () -> Unit
) {
    private val context = binding.root.context
    private val modern = Settings.isNewDesign
    private val gap = px(8)
    private fun px(dp: Int) = context.dpToDimensionPixelSize(dp.toFloat())

    private fun action(label: Int, click: () -> Unit) = WordLabel(context).apply {
        setText(label)
        textSize = 14f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(context.videoAccent)
        gravity = Gravity.CENTER
        minHeight = px(48)
        minWidth = px(48)
        setPaddingRelative(gap, 0, gap, 0)
        accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = Button::class.java.name
            }
        }
        isFocusable = true
        setOnClickListener { click() }
    }

    internal val button = action(R.string.video_seek_snapshot, save).apply {
        setTextColor(context.videoInk)
        setPaddingRelative(px(16), 0, px(16), 0)
        background = raisedPane(context, if (modern) 24f else 8f)
        val icon = if (modern) R.drawable.video_camera_line_icon_24dp else R.drawable.camera_icon_white_24dp
        setCompoundDrawablesRelativeWithIntrinsicBounds(context.getDrawable(icon)!!.mutate().apply {
            setTint(context.videoAccent)
        }, null, null, null)
        compoundDrawablePadding = gap
    }

    private val image = ImageView(context).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        clipToRoundRect(px(if (modern) 10 else 4).toFloat())
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val status = WordLabel(context).apply {
        setTextColor(context.videoInk)
        setPaddingRelative(gap, 0, gap, 0)
        textSize = 14f
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private var saved: SavedFrame? = null
    internal val preview: LinearLayout = object : LinearLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            // In a low window a single line fits above the transport buttons. Long labels keep both rows.
            val compact = MeasureSpec.getSize(heightMeasureSpec) < px(400) &&
                MeasureSpec.getSize(widthMeasureSpec) > px(480) * maxOf(1f, resources.configuration.fontScale)
            val text = getChildAt(1) as LinearLayout
            text.orientation = if (compact) HORIZONTAL else VERTICAL
            text.gravity = Gravity.CENTER_VERTICAL
            val pad = if (compact) 0 else gap
            setPaddingRelative(gap, pad, gap, 0)
            (image.layoutParams as LinearLayout.LayoutParams).apply {
                height = if (compact) px(40) else px(56)
                bottomMargin = pad
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }.apply {
        gravity = Gravity.CENTER_VERTICAL
        background = raisedPane(context, if (modern) 21f else 8f)
        addView(image, LinearLayout.LayoutParams(px(64), px(56)))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(status, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            addView(object : LinearLayout(context) {
                private val actions = listOf(
                    action(R.string.video_seek_snapshot_open) { open(false) },
                    action(R.string.share) { open(true) }
                )
                private val rowWidth = actions.sumOf {
                    maxOf(it.minWidth, it.paint.measureText(it.text.toString()).toInt() + 2 * gap + 1)
                }
                init {
                    actions.forEach { addView(it, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)) }
                }

                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    orientation = if (MeasureSpec.getSize(widthMeasureSpec) < rowWidth) VERTICAL else HORIZONTAL
                    super.onMeasure(widthMeasureSpec, heightMeasureSpec)
                }
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
    }

    private var paused = false
    val showing get() = saved != null
    private val dismiss = Runnable { clear(); afterTimeout() }
    private val position = ViewTreeObserver.OnPreDrawListener {
        if (button.visibility != View.GONE) placeButton()
        if (showing) {
            val top = if (frameBar.isVisible) frameBar.bottom else binding.toolbar.bottom
            val centre = binding.centerControls
            preview.y = top + ((centre.y - top - preview.height) / 2f).coerceIn(0f, gap.toFloat())
            // In an even shorter split window keep Play reachable beside the confirmation.
            val side = binding.controls.width - binding.controls.paddingRight - gap - preview.width
            preview.x = if (preview.y + preview.height > centre.y &&
                side > centre.x + binding.playPause.right + gap) side.toFloat() else preview.left.toFloat()
        }
        true
    }

    init {
        for (view in listOf(button, preview)) {
            view.isVisible = false
            binding.controls.addView(view, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { leftMargin = gap; rightMargin = gap })
        }
        binding.controls.viewTreeObserver.addOnPreDrawListener(position)
    }

    /** Use actual bounds after docking, insets, font changes and split-window resizing. */
    private fun placeButton() {
        val top = if (frameBar.isVisible) frameBar.bottom else binding.toolbar.bottom
        val spare = minOf(binding.centerControls.y, binding.bottomBar.y) - top - button.height
        button.y = top + (spare / 2f).coerceIn(0f, gap.toFloat())
        val free = spare >= gap && !binding.resumePill.isVisible &&
            !binding.notice.isVisible && !binding.errorPanel.isVisible && !binding.endPanel.isVisible &&
            (!zoom.isVisible || button.right + gap <= zoom.x || button.y >= zoom.y + zoom.height + gap)
        button.visibility = if (free) View.VISIBLE else View.INVISIBLE
    }

    fun update(paused: Boolean) {
        this.paused = paused
        if (!paused || showing) button.visibility = View.GONE
        else if (button.visibility == View.GONE) button.visibility = View.INVISIBLE
    }

    fun show(frame: SavedFrame, thumbnail: Bitmap) {
        saved = frame
        image.setImageBitmap(thumbnail)
        preview.bringToFront()
        preview.isVisible = true
        status.setText(R.string.video_seek_snapshot_saved)
        update(paused)
        val manager = context.getSystemService<AccessibilityManager>()
        val timeout = if (manager?.isTouchExplorationEnabled == true) 15000 else 8000
        val duration = if (Build.VERSION.SDK_INT >= 29 && manager != null) {
            manager.getRecommendedTimeoutMillis(timeout, AccessibilityManager.FLAG_CONTENT_CONTROLS or
                AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_ICONS)
        } else timeout
        preview.removeCallbacks(dismiss)
        preview.postDelayed(dismiss, maxOf(timeout, duration).toLong())
    }

    private fun open(share: Boolean) {
        val frame = saved ?: return
        clear()
        launch(if (share) shareIntent(frame.uri) else viewIntent(context, frame))
    }

    fun clear() {
        preview.removeCallbacks(dismiss)
        saved = null
        preview.isVisible = false
        image.setImageDrawable(null)
        status.text = null
        update(paused)
    }

    fun release() {
        clear()
        binding.controls.viewTreeObserver.removeOnPreDrawListener(position)
    }

    companion object {
        internal fun viewIntent(context: Context, frame: SavedFrame) =
            Intent(context, ImageViewerActivity::class.java).setAction(Intent.ACTION_VIEW)
                .setDataAndType(frame.uri, "image/jpeg").apply {
                    if (frame.file != null) ImageViewerActivity.putExtras(this, listOf(frame.file), 0)
                    else addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }

        internal fun shareIntent(uri: Uri): Intent = Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(null, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }, null)
    }
}
