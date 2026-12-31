/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.filelist

import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.RadioButton
import android.widget.TextView
import androidx.appcompat.app.AppCompatDialogFragment
import androidx.core.graphics.ColorUtils
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.BatchRenameDialogBinding
import me.zhanghai.android.files.databinding.BatchRenameRowBinding
import me.zhanghai.android.files.databinding.BatchRenameSheetBinding
import me.zhanghai.android.files.editor.image.ImageFileUnits
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filejob.RenameBatch
import me.zhanghai.android.files.filejob.RenameBatch.Plan
import me.zhanghai.android.files.filejob.RenameBatch.Row
import me.zhanghai.android.files.filelist.BatchRename.Mode
import me.zhanghai.android.files.filelist.BatchRename.Problem
import me.zhanghai.android.files.filelist.BatchRename.Rule
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.util.ParcelableArgs
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.asFileName
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.hideSoftInput
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.util.show
import me.zhanghai.android.files.vault.VaultProvider

class BatchRenameDialogFragment : AppCompatDialogFragment() {
    private val args by args<Args>()
    private var mode = Mode.NUMBER
    private var front = false
    private val inputs = Array(Mode.entries.size) { arrayOf("", "") }
    private lateinit var fields: BatchRenameDialogBinding
    private var computation: Job? = null

    override fun onStart() {
        super.onStart()
        if (args.files.isEmpty()) dismiss()
    }

    override fun onDestroyView() {
        computation?.cancel()
        super.onDestroyView()
    }

    private fun remember() {
        inputs[mode.ordinal] = arrayOf(fields.patternEdit.text.toString(), fields.otherEdit.text.toString())
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        remember()
        outState.putInt("mode", mode.ordinal)
        outState.putBoolean("front", front)
        outState.putString("start", fields.startValue.text.toString())
        outState.putString("digits", fields.digitsValue.text.toString())
        outState.putBoolean("case", fields.matchCase.isChecked)
        inputs.forEachIndexed { index, pair -> outState.putStringArray("input$index", pair) }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = BottomSheetDialog(requireContext())
        val inflater = LayoutInflater.from(dialog.context)
        val sheet = BatchRenameSheetBinding.inflate(inflater)
        with(sheet.renameAccept) {
            // Resolve fill and label together in this dialog's theme, even after a night-mode change.
            val active = context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)
            val inactive = context.getColorByAttr(com.google.android.material.R.attr.colorSurfaceContainerHigh)
            fun stateColors(on: Int, off: Int) = ColorStateList(
                arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()), intArrayOf(off, on)
            )
            fun readable(fill: Int, preferred: Int): Int = when {
                ColorUtils.calculateContrast(preferred, fill) >= 4.5 -> preferred
                ColorUtils.calculateContrast(Color.WHITE, fill) >= 4.5 -> Color.WHITE
                else -> Color.BLACK
            }
            backgroundTintList = stateColors(active, inactive)
            setTextColor(stateColors(
                readable(active, context.getColorByAttr(com.google.android.material.R.attr.colorOnPrimary)),
                readable(inactive, context.getColorByAttr(com.google.android.material.R.attr.colorOnSurfaceVariant))
            ))
        }
        val layout = object : LinearLayoutManager(dialog.context) {
            // The IME looks for the next editor when opening an input connection.
            // RecyclerView can then scroll a preview row into view and recycle the form.
            override fun requestChildRectangleOnScreen(
                parent: RecyclerView, child: View, rect: Rect, immediate: Boolean, focusedChildVisible: Boolean
            ): Boolean {
                val editor = parent.findFocus() as? EditText
                    ?: return super.requestChildRectangleOnScreen(parent, child, rect, immediate, focusedChildVisible)
                if (!child.hasFocus() || child !is ViewGroup) return false
                val bounds = Rect(0, 0, editor.width, editor.height)
                child.offsetDescendantRectToMyCoords(editor, bounds)
                return super.requestChildRectangleOnScreen(parent, child, bounds, true, focusedChildVisible)
            }
        }
        sheet.renameList.layoutManager = layout
        fields = BatchRenameDialogBinding.inflate(inflater, sheet.renameList, false)
        val f = fields
        for (field in listOf(f.patternLayout, f.otherLayout)) {
            field.defaultHintTextColor = f.renameHint.textColors
        }
        val adapter = Preview(f.root)
        sheet.renameList.itemAnimator = null
        sheet.renameList.adapter = adapter
        sheet.renameCancel.setOnClickListener { dismiss() }
        dialog.setContentView(sheet.root)
        dialog.behavior.apply {
            skipCollapsed = true
            state = BottomSheetBehavior.STATE_EXPANDED
        }
        val selected = args.files.associateBy { it.path }
        val paths = selected.keys.toList()
        val local = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && paths.all { it.isLinuxPath }
        val limited = !local && paths.none { it.isArchivePath || VaultProvider.isVault(it) || it.fileSystem.isReadOnly }
        val files = if (local) paths else ImageFileUnits.withoutCompanions(paths) {
            selected.getValue(it).attributesNoFollowLinks.isRegularFile
        }
        val names = files.map { it.name to selected.getValue(it).attributesNoFollowLinks.isDirectory }
        val legacyNames = if (limited) (requireParentFragment() as Listener).fileNames() else emptyList()
        val cards = listOf(f.modeNumber, f.modeExtension, f.modeAdd, f.modeReplace)
        val titles = cards.map { it.text.toString() }
        f.renameTitle.text = getString(R.string.batch_rename_title_format, files.size)
        f.choices.isVisible = local
        mode = Mode.entries[savedInstanceState?.getInt("mode") ?: 0]
        front = savedInstanceState?.getBoolean("front") ?: false
        val default = getString(R.string.batch_rename_default_pattern)
        inputs[0][0] = if (limited) default else default.removeSuffix(BatchRename.NUMBER_PLACEHOLDER)
        for (i in inputs.indices) savedInstanceState?.getStringArray("input$i")?.let { inputs[i] = it }
        f.startValue.setText(savedInstanceState?.getString("start") ?: "1")
        f.digitsValue.setText(savedInstanceState?.getString("digits") ?: maxOf(2, files.size.toString().length).toString())
        f.matchCase.isChecked = savedInstanceState?.getBoolean("case") ?: false
        var selection: RenameBatch.Selection? = null
        var preview: Plan? = null
        var changingMode = false

        // Keep the list's viewport stable while the keyboard is up. Toggling GONE on
        // each keystroke can scroll the focused header out of the RecyclerView.
        fun hideIssues() {
            sheet.renameIssues.visibility = if (f.root.findFocus() is EditText) View.INVISIBLE else View.GONE
        }
        fun revealEditor() {
            val editor = f.root.findFocus() as? EditText ?: return
            editor.post {
                if (editor.hasFocus()) {
                    editor.requestRectangleOnScreen(Rect(0, 0, editor.width, editor.height), true)
                }
            }
        }
        sheet.root.viewTreeObserver.addOnGlobalFocusChangeListener { _, _ ->
            if (!sheet.renameIssues.isVisible) hideIssues()
            revealEditor()
        }
        sheet.renameList.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top < oldBottom - oldTop) revealEditor()
        }

        fun show(plan: Plan) {
            preview = plan
            adapter.display(plan.rows)
            val problems = plan.rows.count { it.problem != null }
            if (problems > 0) sheet.renameIssues.isVisible = true else hideIssues()
            sheet.renameIssues.text = getString(R.string.batch_issues, problems)
            sheet.renameIssues.setOnClickListener {
                if (preview !== plan || problems == 0) return@setOnClickListener
                dialog.currentFocus?.let { it.hideSoftInput(); it.clearFocus() }
                sheet.renameList.stopScroll()
                // Let the new rows and the changed footer take their space before scrolling.
                sheet.renameList.post {
                    if (preview === plan) layout.scrollToPositionWithOffset(
                        1 + plan.rows.indexOfFirst { it.problem != null }, 0
                    )
                }
            }
            sheet.renameAccept.text = getString(R.string.batch_confirm, plan.count)
            sheet.renameAccept.isEnabled = plan.ready
            f.renameTitle.text = getString(R.string.batch_rename_title_format, plan.rows.count { !it.companion })
        }

        fun unavailable() {
            sheet.renameAccept.isEnabled = false
            sheet.renameIssues.isVisible = true
            sheet.renameIssues.setOnClickListener(null)
            sheet.renameIssues.text = getString(R.string.batch_unsupported)
        }

        fun update() {
            if (changingMode) return
            computation?.cancel()
            preview = null
            hideIssues()
            sheet.renameAccept.isEnabled = false
            val rule = Rule(mode, f.patternEdit.text.toString(), f.otherEdit.text.toString(),
                f.startValue.text.toString().toIntOrNull() ?: -1, f.digitsValue.text.toString().toIntOrNull() ?: 0,
                front, f.matchCase.isChecked)
            val example = rule.suggest("A.txt", false, 0).name
            for ((i, card) in cards.withIndex()) {
                card.isSelected = mode.ordinal == i
                val sample = when {
                    !card.isSelected -> EXAMPLES[i]
                    mode == Mode.NUMBER -> {
                        val number = rule.start.coerceAtLeast(0).toString().padStart(rule.digits.coerceIn(1, 6), '0')
                        if (front) "A → ${number}A" else "A → A$number"
                    }
                    mode == Mode.EXTENSION && example.length <= 8 && example != "A.txt" -> "A.txt → $example"
                    mode == Mode.REPLACE && rule.text.isNotEmpty() && rule.text.length + rule.other.length <= 10 ->
                        "${rule.text}A → ${rule.other}A"
                    mode == Mode.ADD && example.length in 6..12 -> "A → " + example.removeSuffix(".txt")
                    else -> EXAMPLES[i]
                }
                card.text = SpannableString("$sample\n${titles[i]}").apply {
                    setSpan(RelativeSizeSpan(1.12f), 0, sample.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            f.frontButton.isSelected = front
            f.backButton.isSelected = !front
            f.frontButton.isEnabled = BatchRename.NUMBER_PLACEHOLDER !in rule.text
            f.backButton.isEnabled = f.frontButton.isEnabled
            if (limited) {
                val changes = names.map { it.first }.zip(BatchRename.newNames(names, rule.text))
                val errors = BatchRename.problems(changes, legacyNames, fat = true, chains = false)
                val rows = files.mapIndexed { i, file ->
                    Row(file, changes[i].second, if (rule.text.isBlank()) Problem.EMPTY else errors[i])
                }
                show(Plan(rows, emptyList(), files))
                return
            }
            if (!local) return unavailable()
            computation = lifecycleScope.launch {
                try {
                    val snapshot = selection ?: runInterruptible(Dispatchers.IO) { RenameBatch.read(files) }
                    selection = snapshot
                    show(runInterruptible(Dispatchers.IO) { snapshot.preview(rule) })
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Interruptible directory reads can report cancellation as an I/O failure.
                    ensureActive()
                    unavailable()
                }
            }
        }

        fun choose(next: Mode) {
            changingMode = true
            mode = next
            f.numberOptions.isVisible = local && next == Mode.NUMBER
            f.otherLayout.isVisible = next == Mode.REPLACE || next == Mode.ADD
            f.matchCase.isVisible = next == Mode.REPLACE
            f.renameHint.isVisible = limited || next == Mode.EXTENSION
            f.renameHint.setText(if (limited) R.string.batch_limited else R.string.batch_content)
            f.patternLayout.hint = getString(when (next) {
                Mode.NUMBER -> if (limited) R.string.batch_rename_pattern_hint else R.string.file_job_conflict_name_hint
                Mode.ADD -> R.string.batch_before
                Mode.EXTENSION -> R.string.batch_extension
                Mode.REPLACE -> R.string.text_editor_find_hint
            })
            f.otherLayout.hint = getString(if (next == Mode.ADD) R.string.batch_after else R.string.text_editor_replace_hint)
            f.patternEdit.setText(inputs[next.ordinal][0])
            f.patternEdit.selectAll()
            f.otherEdit.setText(inputs[next.ordinal][1])
            changingMode = false
            update()
            revealEditor()
        }
        cards.forEachIndexed { i, card ->
            card.radio()
            card.setOnClickListener { remember(); choose(Mode.entries[i]) }
        }
        f.frontButton.radio()
        f.backButton.radio()
        f.frontButton.setOnClickListener { front = true; update() }
        f.backButton.setOnClickListener { front = false; update() }
        fun counter(label: Int, field: EditText, minus: View, plus: View, min: Int, max: Int) {
            minus.contentDescription = getString(R.string.image_editor_decrease, getString(label))
            plus.contentDescription = getString(R.string.image_editor_increase, getString(label))
            minus.setOnClickListener { field.setText(((field.text.toString().toIntOrNull() ?: min) - 1).coerceIn(min, max).toString()) }
            plus.setOnClickListener { field.setText(((field.text.toString().toLongOrNull() ?: 0L) + 1).coerceIn(min.toLong(), max.toLong()).toString()) }
        }
        counter(R.string.batch_start, f.startValue, f.startMinus, f.startPlus, 0, Int.MAX_VALUE)
        counter(R.string.batch_digits, f.digitsValue, f.digitsMinus, f.digitsPlus, 1, 255)
        for (edit in listOf(f.patternEdit, f.otherEdit, f.startValue, f.digitsValue)) {
            edit.doAfterTextChanged { update() }
            // An empty field passes Home and End on. The list would jump and take the field you type in with it.
            edit.setOnKeyListener { _, key, _ ->
                edit.text.isNullOrEmpty() && (key == KeyEvent.KEYCODE_MOVE_HOME || key == KeyEvent.KEYCODE_MOVE_END)
            }
        }
        f.matchCase.setOnCheckedChangeListener { _, _ -> update() }
        sheet.renameAccept.setOnClickListener {
            val plan = preview?.takeIf { it.ready } ?: return@setOnClickListener
            preview = null
            sheet.renameAccept.isEnabled = false
            if (limited) {
                (requireParentFragment() as Listener).renameFiles(plan.rows.map { selected.getValue(it.source) to it.name })
            } else {
                val undo = ViewModelProvider(requireParentFragment())[RenameUndo::class.java]
                FileJobService.renameBatch(plan, requireContext(), undo::offer)
            }
            dismiss()
        }
        if (files.isNotEmpty()) choose(mode)
        return dialog
    }

    private fun View.radio() {
        ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = RadioButton::class.java.name
                info.isCheckable = true
                info.isChecked = host.isSelected
                info.isSelected = false
            }
        })
    }

    companion object {
        private val EXAMPLES = listOf("A → A01", "A.txt → A.md", "A → A+", "A → B")

        fun show(files: FileItemSet, fragment: Fragment) {
            BatchRenameDialogFragment().putArgs(Args(files)).show(fragment)
        }
    }

    @Parcelize
    class Args(val files: FileItemSet) : ParcelableArgs

    interface Listener {
        fun renameFiles(renames: List<Pair<FileItem, String>>)
        fun fileNames(): List<String>
    }
}

/** A single scroll surface including the form. Recycling the rows keeps a large selection cheap. */
private class Preview(private val header: View) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    private var rows = emptyList<Row>()
    override fun getItemCount() = rows.size + 1
    override fun getItemViewType(position: Int) = if (position == 0) 0 else 1

    fun display(next: List<Row>) {
        val previous = rows.size
        rows = next
        if (previous != rows.size) {
            notifyItemRangeRemoved(1, previous)
            notifyItemRangeInserted(1, rows.size)
        } else notifyItemRangeChanged(1, rows.size)
    }

    private class Holder(val row: BatchRenameRowBinding) : RecyclerView.ViewHolder(row.root)

    override fun onCreateViewHolder(parent: ViewGroup, type: Int): RecyclerView.ViewHolder =
        if (type == 0) object : RecyclerView.ViewHolder(header) {}
        else Holder(BatchRenameRowBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        if (holder !is Holder) return
        val row = rows[position - 1]
        val context = holder.itemView.context
        val error = context.getColorByAttr(androidx.appcompat.R.attr.colorError)
        val accent = context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)
        val old = row.old
        val new = row.name
        val prefix = old.commonPrefixWith(new).length
        val suffix = old.drop(prefix).commonSuffixWith(new.drop(prefix)).length
        // A prefix and suffix can be added together. The original stem between them
        // stays unchanged and may be shortened on a narrow phone.
        val stem = old.asFileName().baseName.ifEmpty { old }
        val embedded = new.indexOf(stem).takeIf { prefix == 0 && it > 0 && it + stem.length <= new.length - suffix }
        fun same(name: String, start: Int) = listOf(
            if (embedded == null) 0 until prefix else start until start + stem.length,
            name.length - suffix until name.length
        )
        with(holder.row) {
            val problemColor = error.takeIf { row.problem != null }
            oldName.show(old, "", same(old, 0), accent, problemColor)
            val arrow = if (root.layoutDirection == View.LAYOUT_DIRECTION_RTL) "← " else "→ "
            newName.show(new, arrow, same(new, embedded ?: 0), accent, problemColor)
            newName.isVisible = row.changed || row.problem != null
            problem.isVisible = row.problem != null || !row.changed
            problem.setTextColor(if (row.problem == null) oldName.currentTextColor else error)
            problem.setText(when (row.problem) {
                Problem.EMPTY -> R.string.file_name_error_empty
                Problem.INVALID -> R.string.file_name_error_invalid
                Problem.LONG -> R.string.batch_long
                Problem.EXISTS -> R.string.file_name_error_already_exists
                Problem.DUPLICATE -> R.string.batch_duplicate
                Problem.AMBIGUOUS -> R.string.batch_ambiguous
                Problem.MIXED_FOLDERS -> R.string.batch_same_folder
                Problem.MIXED_STORAGE -> R.string.batch_same_storage
                null -> R.string.batch_unchanged
            })
        }
    }
}
