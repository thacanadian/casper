package com.casper.ai.memory

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class MemoryStore(context: Context) : SQLiteOpenHelper(context, "casper_memory.db", null, DATABASE_VERSION) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE messages (id INTEGER PRIMARY KEY AUTOINCREMENT, role TEXT NOT NULL, content TEXT NOT NULL, created_at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE memories (id INTEGER PRIMARY KEY AUTOINCREMENT, content TEXT NOT NULL, category TEXT NOT NULL, source TEXT NOT NULL, created_at INTEGER NOT NULL, expires_at INTEGER)")
        db.execSQL("CREATE TABLE activity (id INTEGER PRIMARY KEY AUTOINCREMENT, action TEXT NOT NULL, detail TEXT NOT NULL, status TEXT NOT NULL, created_at INTEGER NOT NULL)")
        db.execSQL(
            """CREATE TABLE notifications (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                package_name TEXT NOT NULL,
                title TEXT,
                body TEXT,
                posted_at INTEGER NOT NULL,
                notification_key TEXT,
                category TEXT,
                importance INTEGER NOT NULL DEFAULT 0,
                priority TEXT NOT NULL DEFAULT 'normal',
                is_ongoing INTEGER NOT NULL DEFAULT 0,
                app_label TEXT,
                removed_at INTEGER
            )""".trimIndent()
        )
        createInsights(db)
        createMissions(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            safeExec(db, "ALTER TABLE notifications ADD COLUMN notification_key TEXT")
            safeExec(db, "ALTER TABLE notifications ADD COLUMN category TEXT")
            safeExec(db, "ALTER TABLE notifications ADD COLUMN importance INTEGER NOT NULL DEFAULT 0")
            safeExec(db, "ALTER TABLE notifications ADD COLUMN priority TEXT NOT NULL DEFAULT 'normal'")
            safeExec(db, "ALTER TABLE notifications ADD COLUMN is_ongoing INTEGER NOT NULL DEFAULT 0")
            safeExec(db, "ALTER TABLE notifications ADD COLUMN app_label TEXT")
            safeExec(db, "ALTER TABLE notifications ADD COLUMN removed_at INTEGER")
            createInsights(db)
        }
        if (oldVersion < 3) {
            createMissions(db)
        }
    }

    private fun createInsights(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS insights (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                kind TEXT NOT NULL,
                title TEXT NOT NULL,
                body TEXT NOT NULL,
                priority TEXT NOT NULL,
                fingerprint TEXT UNIQUE,
                created_at INTEGER NOT NULL,
                seen_at INTEGER
            )""".trimIndent()
        )
    }

    private fun createMissions(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS missions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT NOT NULL,
                objective TEXT NOT NULL,
                status TEXT NOT NULL DEFAULT 'active',
                priority INTEGER NOT NULL DEFAULT 2,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                next_check_at INTEGER,
                last_result TEXT
            )""".trimIndent()
        )
    }

    private fun safeExec(db: SQLiteDatabase, sql: String) {
        runCatching { db.execSQL(sql) }
    }

    fun addMessage(role: String, content: String) {
        writableDatabase.insert("messages", null, ContentValues().apply {
            put("role", role)
            put("content", content)
            put("created_at", System.currentTimeMillis())
        })
    }

    fun autoRemember(text: String) {
        if (text.length < 6) return
        val lower = text.lowercase()
        if (lower.startsWith("forget ") || lower.startsWith("delete that memory")) {
            val needle = text.substringAfter(" ", "").trim()
            if (needle.isNotBlank()) forgetMatching(needle)
            return
        }
        val permanent = lower.contains("remember this") || lower.contains("never forget")
        addMemory(
            content = text,
            category = if (permanent) "permanent" else "temporary",
            source = "conversation",
            expiresAt = if (permanent) null else System.currentTimeMillis() + FOURTEEN_DAYS_MS
        )
    }

    fun addMemory(content: String, category: String, source: String, expiresAt: Long?) {
        writableDatabase.insert("memories", null, ContentValues().apply {
            put("content", content)
            put("category", category)
            put("source", source)
            put("created_at", System.currentTimeMillis())
            if (expiresAt == null) putNull("expires_at") else put("expires_at", expiresAt)
        })
    }

    fun forgetMatching(text: String) {
        writableDatabase.delete("memories", "content LIKE ?", arrayOf("%$text%"))
    }

    fun searchMemories(query: String, limit: Int = 12): List<MemoryRow> {
        if (query.isBlank()) return recentMemories(limit)
        val out = mutableListOf<MemoryRow>()
        readableDatabase.rawQuery(
            "SELECT id, content, category, source, created_at, expires_at FROM memories WHERE content LIKE ? ORDER BY created_at DESC LIMIT ?",
            arrayOf("%$query%", limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out += MemoryRow(
                    id = c.getLong(0),
                    content = c.getString(1),
                    category = c.getString(2),
                    source = c.getString(3),
                    createdAt = c.getLong(4),
                    expiresAt = if (c.isNull(5)) null else c.getLong(5)
                )
            }
        }
        return out
    }

    fun cleanupExpired() {
        writableDatabase.delete(
            "memories",
            "expires_at IS NOT NULL AND expires_at < ?",
            arrayOf(System.currentTimeMillis().toString())
        )
    }

    fun buildContextBlock(limit: Int = 12): String {
        val rows = mutableListOf<String>()
        readableDatabase.rawQuery(
            "SELECT content, category FROM memories ORDER BY CASE category WHEN 'permanent' THEN 0 ELSE 1 END, created_at DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) rows += "[${c.getString(1)}] ${c.getString(0)}"
        }
        val missions = listMissions("active", 5)
        if (missions.isNotEmpty()) {
            rows += "[missions] Current active objectives:"
            rows += missions.map { "[mission:${it.id}] ${it.title} — ${it.objective}" }
        }
        return rows.joinToString("\n")
    }

    fun recentMemories(limit: Int = 40): List<MemoryRow> {
        val out = mutableListOf<MemoryRow>()
        readableDatabase.rawQuery(
            "SELECT id, content, category, source, created_at, expires_at FROM memories ORDER BY created_at DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out += MemoryRow(
                    id = c.getLong(0),
                    content = c.getString(1),
                    category = c.getString(2),
                    source = c.getString(3),
                    createdAt = c.getLong(4),
                    expiresAt = if (c.isNull(5)) null else c.getLong(5)
                )
            }
        }
        return out
    }

    fun logActivity(action: String, detail: String, status: String) {
        writableDatabase.insert("activity", null, ContentValues().apply {
            put("action", action)
            put("detail", detail)
            put("status", status)
            put("created_at", System.currentTimeMillis())
        })
    }

    fun recentActivity(limit: Int = 50): List<ActivityRow> {
        val out = mutableListOf<ActivityRow>()
        readableDatabase.rawQuery(
            "SELECT id, action, detail, status, created_at FROM activity ORDER BY created_at DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out += ActivityRow(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getLong(4))
            }
        }
        return out
    }

    fun addNotification(
        packageName: String,
        title: String?,
        body: String?,
        postedAt: Long,
        notificationKey: String? = null,
        category: String? = null,
        importance: Int = 0,
        priority: String = "normal",
        isOngoing: Boolean = false,
        appLabel: String? = null,
    ): Long {
        return writableDatabase.insert("notifications", null, ContentValues().apply {
            put("package_name", packageName)
            put("title", title)
            put("body", body)
            put("posted_at", postedAt)
            put("notification_key", notificationKey)
            put("category", category)
            put("importance", importance)
            put("priority", priority)
            put("is_ongoing", if (isOngoing) 1 else 0)
            put("app_label", appLabel)
        })
    }

    fun markNotificationRemoved(notificationKey: String, removedAt: Long = System.currentTimeMillis()) {
        if (notificationKey.isBlank()) return
        writableDatabase.update(
            "notifications",
            ContentValues().apply { put("removed_at", removedAt) },
            "notification_key = ? AND removed_at IS NULL",
            arrayOf(notificationKey),
        )
    }

    fun recentNotifications(limit: Int = 12, includeRemoved: Boolean = false): List<NotificationRow> {
        val where = if (includeRemoved) "" else "WHERE removed_at IS NULL"
        return readNotifications(
            "SELECT id, package_name, title, body, posted_at, notification_key, category, importance, priority, is_ongoing, app_label, removed_at FROM notifications $where ORDER BY posted_at DESC LIMIT ?",
            arrayOf(limit.coerceIn(1, 250).toString()),
        )
    }

    fun notificationsSince(sinceMillis: Long, limit: Int = 100, includeRemoved: Boolean = true): List<NotificationRow> {
        val removed = if (includeRemoved) "" else "AND removed_at IS NULL"
        return readNotifications(
            "SELECT id, package_name, title, body, posted_at, notification_key, category, importance, priority, is_ongoing, app_label, removed_at FROM notifications WHERE posted_at >= ? $removed ORDER BY posted_at DESC LIMIT ?",
            arrayOf(sinceMillis.toString(), limit.coerceIn(1, 500).toString()),
        )
    }

    fun searchNotifications(query: String, limit: Int = 30): List<NotificationRow> {
        val clean = query.trim()
        if (clean.isBlank()) return recentNotifications(limit, includeRemoved = true)
        val like = "%$clean%"
        return readNotifications(
            """SELECT id, package_name, title, body, posted_at, notification_key, category, importance, priority, is_ongoing, app_label, removed_at
               FROM notifications
               WHERE package_name LIKE ? OR app_label LIKE ? OR title LIKE ? OR body LIKE ?
               ORDER BY posted_at DESC LIMIT ?""".trimIndent(),
            arrayOf(like, like, like, like, limit.coerceIn(1, 100).toString()),
        )
    }

    fun notificationById(id: Long): NotificationRow? = readNotifications(
        "SELECT id, package_name, title, body, posted_at, notification_key, category, importance, priority, is_ongoing, app_label, removed_at FROM notifications WHERE id = ? LIMIT 1",
        arrayOf(id.toString()),
    ).firstOrNull()

    private fun readNotifications(sql: String, args: Array<String>): List<NotificationRow> {
        val out = mutableListOf<NotificationRow>()
        readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                out += NotificationRow(
                    id = c.getLong(0),
                    packageName = c.getString(1),
                    title = if (c.isNull(2)) null else c.getString(2),
                    body = if (c.isNull(3)) null else c.getString(3),
                    postedAt = c.getLong(4),
                    notificationKey = if (c.isNull(5)) null else c.getString(5),
                    category = if (c.isNull(6)) null else c.getString(6),
                    importance = c.getInt(7),
                    priority = c.getString(8) ?: "normal",
                    isOngoing = c.getInt(9) != 0,
                    appLabel = if (c.isNull(10)) null else c.getString(10),
                    removedAt = if (c.isNull(11)) null else c.getLong(11),
                )
            }
        }
        return out
    }

    fun addInsight(
        kind: String,
        title: String,
        body: String,
        priority: String = "normal",
        fingerprint: String? = null,
    ): Long {
        return writableDatabase.insertWithOnConflict(
            "insights",
            null,
            ContentValues().apply {
                put("kind", kind)
                put("title", title)
                put("body", body)
                put("priority", priority)
                put("fingerprint", fingerprint)
                put("created_at", System.currentTimeMillis())
            },
            SQLiteDatabase.CONFLICT_IGNORE,
        )
    }

    fun recentInsights(limit: Int = 30, unseenOnly: Boolean = false): List<InsightRow> {
        val where = if (unseenOnly) "WHERE seen_at IS NULL" else ""
        val out = mutableListOf<InsightRow>()
        readableDatabase.rawQuery(
            "SELECT id, kind, title, body, priority, fingerprint, created_at, seen_at FROM insights $where ORDER BY created_at DESC LIMIT ?",
            arrayOf(limit.coerceIn(1, 100).toString()),
        ).use { c ->
            while (c.moveToNext()) {
                out += InsightRow(
                    id = c.getLong(0),
                    kind = c.getString(1),
                    title = c.getString(2),
                    body = c.getString(3),
                    priority = c.getString(4),
                    fingerprint = if (c.isNull(5)) null else c.getString(5),
                    createdAt = c.getLong(6),
                    seenAt = if (c.isNull(7)) null else c.getLong(7),
                )
            }
        }
        return out
    }

    fun markInsightSeen(id: Long) {
        writableDatabase.update(
            "insights",
            ContentValues().apply { put("seen_at", System.currentTimeMillis()) },
            "id = ?",
            arrayOf(id.toString()),
        )
    }

    fun addMission(title: String, objective: String, priority: Int = 2, nextCheckAt: Long? = null): Long {
        val now = System.currentTimeMillis()
        return writableDatabase.insert("missions", null, ContentValues().apply {
            put("title", title.trim())
            put("objective", objective.trim())
            put("status", "active")
            put("priority", priority.coerceIn(1, 5))
            put("created_at", now)
            put("updated_at", now)
            if (nextCheckAt == null) putNull("next_check_at") else put("next_check_at", nextCheckAt)
        })
    }

    fun listMissions(status: String = "active", limit: Int = 30): List<MissionRow> {
        val out = mutableListOf<MissionRow>()
        val useFilter = status.isNotBlank() && status != "all"
        val sql = if (useFilter) {
            "SELECT id, title, objective, status, priority, created_at, updated_at, next_check_at, last_result FROM missions WHERE status = ? ORDER BY priority DESC, updated_at DESC LIMIT ?"
        } else {
            "SELECT id, title, objective, status, priority, created_at, updated_at, next_check_at, last_result FROM missions ORDER BY CASE status WHEN 'active' THEN 0 ELSE 1 END, priority DESC, updated_at DESC LIMIT ?"
        }
        val args = if (useFilter) arrayOf(status, limit.coerceIn(1, 100).toString()) else arrayOf(limit.coerceIn(1, 100).toString())
        readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                out += MissionRow(
                    id = c.getLong(0),
                    title = c.getString(1),
                    objective = c.getString(2),
                    status = c.getString(3),
                    priority = c.getInt(4),
                    createdAt = c.getLong(5),
                    updatedAt = c.getLong(6),
                    nextCheckAt = if (c.isNull(7)) null else c.getLong(7),
                    lastResult = if (c.isNull(8)) null else c.getString(8),
                )
            }
        }
        return out
    }

    fun missionById(id: Long): MissionRow? = listMissions("all", 100).firstOrNull { it.id == id }

    fun updateMissionStatus(id: Long, status: String, lastResult: String? = null): Boolean {
        val normalized = status.trim().lowercase()
        require(normalized in setOf("active", "paused", "completed", "cancelled")) { "Unsupported mission status." }
        val count = writableDatabase.update(
            "missions",
            ContentValues().apply {
                put("status", normalized)
                put("updated_at", System.currentTimeMillis())
                if (lastResult != null) put("last_result", lastResult)
            },
            "id = ?",
            arrayOf(id.toString()),
        )
        return count > 0
    }

    companion object {
        private const val DATABASE_VERSION = 3
        private const val FOURTEEN_DAYS_MS = 14L * 24L * 60L * 60L * 1000L
    }
}

data class MemoryRow(val id: Long, val content: String, val category: String, val source: String, val createdAt: Long, val expiresAt: Long?)
data class ActivityRow(val id: Long, val action: String, val detail: String, val status: String, val createdAt: Long)
data class NotificationRow(
    val id: Long,
    val packageName: String,
    val title: String?,
    val body: String?,
    val postedAt: Long,
    val notificationKey: String?,
    val category: String?,
    val importance: Int,
    val priority: String,
    val isOngoing: Boolean,
    val appLabel: String?,
    val removedAt: Long?,
)
data class InsightRow(
    val id: Long,
    val kind: String,
    val title: String,
    val body: String,
    val priority: String,
    val fingerprint: String?,
    val createdAt: Long,
    val seenAt: Long?,
)
data class MissionRow(
    val id: Long,
    val title: String,
    val objective: String,
    val status: String,
    val priority: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val nextCheckAt: Long?,
    val lastResult: String?,
)
