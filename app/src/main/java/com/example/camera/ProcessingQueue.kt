package com.example.camera

import java.util.concurrent.atomic.AtomicLong
import android.graphics.Bitmap
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.model.CapturedPhoto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Edits and saves photos independently of the screen. It belongs to the app process, and
 * [ProcessingService] keeps that process alive until the last photo is saved.
 */
object ProcessingQueue {

    class Outcome(val id: Long, val result: Result<CapturedPhoto>, val seconds: Float, val shotSeconds: Float)

    /** A shot not yet saved, with its blurred first look once that is ready. */
    data class Job(val id: Long, val preview: Bitmap? = null)

    private val ids = AtomicLong()
    private val inHand = MutableStateFlow<List<Job>>(emptyList())
    /** Shots taken and still being processed, newest first. */
    val jobs = inHand.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val oneAtATime = Mutex() // memory allows only one photo to be edited at once

    private val waiting = MutableStateFlow(0)
    /** Shots being taken or still to be saved. */
    val pending = waiting.asStateFlow()

    private val finished = MutableSharedFlow<Outcome>(extraBufferCapacity = 8)
    val outcomes = finished.asSharedFlow()

    /**
     * Call as the shutter is pressed, while the app is certainly on screen: Android only lets a
     * service start then. Every [begin] is followed by one [submit] or [abandon].
     */
    fun begin(context: Context) {
        waiting.update { it + 1 }
        try {
            ContextCompat.startForegroundService(context, Intent(context, ProcessingService::class.java))
        } catch (e: Exception) {
            Log.w("ProcessingQueue", "Couldn't start the saving service", e)
        }
    }

    fun abandon() = waiting.update { it - 1 }

    fun submit(context: Context, request: PhotoProcessor.ProcessRequest, startedAt: Long) {
        val processor = PhotoProcessor(context.applicationContext)
        val shotSeconds = (SystemClock.elapsedRealtime() - startedAt) / 1000f
        val id = ids.incrementAndGet()
        inHand.update { listOf(Job(id)) + it }
        // Made straight away, even while an earlier photo is still being worked on
        val look = scope.launch {
            val preview = processor.preview(request)
            inHand.update { list -> list.map { if (it.id == id) it.copy(preview = preview) else it } }
        }
        scope.launch {
            // Processing deletes the camera file the preview is read from
            look.join()
            val result = try {
                Result.success(oneAtATime.withLock { processor.processAndSave(request) })
            } catch (e: Throwable) {
                Log.e("ProcessingQueue", "Saving failed", e)
                Result.failure(e)
            }
            waiting.update { it - 1 }
            // The outcome goes first, so the finished photo is there as the blurred one leaves
            finished.emit(Outcome(id, result, (SystemClock.elapsedRealtime() - startedAt) / 1000f, shotSeconds))
            inHand.update { list -> list.filterNot { it.id == id } }
        }
    }

    /**
     * Saves an edit in the background, in turn with the shots. [look] is the blurred picture the
     * vault shows meanwhile. Call while the app is on screen.
     */
    fun edit(context: Context, look: Bitmap?, save: suspend () -> Boolean, done: suspend (Result<Boolean>) -> Unit) {
        begin(context)
        val id = ids.incrementAndGet()
        inHand.update { listOf(Job(id, look)) + it }
        scope.launch {
            val result = try {
                Result.success(oneAtATime.withLock { save() })
            } catch (e: Throwable) {
                Log.e("ProcessingQueue", "Saving an edit failed", e)
                Result.failure(e)
            }
            waiting.update { it - 1 }
            done(result)
            inHand.update { list -> list.filterNot { it.id == id } }
        }
    }
}
