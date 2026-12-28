package com.miletrack.app.data.backup

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the restore window shows. */
sealed interface RestoreState {
    /** Opening the file; one kept in Google Drive may have to download first. */
    data object Reading : RestoreState

    /** [done] of [total] trips are in. Nothing is final until [Finished]. */
    data class Adding(val done: Int, val total: Int) : RestoreState

    data class Finished(val tripsAdded: Int, val placesAdded: Int = 0) : RestoreState

    /** Restores are all or nothing, so the phone's own data is as it was. */
    data object Failed : RestoreState
}

/**
 * Runs one restore at a time and reports how far along it is. It lives in the application, not the
 * activity, so turning the phone or leaving the screen neither stops a restore nor hides it.
 */
class RestoreRunner(
    private val scope: CoroutineScope,
    private val onFinished: suspend () -> Unit = {},
) {
    private val _state = MutableStateFlow<RestoreState?>(null)

    /** Null when there is nothing to show. */
    val state: StateFlow<RestoreState?> = _state.asStateFlow()

    /** [work] gets a callback for (trips done, trips in all) and returns what it added. */
    fun start(work: suspend (onProgress: (Int, Int) -> Unit) -> RestoreCounts) {
        val current = _state.value
        if (current is RestoreState.Reading || current is RestoreState.Adding) return
        _state.value = RestoreState.Reading
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    work { done, total -> _state.value = RestoreState.Adding(done, total) }
                }
            }
            result.onFailure { Log.w("RestoreRunner", "Restore failed", it) }
            runCatching { onFinished() }
            _state.value = result.fold({ RestoreState.Finished(it.trips, it.places) }, { RestoreState.Failed })
        }
    }

    /** Closes the result. Does nothing while a restore is still running. */
    fun dismiss() {
        val current = _state.value
        if (current is RestoreState.Finished || current is RestoreState.Failed) _state.value = null
    }
}
