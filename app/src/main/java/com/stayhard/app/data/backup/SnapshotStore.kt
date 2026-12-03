package com.stayhard.app.data.backup

import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/** Where pre-merge / pre-restore snapshots go. The engine verifies by reading back what was written. */
interface SnapshotStore {
    /** Returns an id. Must be durable when it returns. */
    fun save(label: String, text: String): String
    fun load(id: String): String
    fun list(): List<String>
}

/** Atomic file store: write to a temp file, fsync, rename. Snapshots are never deleted automatically. */
class FileSnapshotStore(private val dir: File) : SnapshotStore {
    override fun save(label: String, text: String): String {
        if (!dir.isDirectory && !dir.mkdirs()) throw BackupException("Не удалось создать каталог снимков")
        val safe = label.filter { it.isLetterOrDigit() || it == '-' }.ifEmpty { "snapshot" }
        val id = "${System.currentTimeMillis()}-$safe-${UUID.randomUUID().toString().take(8)}.json"
        val tmp = File(dir, "$id.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.flush()
            out.fd.sync()
        }
        if (!tmp.renameTo(File(dir, id))) {
            tmp.delete()
            throw BackupException("Не удалось сохранить снимок")
        }
        return id
    }

    override fun load(id: String): String {
        require(id == File(id).name && id.endsWith(".json")) { "bad snapshot id" }
        return File(dir, id).readText(Charsets.UTF_8)
    }

    override fun list(): List<String> =
        dir.listFiles { f -> f.isFile && f.name.endsWith(".json") }?.map { it.name }?.sorted() ?: emptyList()
}

class InMemorySnapshotStore : SnapshotStore {
    private val items = LinkedHashMap<String, String>()
    override fun save(label: String, text: String): String {
        val id = "${items.size + 1}-$label"
        items[id] = text
        return id
    }
    override fun load(id: String): String = items[id] ?: throw BackupException("Снимок не найден: $id")
    override fun list(): List<String> = items.keys.toList()
}
