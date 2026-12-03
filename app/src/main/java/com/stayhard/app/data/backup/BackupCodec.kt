package com.stayhard.app.data.backup

import java.security.MessageDigest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

object BackupFormat {
    const val NAME = "stayhard-backup"
    const val FORMAT_VERSION = 1
}

/** RuntimeException on purpose: Room's runInTransaction rethrows it unchanged, so the transaction rolls back. */
class BackupException(message: String) : RuntimeException(message)

data class BackupFile(
    val formatVersion: Int,
    val dbSchemaVersion: Int,
    val appVersion: String,
    val exportedAt: Long,
    val checksum: String,
    val tables: JsonObject,
)

data class ValidationResult(val errors: List<String>, val warnings: List<String>) {
    val ok: Boolean get() = errors.isEmpty()
}

object BackupCodec {
    fun checksum(tables: JsonObject): String =
        MessageDigest.getInstance("SHA-256").digest(tables.toString().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun encode(tables: JsonObject, dbSchemaVersion: Int, appVersion: String, exportedAt: Long): String =
        buildJsonObject {
            put("format", BackupFormat.NAME)
            put("formatVersion", BackupFormat.FORMAT_VERSION)
            put("dbSchemaVersion", dbSchemaVersion)
            put("appVersion", appVersion)
            put("exportedAt", exportedAt)
            put("checksum", checksum(tables))
            put("tables", tables)
        }.toString()

    fun decode(text: String): BackupFile {
        val root = try {
            Json.parseToJsonElement(text) as? JsonObject
        } catch (e: Exception) {
            null
        } ?: throw BackupException("Файл не является корректным JSON-бэкапом")
        fun str(k: String) = (root[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
        fun int(k: String) = (root[k] as? JsonPrimitive)?.takeIf { it !is JsonNull && !it.isString }?.intOrNull
        fun lng(k: String) = (root[k] as? JsonPrimitive)?.takeIf { it !is JsonNull && !it.isString }?.longOrNull
        if (str("format") != BackupFormat.NAME) throw BackupException("Это не бэкап STAY HARD")
        return BackupFile(
            formatVersion = int("formatVersion") ?: throw BackupException("Нет formatVersion"),
            dbSchemaVersion = int("dbSchemaVersion") ?: throw BackupException("Нет dbSchemaVersion"),
            appVersion = str("appVersion") ?: "unknown",
            exportedAt = lng("exportedAt") ?: 0L,
            checksum = str("checksum") ?: throw BackupException("Нет checksum"),
            tables = root["tables"] as? JsonObject ?: throw BackupException("Нет раздела tables"),
        )
    }
}

object BackupValidator {
    private const val MAX_ERRORS = 20

    /** Checks that can be done before any data is interpreted. */
    fun validateEnvelope(file: BackupFile, localSchemaVersion: Int): ValidationResult {
        val errors = ArrayList<String>()
        if (file.formatVersion > BackupFormat.FORMAT_VERSION) errors += "Бэкап создан более новой версией приложения (формат ${file.formatVersion})"
        if (file.dbSchemaVersion > localSchemaVersion) errors += "Бэкап создан с более новой схемой БД (${file.dbSchemaVersion} > $localSchemaVersion): обновите приложение"
        if (file.dbSchemaVersion < 1) errors += "Некорректная версия схемы БД"
        if (BackupCodec.checksum(file.tables) != file.checksum) errors += "Контрольная сумма не совпадает: файл повреждён или изменён"
        return ValidationResult(errors, emptyList())
    }

    /** Structural checks on (already upgraded) tables. With [requireClosed] every foreign key must resolve inside the file. */
    fun validateTables(tables: JsonObject, registry: List<TableSpec>, requireClosed: Boolean): ValidationResult {
        val errors = ArrayList<String>()
        val warnings = ArrayList<String>()
        fun err(m: String) { if (errors.size < MAX_ERRORS) errors += m }

        val known = registry.map { it.name }.toSet()
        tables.keys.filter { it !in known }.forEach { warnings += "Неизвестная таблица '$it' будет проигнорирована" }

        val ids = HashMap<String, HashSet<String>>()
        for (spec in registry) {
            val el = tables[spec.name] ?: continue
            if (el !is JsonArray) { err("${spec.name}: ожидался массив строк"); continue }
            val seen = HashSet<String>()
            el.forEachIndexed { i, r ->
                val row = r as? JsonObject
                if (row == null) { err("${spec.name}[$i]: строка не является объектом"); return@forEachIndexed }
                val key = keyOf(spec, row)
                if (key == null) { err("${spec.name}[$i]: отсутствует первичный ключ"); return@forEachIndexed }
                if (!seen.add(key)) err("${spec.name}: повторяющийся идентификатор $key")
            }
            ids[spec.name] = seen
        }

        if (requireClosed) {
            for (spec in registry) {
                val rows = tables[spec.name] as? JsonArray ?: continue
                for (fk in spec.fks) for (r in rows) {
                    val row = r as? JsonObject ?: continue
                    val p = row[fk.column] as? JsonPrimitive ?: continue
                    if (p is JsonNull) continue
                    if (ids[fk.parent]?.contains(p.content) != true) {
                        err("${spec.name}.${fk.column}: ссылка на отсутствующую запись ${fk.parent}/${p.content}")
                    }
                }
            }
        }
        return ValidationResult(errors, warnings)
    }

    private fun keyOf(spec: TableSpec, row: JsonObject): String? {
        val parts = spec.pk.map { c ->
            val p = row[c] as? JsonPrimitive ?: return null
            if (p is JsonNull || p.content.isBlank()) return null
            p.content
        }
        return parts.joinToString("\u0001")
    }
}

/** Upgrades the `tables` payload of an older backup step by step (v -> v+1). Missing step = refuse, never guess. */
object BackupUpgrade {
    fun upgrade(tables: JsonObject, from: Int, to: Int, steps: Map<Int, (JsonObject) -> JsonObject>): JsonObject {
        var current = tables
        for (v in from until to) {
            val step = steps[v] ?: throw BackupException("Нет шага обновления бэкапа с версии $v на ${v + 1}")
            current = step(current)
        }
        return current
    }
}

object BackupUpgrades {
    /** Empty while the schema is at version 1. Add `1 to { tables -> ... }` together with Migration(1, 2). */
    val STEPS: Map<Int, (JsonObject) -> JsonObject> = emptyMap()
}
