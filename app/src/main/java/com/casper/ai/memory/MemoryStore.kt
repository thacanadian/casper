package com.casper.ai.memory

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class MemoryStore(context: Context) : SQLiteOpenHelper(context, "casper_memory.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE messages (id INTEGER PRIMARY KEY AUTOINCREMENT, role TEXT NOT NULL, content TEXT NOT NULL, created_at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE memories (id INTEGER PRIMARY KEY AUTOINCREMENT, content TEXT NOT NULL, category TEXT NOT NULL, source TEXT NOT NULL, created_at INTEGER NOT NULL, expires_at INTEGER)")
        db.execSQL("CREATE TABLE activity (id INTEGER PRIMARY KEY AUTOINCREMENT, action TEXT NOT NULL, detail TEXT NOT NULL, status TEXT NOT NULL, created_at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE notifications (id INTEGER PRIMARY KEY AUTOINCREMENT, package_name TEXT NOT NULL, title TEXT, body TEXT, posted_at INTEGER NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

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

    fun addNotification(packageName: String, title: String?, body: String?, postedAt: Long) {
        writableDatabase.insert("notifications", null, ContentValues().apply {
            put("package_name", packageName)
            put("title", title)
            put("body", body)
            put("posted_at", postedAt)
        })
    }

    fun recentNotifications(limit: Int = 12): List<NotificationRow> {
        val out = mutableListOf<NotificationRow>()
        readableDatabase.rawQuery(
            "SELECT package_name, title, body, posted_at FROM notifications ORDER BY posted_at DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) out += NotificationRow(c.getString(0), c.getString(1), c.getString(2), c.getLong(3))
        }
        return out
    }

    companion object {
        private const val FOURTEEN_DAYS_MS = 14L * 24L * 60L * 60L * 1000L
    }
}

data class MemoryRow(val id: Long, val content: String, val category: String, val source: String, val createdAt: Long, val expiresAt: Long?)
data class ActivityRow(val id: Long, val action: String, val detail: String, val status: String, val createdAt: Long)
data class NotificationRow(val packageName: String, val title: String?, val body: String?, val postedAt: Long)
