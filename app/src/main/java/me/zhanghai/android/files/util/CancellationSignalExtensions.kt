package me.zhanghai.android.files.util

import android.os.CancellationSignal
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

// @see androidx.room.CoroutinesRoom.execute
suspend fun <T> runWithCancellationSignal(block: (CancellationSignal) -> T): T {
    val signal = CancellationSignal()
    return suspendCancellableCoroutine { continuation ->
        @OptIn(DelicateCoroutinesApi::class)
        val job = GlobalScope.launch(Dispatchers.IO) {
            // Whoever waits gets what went wrong; thrown here it would end the app (a cancelled thumbnail does that).
            continuation.resumeWith(runCatching { block(signal) })
        }
        continuation.invokeOnCancellation {
            signal.cancel()
            job.cancel()
        }
    }
}
