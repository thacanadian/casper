package com.casper.ai.mind

/**
 * Returns private-fact metadata without decrypting its value. This lets the user audit/delete
 * encrypted Mind entries without accidentally rendering the secret value into Compose or logs.
 */
fun MindStore.privateFactMetadata(limit: Int = 60): List<PrivateFactMetadata> {
    val out = mutableListOf<PrivateFactMetadata>()
    readableDatabase.rawQuery(
        "SELECT id,subject,predicate,source,created_at,updated_at FROM facts WHERE status='current' AND sensitive=1 ORDER BY updated_at DESC LIMIT ?",
        arrayOf(limit.coerceIn(1, 200).toString()),
    ).use { c ->
        while (c.moveToNext()) {
            out += PrivateFactMetadata(
                id = c.getLong(0),
                subject = c.getString(1),
                predicate = c.getString(2),
                source = c.getString(3),
                createdAt = c.getLong(4),
                updatedAt = c.getLong(5),
            )
        }
    }
    return out
}

data class PrivateFactMetadata(
    val id: Long,
    val subject: String,
    val predicate: String,
    val source: String,
    val createdAt: Long,
    val updatedAt: Long,
)
