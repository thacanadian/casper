package com.casper.ai.mind

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.Locale
import kotlin.math.max

class MindStore(context: Context) : SQLiteOpenHelper(context, "casper_mind.db", null, DATABASE_VERSION) {
    private val crypto = MindCrypto()

    override fun onCreate(db: SQLiteDatabase) {
        createSchema(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        createSchema(db)
    }

    private fun createSchema(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS facts (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                subject TEXT NOT NULL,
                predicate TEXT NOT NULL,
                value TEXT NOT NULL,
                status TEXT NOT NULL DEFAULT 'current',
                confidence REAL NOT NULL DEFAULT 1.0,
                source TEXT NOT NULL,
                sensitive INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                superseded_by INTEGER
            )""".trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_facts_current ON facts(subject, predicate, status)")
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS entities (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                canonical_name TEXT NOT NULL UNIQUE,
                display_name TEXT NOT NULL,
                type TEXT NOT NULL,
                summary TEXT,
                importance INTEGER NOT NULL DEFAULT 2,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )""".trimIndent()
        )
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS entity_links (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                from_entity_id INTEGER NOT NULL,
                to_entity_id INTEGER NOT NULL,
                relation TEXT NOT NULL,
                detail TEXT,
                created_at INTEGER NOT NULL,
                UNIQUE(from_entity_id, to_entity_id, relation)
            )""".trimIndent()
        )
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS corrections (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                old_fact_id INTEGER NOT NULL,
                new_fact_id INTEGER NOT NULL,
                reason TEXT,
                created_at INTEGER NOT NULL
            )""".trimIndent()
        )
    }

    /** Learn only deterministic, high-confidence personal facts from ordinary conversation. */
    fun learnFromUserText(text: String): LearnResult {
        val extracted = FactExtractor.extract(text)
        if (extracted.isEmpty()) return LearnResult()
        var learned = 0
        var corrected = 0
        val changed = mutableListOf<FactRow>()
        extracted.forEach { fact ->
            val result = upsertFact(
                subject = fact.subject,
                predicate = fact.predicate,
                value = fact.value,
                confidence = fact.confidence,
                source = "auto",
                sensitive = false,
            )
            if (result.created) learned++
            if (result.corrected) corrected++
            result.fact?.let(changed::add)
            fact.entityType?.let { type ->
                upsertEntity(
                    displayName = fact.value,
                    type = type,
                    summary = when (fact.predicate) {
                        "home_location" -> "User's current home/base location."
                        "employer" -> "User's current employer/work organization."
                        "phone" -> "User's current phone/device."
                        "vehicle" -> "User's current vehicle."
                        "active_project" -> "Project the user is actively working on."
                        else -> "Entity learned from a current personal fact."
                    },
                    importance = if (fact.predicate in setOf("name", "preferred_name", "home_location", "employer")) 4 else 3,
                )
            }
        }
        return LearnResult(learned, corrected, changed)
    }

    fun upsertFact(
        subject: String,
        predicate: String,
        value: String,
        confidence: Double = 1.0,
        source: String = "explicit",
        sensitive: Boolean = false,
        reason: String = "Newer fact replaced previous value",
    ): UpsertResult {
        val cleanSubject = normalizeKey(subject).ifBlank { "user" }
        val cleanPredicate = normalizeKey(predicate)
        val cleanValue = value.trim().replace(Regex("\\s+"), " ")
        require(cleanPredicate.isNotBlank()) { "Fact predicate is required." }
        require(cleanValue.isNotBlank()) { "Fact value is required." }
        require(cleanValue.length <= 8000) { "Fact value is too large." }
        val now = System.currentTimeMillis()

        val current = currentFact(cleanSubject, cleanPredicate, includeSensitive = true)
        if (current != null && current.value.equals(cleanValue, ignoreCase = true)) {
            writableDatabase.update(
                "facts",
                ContentValues().apply {
                    put("confidence", max(current.confidence, confidence.coerceIn(0.0, 1.0)))
                    put("updated_at", now)
                    put("source", if (source == "explicit") source else current.source)
                },
                "id = ?",
                arrayOf(current.id.toString()),
            )
            return UpsertResult(created = false, corrected = false, fact = current.copy(updatedAt = now))
        }

        val storedValue = if (sensitive) crypto.encrypt(cleanValue) else cleanValue
        val newId = writableDatabase.insertOrThrow("facts", null, ContentValues().apply {
            put("subject", cleanSubject)
            put("predicate", cleanPredicate)
            put("value", storedValue)
            put("status", "current")
            put("confidence", confidence.coerceIn(0.0, 1.0))
            put("source", source.take(40))
            put("sensitive", if (sensitive) 1 else 0)
            put("created_at", now)
            put("updated_at", now)
        })

        if (current != null) {
            writableDatabase.update(
                "facts",
                ContentValues().apply {
                    put("status", "superseded")
                    put("superseded_by", newId)
                    put("updated_at", now)
                },
                "id = ?",
                arrayOf(current.id.toString()),
            )
            writableDatabase.insert("corrections", null, ContentValues().apply {
                put("old_fact_id", current.id)
                put("new_fact_id", newId)
                put("reason", reason.take(500))
                put("created_at", now)
            })
        }

        val row = factById(newId, includeSensitive = true)
        return UpsertResult(created = true, corrected = current != null, fact = row)
    }

    fun currentFact(subject: String, predicate: String, includeSensitive: Boolean = false): FactRow? {
        val rows = readFacts(
            "SELECT id,subject,predicate,value,status,confidence,source,sensitive,created_at,updated_at,superseded_by FROM facts WHERE subject = ? AND predicate = ? AND status = 'current' ORDER BY updated_at DESC LIMIT 1",
            arrayOf(normalizeKey(subject), normalizeKey(predicate)),
            includeSensitive,
        )
        return rows.firstOrNull()
    }

    fun factById(id: Long, includeSensitive: Boolean = false): FactRow? = readFacts(
        "SELECT id,subject,predicate,value,status,confidence,source,sensitive,created_at,updated_at,superseded_by FROM facts WHERE id = ? LIMIT 1",
        arrayOf(id.toString()),
        includeSensitive,
    ).firstOrNull()

    fun currentFacts(limit: Int = 80, includeSensitive: Boolean = false): List<FactRow> = readFacts(
        "SELECT id,subject,predicate,value,status,confidence,source,sensitive,created_at,updated_at,superseded_by FROM facts WHERE status = 'current' ORDER BY CASE source WHEN 'explicit' THEN 0 ELSE 1 END, updated_at DESC LIMIT ?",
        arrayOf(limit.coerceIn(1, 300).toString()),
        includeSensitive,
    )

    fun privateFactCount(): Int = readableDatabase.rawQuery(
        "SELECT COUNT(*) FROM facts WHERE status = 'current' AND sensitive = 1",
        emptyArray(),
    ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    fun search(query: String, limit: Int = 20, includeSensitive: Boolean = false): List<FactRow> {
        val clean = query.trim()
        if (clean.isBlank()) return currentFacts(limit, includeSensitive)
        val like = "%$clean%"
        return readFacts(
            "SELECT id,subject,predicate,value,status,confidence,source,sensitive,created_at,updated_at,superseded_by FROM facts WHERE status='current' AND (subject LIKE ? OR predicate LIKE ? OR value LIKE ?) ORDER BY updated_at DESC LIMIT ?",
            arrayOf(like, like, like, limit.coerceIn(1, 100).toString()),
            includeSensitive,
        )
    }

    fun forgetFact(id: Long): Boolean = writableDatabase.delete("facts", "id = ?", arrayOf(id.toString())) > 0

    fun upsertEntity(
        displayName: String,
        type: String,
        summary: String? = null,
        importance: Int = 2,
    ): Long {
        val display = displayName.trim().replace(Regex("\\s+"), " ").take(180)
        require(display.isNotBlank()) { "Entity name is required." }
        val canonical = canonicalEntity(display)
        val now = System.currentTimeMillis()
        val existing = entityByCanonical(canonical)
        if (existing != null) {
            writableDatabase.update(
                "entities",
                ContentValues().apply {
                    put("display_name", display)
                    put("type", normalizeKey(type).ifBlank { existing.type })
                    if (!summary.isNullOrBlank()) put("summary", summary.take(1000))
                    put("importance", max(existing.importance, importance.coerceIn(1, 5)))
                    put("updated_at", now)
                },
                "id = ?",
                arrayOf(existing.id.toString()),
            )
            return existing.id
        }
        return writableDatabase.insertOrThrow("entities", null, ContentValues().apply {
            put("canonical_name", canonical)
            put("display_name", display)
            put("type", normalizeKey(type).ifBlank { "other" })
            put("summary", summary?.take(1000))
            put("importance", importance.coerceIn(1, 5))
            put("created_at", now)
            put("updated_at", now)
        })
    }

    fun linkEntities(fromId: Long, toId: Long, relation: String, detail: String? = null): Long {
        require(fromId > 0 && toId > 0 && fromId != toId) { "Two different entities are required." }
        val relationKey = normalizeKey(relation)
        require(relationKey.isNotBlank()) { "Relationship is required." }
        return writableDatabase.insertWithOnConflict(
            "entity_links",
            null,
            ContentValues().apply {
                put("from_entity_id", fromId)
                put("to_entity_id", toId)
                put("relation", relationKey)
                put("detail", detail?.take(500))
                put("created_at", System.currentTimeMillis())
            },
            SQLiteDatabase.CONFLICT_IGNORE,
        )
    }

    fun entities(query: String = "", limit: Int = 60): List<EntityRow> {
        val out = mutableListOf<EntityRow>()
        val clean = query.trim()
        val sql = if (clean.isBlank()) {
            "SELECT id,canonical_name,display_name,type,summary,importance,created_at,updated_at FROM entities ORDER BY importance DESC, updated_at DESC LIMIT ?"
        } else {
            "SELECT id,canonical_name,display_name,type,summary,importance,created_at,updated_at FROM entities WHERE display_name LIKE ? OR type LIKE ? OR summary LIKE ? ORDER BY importance DESC, updated_at DESC LIMIT ?"
        }
        val args = if (clean.isBlank()) {
            arrayOf(limit.coerceIn(1, 200).toString())
        } else {
            val like = "%$clean%"
            arrayOf(like, like, like, limit.coerceIn(1, 200).toString())
        }
        readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                out += EntityRow(
                    id = c.getLong(0),
                    canonicalName = c.getString(1),
                    displayName = c.getString(2),
                    type = c.getString(3),
                    summary = if (c.isNull(4)) null else c.getString(4),
                    importance = c.getInt(5),
                    createdAt = c.getLong(6),
                    updatedAt = c.getLong(7),
                )
            }
        }
        return out
    }

    fun recentCorrections(limit: Int = 30): List<CorrectionRow> {
        val out = mutableListOf<CorrectionRow>()
        readableDatabase.rawQuery(
            """SELECT c.id,c.old_fact_id,c.new_fact_id,c.reason,c.created_at,
                      old.predicate,old.value,new.value
               FROM corrections c
               JOIN facts old ON old.id=c.old_fact_id
               JOIN facts new ON new.id=c.new_fact_id
               ORDER BY c.created_at DESC LIMIT ?""".trimIndent(),
            arrayOf(limit.coerceIn(1, 100).toString()),
        ).use { c ->
            while (c.moveToNext()) {
                val oldFact = factById(c.getLong(1), includeSensitive = true)
                val newFact = factById(c.getLong(2), includeSensitive = true)
                out += CorrectionRow(
                    id = c.getLong(0),
                    oldFactId = c.getLong(1),
                    newFactId = c.getLong(2),
                    reason = if (c.isNull(3)) null else c.getString(3),
                    createdAt = c.getLong(4),
                    predicate = c.getString(5),
                    oldValue = oldFact?.value ?: "(private/unavailable)",
                    newValue = newFact?.value ?: "(private/unavailable)",
                )
            }
        }
        return out
    }

    fun buildMindContext(query: String, limit: Int = 14): String {
        val queryTerms = tokenize(query)
        val facts = currentFacts(180, includeSensitive = false)
        val rankedFacts = facts.map { row ->
            val terms = tokenize("${row.subject} ${row.predicate} ${row.value}")
            val overlap = queryTerms.count { q -> terms.any { t -> t == q || t.startsWith(q) || q.startsWith(t) } }
            val explicit = if (row.source == "explicit") 2.5 else 0.0
            val confidence = row.confidence * 2.0
            val identity = if (row.predicate in CORE_PREDICATES) 2.0 else 0.0
            row to (overlap * 3.0 + explicit + confidence + identity)
        }.sortedByDescending { it.second }

        val chosen = rankedFacts
            .filter { queryTerms.isEmpty() || it.second >= 2.0 || it.first.predicate in CORE_PREDICATES }
            .distinctBy { "${it.first.subject}|${it.first.predicate}" }
            .take(limit.coerceIn(4, 30))
            .map { it.first }

        val entityRows = entities(query, 8).ifEmpty {
            if (queryTerms.isEmpty()) entities(limit = 5) else emptyList()
        }
        if (chosen.isEmpty() && entityRows.isEmpty()) return ""

        return buildString {
            append("[CASPER MIND // CURRENT FACTS]\n")
            chosen.forEach { fact ->
                append("[fact:${fact.subject}.${fact.predicate}; confidence=${"%.2f".format(Locale.US, fact.confidence)}] ${fact.value}\n")
            }
            if (entityRows.isNotEmpty()) {
                append("[ENTITY GRAPH]\n")
                entityRows.forEach { entity ->
                    append("[entity:${entity.type}] ${entity.displayName}")
                    entity.summary?.takeIf(String::isNotBlank)?.let { append(" — $it") }
                    append('\n')
                }
            }
            if (privateFactCount() > 0) {
                append("[privacy] ${privateFactCount()} explicitly private facts are encrypted at rest and intentionally excluded from automatic prompt context.\n")
            }
        }.trim()
    }

    fun health(): MindHealth = MindHealth(
        currentFacts = count("facts", "status='current' AND sensitive=0"),
        privateFacts = count("facts", "status='current' AND sensitive=1"),
        supersededFacts = count("facts", "status='superseded'"),
        entities = count("entities", "1=1"),
        relationships = count("entity_links", "1=1"),
        corrections = count("corrections", "1=1"),
    )

    private fun entityByCanonical(canonical: String): EntityRow? = entities(limit = 200).firstOrNull { it.canonicalName == canonical }

    private fun readFacts(sql: String, args: Array<String>, includeSensitive: Boolean): List<FactRow> {
        val out = mutableListOf<FactRow>()
        readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                val sensitive = c.getInt(7) != 0
                if (sensitive && !includeSensitive) continue
                val rawValue = c.getString(3)
                val value = if (sensitive) runCatching { crypto.decrypt(rawValue) }.getOrDefault("(private fact unavailable)") else rawValue
                out += FactRow(
                    id = c.getLong(0),
                    subject = c.getString(1),
                    predicate = c.getString(2),
                    value = value,
                    status = c.getString(4),
                    confidence = c.getDouble(5),
                    source = c.getString(6),
                    sensitive = sensitive,
                    createdAt = c.getLong(8),
                    updatedAt = c.getLong(9),
                    supersededBy = if (c.isNull(10)) null else c.getLong(10),
                )
            }
        }
        return out
    }

    private fun count(table: String, where: String): Int = readableDatabase.rawQuery(
        "SELECT COUNT(*) FROM $table WHERE $where",
        emptyArray(),
    ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    private fun normalizeKey(value: String): String = value
        .lowercase(Locale.US)
        .replace(Regex("[^a-z0-9]+"), "_")
        .trim('_')
        .take(80)

    private fun canonicalEntity(value: String): String = value
        .lowercase(Locale.US)
        .replace(Regex("[^a-z0-9]+"), " ")
        .trim()
        .replace(Regex("\\s+"), " ")
        .take(180)

    private fun tokenize(value: String): Set<String> = value
        .lowercase(Locale.US)
        .split(Regex("[^a-z0-9@._+-]+"))
        .asSequence()
        .map { it.trim().removeSuffix("s").removeSuffix("ing").removeSuffix("ed") }
        .filter { it.length >= 3 && it !in STOP_WORDS }
        .take(100)
        .toSet()

    companion object {
        private const val DATABASE_VERSION = 1
        private val CORE_PREDICATES = setOf("name", "preferred_name", "age", "home_location", "employer", "phone", "vehicle")
        private val STOP_WORDS = setOf(
            "the", "and", "for", "that", "this", "with", "from", "have", "you", "your", "but", "not", "what", "when",
            "where", "who", "why", "how", "can", "could", "would", "should", "just", "into", "about", "then", "than",
        )
    }
}

data class LearnResult(
    val learned: Int = 0,
    val corrected: Int = 0,
    val facts: List<FactRow> = emptyList(),
)

data class UpsertResult(
    val created: Boolean,
    val corrected: Boolean,
    val fact: FactRow?,
)

data class FactRow(
    val id: Long,
    val subject: String,
    val predicate: String,
    val value: String,
    val status: String,
    val confidence: Double,
    val source: String,
    val sensitive: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
    val supersededBy: Long?,
)

data class EntityRow(
    val id: Long,
    val canonicalName: String,
    val displayName: String,
    val type: String,
    val summary: String?,
    val importance: Int,
    val createdAt: Long,
    val updatedAt: Long,
)

data class CorrectionRow(
    val id: Long,
    val oldFactId: Long,
    val newFactId: Long,
    val reason: String?,
    val createdAt: Long,
    val predicate: String,
    val oldValue: String,
    val newValue: String,
)

data class MindHealth(
    val currentFacts: Int,
    val privateFacts: Int,
    val supersededFacts: Int,
    val entities: Int,
    val relationships: Int,
    val corrections: Int,
)
