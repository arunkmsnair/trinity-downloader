package com.trinitytechnology.downloader

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

enum class JobStatus { WAITING, RUNNING, DONE, FAILED }

data class Job(
    val id: Long,
    val url: String,
    val quality: Quality,
    val status: JobStatus = JobStatus.WAITING,
    val stage: String = "Waiting…",
    val progress: Float = -1f,
    val fileName: String? = null,
    val fileUri: Uri? = null,
    val mime: String? = null,
    val error: String? = null,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)

    val jobs = mutableStateListOf<Job>()
    private var qualityState by mutableStateOf(
        runCatching { Quality.valueOf(prefs.getString("quality", "BEST")!!) }.getOrDefault(Quality.BEST)
    )
    val quality: Quality get() = qualityState
    var autoClipboard by mutableStateOf(prefs.getBoolean("auto", true))
        private set
    var info by mutableStateOf("")
        private set

    private val queue = Channel<Long>(Channel.UNLIMITED)
    private var nextId = 1L

    init {
        // One download at a time, in order
        viewModelScope.launch {
            for (id in queue) runJob(id)
        }
    }

    fun setQuality(q: Quality) {
        qualityState = q
        prefs.edit().putString("quality", q.name).apply()
    }

    fun setAuto(on: Boolean) {
        autoClipboard = on
        prefs.edit().putBoolean("auto", on).apply()
    }

    /** Adds every link found in [text]. */
    fun addFromText(text: String?): Int {
        val links = allUrls(text)
        links.forEach { add(it) }
        return links.size
    }

    /** Called when the app comes to the front: downloads a newly copied link once. */
    fun onClipboard(text: String?) {
        if (!autoClipboard) return
        val url = firstUrl(text) ?: return
        if (url == prefs.getString("lastClip", null)) return
        prefs.edit().putString("lastClip", url).apply()
        add(url)
    }

    fun add(url: String) {
        val id = nextId++
        jobs.add(0, Job(id = id, url = url, quality = quality))
        queue.trySend(id)
    }

    fun retry(job: Job) = add(job.url)

    fun clearFinished() {
        jobs.removeAll { it.status == JobStatus.DONE || it.status == JobStatus.FAILED }
    }

    fun updateEngine() {
        info = "Updating engine…"
        viewModelScope.launch {
            info = try {
                Engine.updateEngine(getApplication<Application>())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "Update failed: " + shortError(e)
            }
        }
    }

    private suspend fun runJob(id: Long) {
        val job = jobs.firstOrNull { it.id == id } ?: return
        update(id) { it.copy(status = JobStatus.RUNNING, stage = "Starting…") }
        try {
            val saved = Engine.download(
                ctx = getApplication<Application>(),
                url = job.url,
                quality = job.quality,
                onProgress = { p -> post(id) { it.copy(progress = p) } },
                onStage = { s -> post(id) { it.copy(stage = s) } },
            )
            update(id) {
                it.copy(
                    status = JobStatus.DONE, progress = 100f, stage = "Saved in Download/${Saver.FOLDER}",
                    fileName = saved.name, fileUri = saved.uri, mime = saved.mime,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            update(id) {
                it.copy(status = JobStatus.FAILED, stage = "Failed", error = e.message ?: e.toString())
            }
        }
    }

    /** Progress comes from background threads; apply it on the main thread. */
    private fun post(id: Long, change: (Job) -> Job) {
        viewModelScope.launch(Dispatchers.Main) {
            update(id) { if (it.status == JobStatus.RUNNING) change(it) else it }
        }
    }

    private fun update(id: Long, change: (Job) -> Job) {
        val i = jobs.indexOfFirst { it.id == id }
        if (i >= 0) jobs[i] = change(jobs[i])
    }
}
