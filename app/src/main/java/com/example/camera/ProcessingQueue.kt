package com.example.camera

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

    class Outcome(val result: Result<CapturedPhoto>, val seconds: Float, val shotSeconds: Float)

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
        scope.launch {
            val result = try {
                Result.success(oneAtATime.withLock { processor.processAndSave(request) })
            } catch (e: Throwable) {
                Log.e("ProcessingQueue", "Saving failed", e)
                Result.failure(e)
            }
            waiting.update { it - 1 }
            finished.emit(Outcome(result, (SystemClock.elapsedRealtime() - startedAt) / 1000f, shotSeconds))
        }
    }
}
