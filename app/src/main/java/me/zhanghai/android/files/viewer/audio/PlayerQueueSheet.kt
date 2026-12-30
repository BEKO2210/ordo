/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import android.annotation.SuppressLint
import android.content.Context
import android.content.DialogInterface
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.isVisible
import androidx.core.widget.TextViewCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.MusicQueueRowBinding
import me.zhanghai.android.files.player.AudioPlaybackService
import me.zhanghai.android.files.player.AudioPlayerCommands
import me.zhanghai.android.files.player.shownTitle
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.ui.glideSheetHeight
import me.zhanghai.android.files.util.dpToDimensionPixelSize

/**
 * The play queue as a sheet over the player: the playing song is tinted and marked with the bars, a tap plays a
 * song, its handle drags it to another place, and a swipe sideways takes it out. TalkBack gets "move up", "move down"
 * and "remove" as actions of every row. Every change goes straight to the media session. In the music player "Clear
 * queue" takes everything out, the playing song too, and offers "Undo" until the sheet closes; then the player closes.
 */
class PlayerQueueSheet : BottomSheetDialogFragment() {
    private val player: Player?
        get() = (activity as? AudioPlayerActivity)?.queuePlayer()
            ?: (activity as? me.zhanghai.android.files.viewer.video.VideoPlayerActivity)?.queuePlayer()

    private val adapter = QueueAdapter()
    private var songsLoadJob: Job? = null
    private lateinit var touchHelper: ItemTouchHelper

    private val listener = object : Player.Listener {
        @SuppressLint("NotifyDataSetChanged")
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_IS_PLAYING_CHANGED) && !dragging) {
                adapter.notifyDataSetChanged()
            }
        }
    }
    private var dragging = false
    // Queue items carry only their file; titles and artists come from the music library, read once per sheet.
    private var songs: Map<String, MusicSong> = emptyMap()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        list = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context)
            adapter = this@PlayerQueueSheet.adapter
            clipToPadding = false
            val vertical = resources.getDimensionPixelSize(R.dimen.phi_21)
            setPadding(0, 0, 0, vertical)
            touchHelper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
                ItemTouchHelper.UP or ItemTouchHelper.DOWN, ItemTouchHelper.START or ItemTouchHelper.END
            ) {
                override fun isLongPressDragEnabled() = false

                override fun onMove(
                    recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder
                ): Boolean {
                    val from = viewHolder.bindingAdapterPosition
                    val to = target.bindingAdapterPosition
                    if (from < 0 || to < 0) return false
                    player?.moveMediaItem(from, to) ?: return false
                    this@PlayerQueueSheet.adapter.notifyItemMoved(from, to)
                    return true
                }

                override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                    val position = viewHolder.bindingAdapterPosition
                    val player = player
                    // The playing song stays; it is stopped with the player's own controls.
                    if (player == null || position < 0 || position == player.currentMediaItemIndex) {
                        this@PlayerQueueSheet.adapter.notifyItemChanged(position)
                        return
                    }
                    player.removeMediaItem(position)
                    this@PlayerQueueSheet.adapter.notifyItemRemoved(position)
                }

                override fun onSelectedChanged(viewHolder: RecyclerView.ViewHolder?, actionState: Int) {
                    super.onSelectedChanged(viewHolder, actionState)
                    dragging = actionState == ItemTouchHelper.ACTION_STATE_DRAG
                    val lift = if (dragging) LIFT_DP * resources.displayMetrics.density else 0f
                    viewHolder?.itemView?.animate()?.translationZ(lift)
                }

                @SuppressLint("NotifyDataSetChanged")
                override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
                    super.clearView(recyclerView, viewHolder)
                    viewHolder.itemView.animate().translationZ(0f)
                    postQueueRefresh(recyclerView) {
                        this@PlayerQueueSheet.adapter.notifyDataSetChanged()
                    }
                }
            })
            touchHelper.attachToRecyclerView(this)
        }
        // The sheet's grip on top, so it reads as something to pull.
        return android.widget.LinearLayout(context).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            addView(com.google.android.material.bottomsheet.BottomSheetDragHandleView(context))
            if (Settings.isNewDesign) QueueLook.dress(this)
            if (activity is AudioPlayerActivity) {
                addView(clearRow(context), ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            addView(list, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }

    private class Cleared(val items: List<MediaItem>, val index: Int, val positionMs: Long, val isPlaying: Boolean)

    // What "Undo" puts back; not kept over a rotation: the empty player closes then.
    private var cleared: Cleared? = null

    private fun clearRow(context: Context): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        val side = resources.getDimensionPixelSize(R.dimen.phi_21)
        setPaddingRelative(side, 0, resources.getDimensionPixelSize(R.dimen.phi_8), 0)
        val state = TextView(context).apply {
            id = R.id.queueState
            TextViewCompat.setTextAppearance(this, com.google.android.material.R.style.TextAppearance_MaterialComponents_Body1)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            isVisible = false
        }
        val button = MaterialButton(context, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
            id = R.id.queueClear
            isAllCaps = false
            minHeight = context.dpToDimensionPixelSize(48)
            setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface))
            setText(R.string.music_queue_clear)
        }
        button.setOnClickListener {
            if (cleared == null) clearQueue(state, button) else putQueueBack(state, button)
        }
        // Below each other: beside the button a large "Warteschlange" broke in the middle of the word.
        addView(state)
        addView(button, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { gravity = Gravity.END })
    }

    private fun clearQueue(state: TextView, button: MaterialButton) {
        val player = player as? MediaController ?: return
        if (player.mediaItemCount == 0) return
        cleared = Cleared(
            (0 until player.mediaItemCount).map(player::getMediaItemAt),
            player.currentMediaItemIndex, player.currentPosition, player.playWhenReady
        )
        // The music fades out first: "Undo" before its end would put songs into a queue about to be emptied.
        button.isEnabled = false
        player.sendCustomCommand(AudioPlayerCommands.CLOSE, bundleOf(AudioPlayerCommands.EXTRA_CLEAR_QUEUE to true))
            .addListener({
                state.isVisible = true
                state.setText(R.string.music_queue_cleared)
                button.setText(R.string.trash_undo_action)
                button.isEnabled = true
            }, ContextCompat.getMainExecutor(button.context))
    }

    private fun putQueueBack(state: TextView, button: MaterialButton) {
        val before = cleared ?: return
        val player = player ?: return
        cleared = null
        player.setMediaItems(
            before.items.map { AudioPlaybackService.mediaItem(it.mediaId, it.mediaMetadata.displayTitle?.toString()) },
            // At least 1 ms: from 0 an audiobook would go to its stored place instead.
            before.index, before.positionMs.coerceAtLeast(1L)
        )
        player.prepare()
        if (before.isPlaying) player.play()
        state.isVisible = false
        button.setText(R.string.music_queue_clear)
    }

    override fun onDismiss(dialog: DialogInterface) {
        super.onDismiss(dialog)
        // Nothing left to play: back to the list below, as after the last song was deleted.
        if (cleared != null) activity?.finish()
    }

    private var list: RecyclerView? = null

    @SuppressLint("NotifyDataSetChanged")
    override fun onStart() {
        super.onStart()
        dialog?.glideSheetHeight()
        if (Settings.isNewDesign) {
            dialog?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
                ?.let { KlangLook(requireContext()).roundTop(it) }
        }
        // Open in full as the cast sheet (#119): a long queue opened at half height and needed a swipe up.
        (dialog as? com.google.android.material.bottomsheet.BottomSheetDialog)?.behavior?.apply {
            skipCollapsed = true
            state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
        }
        if (songs.isEmpty() && activity is AudioPlayerActivity) {
            songsLoadJob?.cancel()
            val context = requireContext().applicationContext
            songsLoadJob = viewLifecycleOwner.lifecycleScope.launch {
                songs = withContext(Dispatchers.IO) {
                    try {
                        queryMusic(context).associateBy { it.path }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        e.printStackTrace()
                        emptyMap()
                    }
                }
                adapter.notifyDataSetChanged()
            }
        }
        attachPlayer()
    }

    /**
     * Follows the activity's controller. Back from the background or after a rotation this sheet starts before the
     * controller has connected; the activity calls this again once it has.
     */
    @SuppressLint("NotifyDataSetChanged")
    fun attachPlayer() {
        val player = player ?: return
        player.addListener(listener)
        adapter.notifyDataSetChanged()
        list?.scrollToPosition(player.currentMediaItemIndex)
    }

    override fun onStop() {
        songsLoadJob?.cancel()
        songsLoadJob = null
        player?.removeListener(listener)
        super.onStop()
    }

    private inner class QueueAdapter : RecyclerView.Adapter<QueueAdapter.Holder>() {
        inner class Holder(val binding: MusicQueueRowBinding) : RecyclerView.ViewHolder(binding.root)

        override fun getItemCount() = player?.mediaItemCount ?: 0

        @SuppressLint("ClickableViewAccessibility")
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val holder = Holder(MusicQueueRowBinding.inflate(LayoutInflater.from(parent.context), parent, false))
            if (Settings.isNewDesign) QueueLook.dressRow(holder.binding)
            holder.binding.handle.setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) touchHelper.startDrag(holder)
                false
            }
            holder.binding.root.setOnClickListener {
                val position = holder.bindingAdapterPosition
                player?.takeIf { position >= 0 }?.let {
                    it.seekToDefaultPosition(position)
                    it.play()
                }
            }
            ViewCompat.setAccessibilityDelegate(holder.binding.root, object : AccessibilityDelegateCompat() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    val position = holder.bindingAdapterPosition
                    if (position > 0) info.addAction(action(R.id.queue_move_up, R.string.music_queue_move_up))
                    if (position in 0 until itemCount - 1) {
                        info.addAction(action(R.id.queue_move_down, R.string.music_queue_move_down))
                    }
                    if (position != player?.currentMediaItemIndex) {
                        info.addAction(action(R.id.queue_remove, R.string.music_queue_remove))
                    }
                }

                override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                    val position = holder.bindingAdapterPosition
                    val player = player ?: return false
                    val count = player.mediaItemCount
                    if (position !in 0 until count) return false
                    // The offered actions were set for an earlier queue that may have moved on since: a move to -1
                    // throws in Media3, and the playing song stays, as with a swipe.
                    when (action) {
                        R.id.queue_move_up ->
                            if (position > 0) player.moveMediaItem(position, position - 1) else return false
                        R.id.queue_move_down ->
                            if (position < count - 1) player.moveMediaItem(position, position + 1) else return false
                        R.id.queue_remove -> {
                            if (position == player.currentMediaItemIndex) return false
                            player.removeMediaItem(position)
                        }
                        else -> return super.performAccessibilityAction(host, action, args)
                    }
                    return true
                }
            })
            return holder
        }

        private fun action(id: Int, label: Int) =
            AccessibilityNodeInfoCompat.AccessibilityActionCompat(id, getString(label))

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val player = player ?: return
            val item = player.getMediaItemAt(position)
            val playing = position == player.currentMediaItemIndex
            val song = runCatching { java.net.URI.create(item.mediaId).path }.getOrNull()?.let { songs[it] }
            holder.binding.title.text = song?.title ?: title(item)
            val artist = song?.artist ?: item.mediaMetadata.artist
            holder.binding.subtitle.text = if (Settings.isNewDesign && song != null && !artist.isNullOrBlank()) {
                getString(R.string.audio_player_artist_album_format, artist, formatSongTime(song.durationMs))
            } else artist ?: ""
            holder.binding.subtitle.isVisible = !artist.isNullOrBlank()
            if (Settings.isNewDesign) QueueLook.showCover(holder.binding, song, holder.binding.title.text)
            holder.binding.bars.isVisible = playing
            holder.binding.bars.color = (activity as? AudioPlayerActivity)?.accent?.takeIf { Settings.isNewDesign }
                ?.let { readable(it, androidx.core.content.ContextCompat.getColor(holder.itemView.context, R.color.music_backdrop)) }
                ?: MaterialColors.getColor(holder.itemView, androidx.appcompat.R.attr.colorPrimary)
            holder.binding.bars.setPlaying(playing && player.isPlaying && (!Settings.isNewDesign || Motion.full))
            if (Settings.isNewDesign) {
                QueueLook.markPlaying(holder.binding, holder.binding.bars.color.takeIf { playing })
            } else holder.binding.root.background = if (playing) {
                androidx.core.content.ContextCompat.getDrawable(holder.itemView.context, R.drawable.music_queue_current)
            } else {
                android.util.TypedValue().let { value ->
                    holder.itemView.context.theme.resolveAttribute(android.R.attr.selectableItemBackground, value, true)
                    androidx.core.content.ContextCompat.getDrawable(holder.itemView.context, value.resourceId)
                }
            }
            holder.binding.root.isSelected = playing
        }
    }

    private fun title(item: MediaItem): CharSequence =
        item.mediaMetadata.shownTitle
            ?: android.net.Uri.decode(item.mediaId.substringAfterLast('/')).substringBeforeLast('.')

    companion object {
        const val TAG = "PlayerQueueSheet"
        private const val LIFT_DP = 8f
    }
}

internal fun postQueueRefresh(recyclerView: RecyclerView, refresh: () -> Unit) {
    recyclerView.post(refresh)
}
