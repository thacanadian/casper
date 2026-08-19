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

/**
 * Correction history that never decrypts private fact values. Public values are readable; if
 * either side of the correction is private, both sides stay redacted so History cannot leak them.
 */
fun MindStore.safeRecentCorrections(limit: Int = 50): List<SafeCorrectionRow> {
    val out = mutableListOf<SafeCorrectionRow>()
    readableDatabase.rawQuery(
        """SELECT c.id,c.old_fact_id,c.new_fact_id,c.reason,c.created_at,
                  old.predicate,old.value,new.value,old.sensitive,new.sensitive
           FROM corrections c
           JOIN facts old ON old.id=c.old_fact_id
           JOIN facts new ON new.id=c.new_fact_id
           ORDER BY c.created_at DESC LIMIT ?""".trimIndent(),
        arrayOf(limit.coerceIn(1, 100).toString()),
    ).use { c ->
        while (c.moveToNext()) {
            val privateCorrection = c.getInt(8) != 0 || c.getInt(9) != 0
            out += SafeCorrectionRow(
                id = c.getLong(0),
                oldFactId = c.getLong(1),
                newFactId = c.getLong(2),
                reason = if (c.isNull(3)) null else c.getString(3),
                createdAt = c.getLong(4),
                predicate = c.getString(5),
                oldValue = if (privateCorrection) "•••••••• // ENCRYPTED" else c.getString(6),
                newValue = if (privateCorrection) "•••••••• // ENCRYPTED" else c.getString(7),
                privateCorrection = privateCorrection,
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

data class SafeCorrectionRow(
    val id: Long,
    val oldFactId: Long,
    val newFactId: Long,
    val reason: String?,
    val createdAt: Long,
    val predicate: String,
    val oldValue: String,
    val newValue: String,
    val privateCorrection: Boolean,
)
