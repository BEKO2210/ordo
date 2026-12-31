/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.filejob

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.annotation.MainThread
import androidx.annotation.WorkerThread
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import java8.nio.file.Path
import java8.nio.file.attribute.FileTime
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ai.CommandRunner
import me.zhanghai.android.files.app.BackgroundActivityStarter
import me.zhanghai.android.files.app.NotificationIds
import me.zhanghai.android.files.app.backgroundActivityStartNotificationTemplate
import me.zhanghai.android.files.backup.BackupStatus
import me.zhanghai.android.files.backup.BackupStatusLiveData
import me.zhanghai.android.files.compat.stopForegroundCompat
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.editor.image.EditRecipe
import me.zhanghai.android.files.editor.image.ImageExportOptions
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.home.HomeActivity
import me.zhanghai.android.files.provider.common.PosixFileModeBit
import me.zhanghai.android.files.provider.common.PosixGroup
import me.zhanghai.android.files.provider.common.PosixUser
import me.zhanghai.android.files.provider.common.cleanUpLeftOverPartFiles
import me.zhanghai.android.files.provider.common.processStartedAt
import me.zhanghai.android.files.provider.common.putBackReplacedFiles
import me.zhanghai.android.files.trash.TrashEntry
import me.zhanghai.android.files.vault.VaultEntry
import me.zhanghai.android.files.util.ForegroundNotificationManager
import me.zhanghai.android.files.util.WakeWifiLock
import me.zhanghai.android.files.util.removeFirst
import me.zhanghai.android.files.util.showToast
import java.util.concurrent.Executors
import java.util.concurrent.Future
import me.zhanghai.android.files.compat.removeFirstCompat

class FileJobService : Service() {
    private lateinit var wakeWifiLock: WakeWifiLock

    internal lateinit var notificationManager: ForegroundNotificationManager
        private set

    private val executorService = Executors.newCachedThreadPool()

    private val mainHandler = Handler(Looper.getMainLooper())

    private val runningJobs = mutableMapOf<FileJob, Future<*>>()

    /** Jobs blocked in ask/showUserAction; the wake/Wi-Fi lock is only for work that is still moving. */
    private val waitingJobs = mutableSetOf<FileJob>()

    override fun onCreate() {
        super.onCreate()

        wakeWifiLock = WakeWifiLock(FileJobService::class.java.simpleName)
        notificationManager = ForegroundNotificationManager(this)
        instance = this
        // Restarted after its process was killed, the system still holds this service as foreground
        // with the old notification, and ignores an app's cancel() for that one.
        stopForegroundCompat(ServiceCompat.STOP_FOREGROUND_REMOVE)
        cancelStaleNotifications(this)

        // On a worker thread: a part file on a network share may take a timeout to reach. Safe next
        // to the jobs started below, as the journal never deletes what this process is writing.
        executorService.submit {
            putBackReplacedFiles()
            cleanUpLeftOverPartFiles()
        }

        while (pendingJobs.isNotEmpty()) {
            startJob(pendingJobs.removeFirstCompat())
        }
    }

    override fun onBind(intent: Intent): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    /** Read by backup and restore, so a job stopped by the time limit shows as failed, not cancelled. */
    @Volatile
    internal var isTimedOut = false
        private set

    // API 35+: dataSync may run 6 h per 24 h in the background; the service must stop within seconds or
    // the app crashes. onDestroy cancels the running jobs, the notification tells the user.
    override fun onTimeout(startId: Int, fgsType: Int) {
        isTimedOut = true
        notifyTimedOut()
        stopSelf()
    }

    @SuppressLint("MissingPermission")
    private fun notifyTimedOut() {
        val message = getString(R.string.file_job_timeout_message)
        val notification = fileJobNotificationTemplate.createBuilder(this)
            .setOngoing(false)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setContentTitle(getString(R.string.file_job_timeout_title))
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 0, Intent(this, HomeActivity::class.java), PendingIntent.FLAG_IMMUTABLE
                )
            )
            .build()
        NotificationManagerCompat.from(this).notify(NotificationIds.FILE_JOB_TIMEOUT, notification)
    }

    /** The end of a job: on screen for a moment, or as a notification when the user is elsewhere. */
    @SuppressLint("MissingPermission")
    internal fun showFinished(jobId: Int, message: String, isError: Boolean) {
        val isInForeground = BackgroundActivityStarter.isInForeground
        if (isError || isInForeground) showToast(message, Toast.LENGTH_LONG)
        if (isInForeground) return
        val notification = fileJobNotificationTemplate.createBuilder(this)
            .setOngoing(false)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentTitle(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 0, Intent(this, HomeActivity::class.java), PendingIntent.FLAG_IMMUTABLE
                )
            )
            .build()
        // Not the job's own id: the progress shown under that one is removed now.
        NotificationManagerCompat.from(this).notify(jobId.inv(), notification)
    }

    private val jobCount: Int
        get() = synchronized(runningJobs) { runningJobs.size }

    private fun startJob(job: FileJob) {
        // Synchronize on runningJobs to prevent a job from removing itself before being added.
        synchronized(runningJobs) {
            val future = executorService.submit {
                // First, so a cancel that races the start leaves finish to this runnable's finally.
                job.entered.set(true)
                // cancel(true) before the task starts never enters this runnable, so cancelJob
                // runs the listener itself. Once this claims it, only the finally below may:
                // deleting a cache file here while run() is still in the archive would break it.
                val run = job.onFinished == null || job.claimCleanup()
                try {
                    if (run) {
                        try {
                            job.runOn(this)
                        } finally {
                            PendingDeletes.finish(job)
                            if (job.onFinished != null) job.notifyFinished()
                        }
                    }
                } finally {
                    synchronized(runningJobs) {
                        runningJobs.remove(job)
                        updateWakeWifiLockLocked()
                    }
                }
            }
            runningJobs[job] = future
            updateWakeWifiLockLocked()
            mainHandler.postDelayed({ notifyRunning(job) }, NOTIFY_RUNNING_DELAY_MILLIS)
        }
    }

    /**
     * A job that waits for a slow server has nothing to show yet. Without a notification the service is not in the
     * foreground, and Android 12+ no longer lets it get there once the user has left Ordo.
     */
    private fun notifyRunning(job: FileJob) {
        synchronized(runningJobs) {
            if (instance !== this || job !in runningJobs) {
                return
            }
        }
        notificationManager.notifyIfAbsent(job.id) {
            fileJobNotificationTemplate.createBuilder(this)
                .setContentTitle(getString(R.string.notification_channel_file_job_name))
                .setProgress(0, 0, true)
                .build()
        }
    }

    private fun cancelJob(id: Int) {
        synchronized(runningJobs) {
            runningJobs.removeFirst { it.key.id == id }?.let { stopJobLocked(it.key, it.value) }
            updateWakeWifiLockLocked()
        }
        // Not left to the worker: one stuck in a read that ignores the interrupt would keep it up.
        notificationManager.cancel(id)
    }

    /** A task that never starts never reaches its finally, so the claim winner runs the listener. */
    private fun stopJobLocked(job: FileJob, future: Future<*>) {
        future.cancel(true)
        // The worker's finally finishes PendingDeletes once it has entered; finishing here too early
        // reloads the lists while deletes may still run, and the second finish is ignored.
        if (!job.entered.get()) {
            finishCancelled(job)
        }
    }

    /** While a job waits for an answer, the CPU and Wi-Fi need not stay awake for it. */
    internal fun beginWaiting(job: FileJob) {
        synchronized(runningJobs) {
            waitingJobs += job
            updateWakeWifiLockLocked()
        }
    }

    internal fun endWaiting(job: FileJob) {
        synchronized(runningJobs) {
            waitingJobs -= job
            updateWakeWifiLockLocked()
        }
    }

    override fun onDestroy() {
        super.onDestroy()

        instance = null

        synchronized(runningJobs) {
            while (runningJobs.isNotEmpty()) {
                runningJobs.removeFirst().let { stopJobLocked(it.key, it.value) }
            }
            updateWakeWifiLockLocked()
        }
        notificationManager.destroy()
    }

    // Synchronize on runningJobs to avoid the potential race condition that the lock is
    // acquired after all jobs are finished in a very short time.
    private fun updateWakeWifiLockLocked() {
        wakeWifiLock.isAcquired = runningJobs.keys.any { it !in waitingJobs }
    }

    companion object {
        private var instance: FileJobService? = null

        private val pendingJobs = mutableListOf<FileJob>()

        // Long enough that a rename shows nothing, short enough that Ordo is still on screen.
        private const val NOTIFY_RUNNING_DELAY_MILLIS = 1_000L

        /**
         * Only while no [FileJobService] runs, when every progress notification is a leftover: one
         * a job posted with notify() next to the foreground one outlives a killed process.
         */
        fun cancelStaleNotifications(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            for (leftover in manager.activeNotifications) {
                val notification = leftover.notification
                if (notification.flags and Notification.FLAG_ONGOING_EVENT != 0
                    && notification.category == NotificationCompat.CATEGORY_PROGRESS) {
                    manager.cancel(leftover.tag, leftover.id)
                }
            }
        }

        /** Tells about the copies that ended with the last process. */
        @WorkerThread
        @SuppressLint("MissingPermission")
        fun notifyInterrupted(context: Context) {
            if (runningJobs.takeInterruptedDeletion(processStartedAt)) {
                val message = context.getString(R.string.analysis_interrupted_deletion)
                val notice = backgroundActivityStartNotificationTemplate.createBuilder(context)
                    .setOngoing(false)
                    .setAutoCancel(true)
                    .setContentTitle(context.getString(R.string.analysis_title))
                    .setContentText(message)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                    .build()
                NotificationManagerCompat.from(context)
                    .notify("analysis-delete", NotificationIds.FILE_JOB_INTERRUPTED, notice)
            }
            for (target in runningJobs.takeInterrupted(processStartedAt)) {
                val title = context.getString(
                    R.string.file_job_interrupted_title_format, target.fileName?.toString() ?: target.toString()
                )
                notify(context, target, target, title, context.getString(R.string.file_job_interrupted_message))
            }
        }

        /** Two files, and nobody but their owner can tell which one to keep: [target] and [backup], an older one of it. */
        fun notifyOlderVersion(context: Context, target: Path, backup: Path) = notify(
            context, target, target.parent, context.getString(R.string.file_job_older_version_title_format, target.fileName),
            context.getString(R.string.file_job_older_version_message_format, backup.fileName)
        )

        internal fun notifyRenameRecovery(context: Context, file: Path, message: String) =
            notify(context, file, file.parent, context.getString(R.string.rename), message)

        @SuppressLint("MissingPermission")
        private fun notify(context: Context, about: Path, folder: Path, title: String, message: String) {
            val notification = backgroundActivityStartNotificationTemplate.createBuilder(context)
                .setOngoing(false)
                .setContentTitle(title)
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setContentIntent(
                    PendingIntent.getActivity(
                        context, about.hashCode(), FileListActivity.createLaunchIntent(folder),
                        PendingIntent.FLAG_IMMUTABLE
                    )
                )
                .build()
            NotificationManagerCompat.from(context)
                .notify(about.toString(), NotificationIds.FILE_JOB_INTERRUPTED, notification)
        }

        val runningJobCount: Int
            @MainThread
            get() = instance?.jobCount ?: 0

        @MainThread
        private fun startJob(job: FileJob, context: Context) {
            val instance = instance
            if (instance != null) {
                instance.startJob(job)
            } else {
                pendingJobs.add(job)
                context.startService(Intent(context, FileJobService::class.java))
            }
        }

        fun archive(
            sources: List<Path>,
            archiveFile: Path,
            format: Int,
            filter: Int,
            password: String?,
            context: Context
        ) {
            startJob(ArchiveFileJob(sources, archiveFile, format, filter, password), context)
        }

        fun copy(
            sources: List<Path>,
            targetDirectory: Path,
            context: Context,
            finished: (() -> Unit)? = null
        ) {
            val job = CopyFileJob(sources, targetDirectory)
            job.onFinished = finished
            startJob(job, context)
        }

        fun create(path: Path, createDirectory: Boolean, context: Context) {
            startJob(CreateFileJob(path, createDirectory), context)
        }

        fun writeLink(link: Path, target: Path, replace: Boolean, context: Context) {
            startJob(WriteLinkJob(link, target, replace), context)
        }

        fun delete(
            paths: List<Path>, context: Context, permanently: Boolean = false,
            finished: ((CommandRunner.Journal) -> Unit)? = null
        ) {
            val job = DeleteFileJob(paths, permanently)
            if (finished != null) job.onFinished = {
                val journal = job.trashJournal()
                Handler(Looper.getMainLooper()).post { finished(journal) }
            }
            startJob(job, context)
            PendingDeletes.start(job, paths)
        }

        @MainThread
        internal fun runDuplicateCommand(
            context: Context, execute: ((Long) -> Unit) -> CommandRunner.Journal,
            finished: (CommandRunner.Journal?, Boolean) -> Unit
        ): Int {
            val job = object : FileJob() {
                var journal: CommandRunner.Journal? = null

                override fun run() {
                    journal = execute(progress(R.string.duplicate_checking))
                }
            }
            job.onFinished = { finished(job.journal, job.cancelled) }
            startJob(job, context)
            return job.id
        }

        internal fun deleteAnalysisFiles(job: AnalysisFileJob, context: Context, finished: () -> Unit) {
            job.onFinished = { Handler(Looper.getMainLooper()).post { finished() } }
            startJob(job, context)
            PendingDeletes.start(job, job.outgoing.map { java8.nio.file.Paths.get(it.path) })
        }

        internal fun undoAnalysisFiles(original: AnalysisFileJob, context: Context, finished: (Int) -> Unit) {
            val job = UndoAnalysisFileJob(original)
            job.onFinished = { Handler(Looper.getMainLooper()).post { finished(job.restoredCount) } }
            startJob(job, context)
        }

        fun restoreFromTrash(
            entries: List<TrashEntry>, context: Context, finished: ((List<Path>) -> Unit)? = null
        ) {
            val job = RestoreTrashJob(entries)
            if (finished != null) job.onFinished = {
                val restored = job.restoredPaths.toList()
                Handler(Looper.getMainLooper()).post { finished(restored) }
            }
            startJob(job, context)
        }

        fun moveToVault(paths: List<Path>, context: Context) {
            startJob(MoveToVaultJob(paths), context)
        }

        fun restoreFromVault(entries: List<VaultEntry>, session: Long, context: Context) {
            val job = RestoreVaultJob.accept(entries, session) ?: return
            startJob(job, context)
        }

        @MainThread
        fun backup(
            folders: List<Path>,
            includeVault: Boolean,
            target: Uri,
            password: String?,
            context: Context
        ) {
            val job = BackupJob(folders, includeVault, target, password)
            // Set here, so the backup screen switches at once and knows which job to cancel.
            BackupStatusLiveData.value = BackupStatus.Running(job.id, -1, null)
            startJob(job, context)
        }

        @MainThread
        fun inspectBackup(source: Uri, password: String?, context: Context) {
            val job = RestorePreviewJob(source, password)
            BackupStatusLiveData.value = BackupStatus.RestoreChecking(job.id, source)
            startJob(job, context)
        }

        @MainThread
        fun restoreBackup(
            source: Uri,
            password: String?,
            fileCount: Int,
            size: Long,
            vaultFileCount: Int,
            restoreVault: Boolean,
            context: Context
        ) {
            val job = RestoreBackupJob(source, password, fileCount, size, vaultFileCount, restoreVault)
            BackupStatusLiveData.value = BackupStatus.RestoreRunning(job.id, 0, null)
            startJob(job, context)
        }

        fun move(sources: List<Path>, targetDirectory: Path, context: Context) {
            startJob(MoveFileJob(sources, targetDirectory), context)
        }

        fun installApk(file: Path, context: Context) {
            startJob(InstallApkJob(file), context)
        }

        fun open(file: Path, mimeType: MimeType, withChooser: Boolean, context: Context) {
            startJob(OpenFileJob(file, mimeType, withChooser), context)
        }

        fun share(files: List<Path>, mimeTypes: List<MimeType>, context: Context) {
            startJob(ShareFileJob(files, mimeTypes), context)
        }

        fun rename(path: Path, newName: String, context: Context) {
            startJob(RenameFileJob(path, newName), context)
        }

        internal fun renameBatch(
            plan: RenameBatch.Plan, context: Context, offerUndo: ((RenameBatch.Plan, Int) -> Unit)? = null
        ) {
            startJob(object : FileJob() {
                override fun run() {
                    val reverse = RenameBatch.apply(plan)
                    if (offerUndo != null) service.mainHandler.post { offerUndo(reverse, plan.count) }
                }
            }, context)
        }

        fun restoreSeLinuxContext(path: Path, recursive: Boolean, context: Context) {
            startJob(RestoreFileSeLinuxContextJob(path, recursive), context)
        }

        fun save(source: Path, target: Path, context: Context) {
            startJob(SaveFileJob(source, target), context)
        }

        fun setGroup(path: Path, group: PosixGroup, recursive: Boolean, context: Context) {
            startJob(SetFileGroupJob(path, group, recursive), context)
        }

        fun setMode(
            path: Path,
            mode: Set<PosixFileModeBit>,
            recursive: Boolean,
            uppercaseX: Boolean,
            context: Context
        ) {
            startJob(SetFileModeJob(path, mode, recursive, uppercaseX), context)
        }

        fun setOwner(path: Path, owner: PosixUser, recursive: Boolean, context: Context) {
            startJob(SetFileOwnerJob(path, owner, recursive), context)
        }

        fun setSeLinuxContext(
            path: Path,
            seLinuxContext: String,
            recursive: Boolean,
            context: Context
        ) {
            startJob(SetFileSeLinuxContextJob(path, seLinuxContext, recursive), context)
        }

        fun write(
            file: Path,
            content: ByteArray,
            context: Context,
            loadedStamp: Pair<FileTime, Long>? = null,
            loadedContentDigest: ByteArray? = null,
            chosen: WriteVersion? = null,
            listener: ((Boolean) -> Unit)? = null
        ) {
            startJob(WriteFileJob(file, content, listener, null, loadedStamp, loadedContentDigest, chosen), context)
        }

        fun writeExternalText(
            file: Path,
            content: ByteArray,
            storageRoots: List<String>,
            context: Context,
            loadedStamp: Pair<FileTime, Long>? = null,
            loadedContentDigest: ByteArray? = null,
            listener: ((Boolean) -> Unit)? = null
        ) {
            startJob(WriteFileJob(file, content, listener, storageRoots, loadedStamp, loadedContentDigest), context)
        }

        fun pasteImageRecipe(
            targets: List<RecipeBatchTarget>,
            recipe: EditRecipe,
            includeCropAndRotation: Boolean,
            exportCopies: Boolean,
            context: Context,
            exportOptions: ImageExportOptions
        ) {
            startJob(EditRecipeBatchJob(targets, recipe, includeCropAndRotation, exportCopies, exportOptions), context)
        }

        private fun finishCancelled(job: FileJob) {
            PendingDeletes.finish(job)
            if (job.onFinished != null && job.claimCleanup()) {
                job.cancelBeforeRun()
                job.notifyFinished()
            }
        }

        @MainThread
        fun cancelJob(id: Int) {
            pendingJobs.removeFirst { it.id == id }?.let { finishCancelled(it) }
            instance?.cancelJob(id)
        }
    }
}
