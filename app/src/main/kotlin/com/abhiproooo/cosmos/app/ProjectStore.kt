package com.abhiproooo.cosmos.app

import android.content.Context
import com.abhiproooo.cosmos.core.Document
import com.abhiproooo.cosmos.core.ProjectCodec
import com.abhiproooo.cosmos.core.ProjectFile
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** One project stored in the app's gallery directory. */
data class StoredProject(val id: String, val project: ProjectFile)

/**
 * Project files and the crash-safe last session live in app-private storage,
 * so they survive app restarts and APK updates without extra permissions.
 *
 * Each saved project is one human-readable `.cosmos` JSON file. The last
 * session is a separate autosave file so opening the app again restores work
 * in progress, while the Gallery always lists only explicit saves.
 */
class ProjectStore(context: Context) {
    private val dir = File(context.filesDir, "projects").apply { mkdirs() }
    private val sessionDir = File(context.filesDir, "session").apply { mkdirs() }
    private val sessionFile = File(sessionDir, "session.cosmos")
    private val sessionMeta = File(sessionDir, "session.meta")

    /** Saves [document] under [name]. Passing an existing [id] updates it. */
    fun save(name: String, document: Document, id: String? = null): StoredProject {
        val cleanName = name.trim().take(64).ifEmpty { "Untitled" }
        val targetId = id?.takeIf { safeId(it) } ?: newId()
        val savedAt = System.currentTimeMillis()
        val project = ProjectFile(cleanName, savedAt, document)
        writeAtomically(fileFor(targetId), ProjectCodec.encode(project))
        return StoredProject(targetId, project)
    }

    /** Saves a new project, overwriting an existing file with the same name. */
    fun saveNew(name: String, document: Document): StoredProject {
        val cleanName = name.trim().take(64).ifEmpty { "Untitled" }
        val existing = list().firstOrNull { it.project.name == cleanName }
        return save(cleanName, document, existing?.id)
    }

    fun load(id: String): StoredProject? {
        if (!safeId(id)) return null
        val file = fileFor(id)
        if (!file.isFile) return null
        return runCatching { StoredProject(id, ProjectCodec.decode(file.readText())) }.getOrNull()
    }

    /** The saved project file for [id], or null when it does not exist. */
    fun projectFile(id: String): File? {
        if (!safeId(id)) return null
        val file = fileFor(id)
        return if (file.isFile) file else null
    }

    /** All saved projects, newest first. Corrupt files are skipped. */
    fun list(): List<StoredProject> {
        val files = dir.listFiles { file -> file.isFile && file.name.endsWith(EXT) }
            ?: return emptyList()
        return files.mapNotNull { file ->
            val id = file.name.removeSuffix(EXT)
            if (!safeId(id)) return@mapNotNull null
            runCatching {
                StoredProject(id, ProjectCodec.decode(file.readText()))
            }.getOrNull()
        }.sortedByDescending { it.project.savedAt }
    }

    fun rename(id: String, name: String): Boolean {
        if (!safeId(id)) return false
        val file = fileFor(id)
        if (!file.isFile) return false
        val cleanName = name.trim().take(64).ifEmpty { return false }
        return runCatching {
            val old = ProjectCodec.decode(file.readText())
            writeAtomically(file, ProjectCodec.encode(old.copy(name = cleanName)))
            true
        }.getOrDefault(false)
    }

    fun delete(id: String): Boolean {
        if (!safeId(id)) return false
        return fileFor(id).delete()
    }

    // ------------------------------------------------------------ last session

    fun saveSession(project: ProjectFile, projectId: String?, dirty: Boolean) {
        runCatching {
            writeAtomically(sessionFile, ProjectCodec.encode(project))
            sessionMeta.writeText("${if (dirty) "1" else "0"}\n${projectId.orEmpty()}\n")
        }
    }

    fun loadSession(): RestoredSession? {
        if (!sessionFile.isFile) return null
        return runCatching {
            val project = ProjectCodec.decode(sessionFile.readText())
            val lines = if (sessionMeta.isFile) sessionMeta.readLines() else emptyList()
            val dirty = lines.getOrNull(0) == "1"
            val id = lines.getOrNull(1)?.takeIf { it.isNotBlank() && safeId(it) }
            RestoredSession(project, id, dirty)
        }.getOrNull()
    }

    // ---------------------------------------------------------------- helpers

    private fun newId(): String {
        var id = UUID.randomUUID().toString().replace("-", "").take(16)
        while (fileFor(id).exists()) {
            id = UUID.randomUUID().toString().replace("-", "").take(16)
        }
        return id
    }

    private fun safeId(id: String): Boolean =
        id.isNotEmpty() && id.length <= 40 && id.all { it.isLetterOrDigit() || it == '-' || it == '_' }

    private fun fileFor(id: String): File = File(dir, "$id$EXT")

    private fun writeAtomically(target: File, text: String) {
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, "${target.name}.tmp")
        temp.writeText(text, Charsets.UTF_8)
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
    }

    companion object {
        private const val EXT = ".cosmos"
    }
}

data class RestoredSession(
    val project: ProjectFile,
    val projectId: String?,
    val dirty: Boolean,
)

/** Short local timestamp for the Gallery cards. */
fun formatSavedAt(millis: Long): String = runCatching {
    SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(Date(millis))
}.getOrDefault("")
