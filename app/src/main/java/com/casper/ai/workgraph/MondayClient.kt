package com.casper.ai.workgraph

import com.casper.ai.security.SecretStore
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

class MondayClient(private val secrets: SecretStore) {
    fun isConfigured(): Boolean = secrets.has(SecretStore.MONDAY_API_TOKEN)
    fun saveToken(token: String) = secrets.put(SecretStore.MONDAY_API_TOKEN, token.trim())
    fun removeToken() = secrets.remove(SecretStore.MONDAY_API_TOKEN)

    fun status(): Result<String> = runCatching {
        val data = query("query { me { id name email } }")
        val me = data.optJSONObject("me") ?: error("Monday returned no account profile.")
        "Monday connected as ${me.optString("name").ifBlank { me.optString("email") }} (user ${me.optString("id")})."
    }

    fun boards(limit: Int = 25): Result<String> = runCatching {
        val safe = limit.coerceIn(1, 50)
        val data = query("query (${'$'}limit: Int!) { boards(limit: ${'$'}limit, order_by: used_at) { id name state board_kind description } }", JSONObject().put("limit", safe))
        val rows = data.optJSONArray("boards") ?: JSONArray()
        if (rows.length() == 0) return@runCatching "No Monday boards were returned."
        buildList {
            for (i in 0 until rows.length()) {
                val board = rows.optJSONObject(i) ?: continue
                add("[BOARD ${i + 1}] ${board.optString("name")}\nBoard ID: ${board.optString("id")}\nKind: ${board.optString("board_kind")} · State: ${board.optString("state")}")
            }
        }.joinToString("\n\n")
    }

    /**
     * CASPER should inspect board structure before making mutations so it knows real group
     * and column IDs instead of hallucinating schema.
     */
    fun boardInfo(boardId: Long, itemLimit: Int = 20): Result<String> = runCatching {
        require(boardId > 0) { "Monday board ID is required." }
        val safe = itemLimit.coerceIn(1, 50)
        val document = """
            query (${'$'}ids: [ID!], ${'$'}limit: Int!) {
              boards(ids: ${'$'}ids) {
                id name description board_kind state
                groups { id title }
                columns { id title type settings_str }
                items_page(limit: ${'$'}limit) {
                  items { id name group { id title } column_values { id text type } }
                }
              }
            }
        """.trimIndent()
        val vars = JSONObject().put("ids", JSONArray().put(boardId.toString())).put("limit", safe)
        val board = query(document, vars).optJSONArray("boards")?.optJSONObject(0)
            ?: return@runCatching "Monday board $boardId was not found or is not accessible."
        formatBoard(board)
    }

    fun items(boardId: Long, limit: Int = 40): Result<String> = runCatching {
        require(boardId > 0) { "Monday board ID is required." }
        val safe = limit.coerceIn(1, 100)
        val document = """
            query (${'$'}ids: [ID!], ${'$'}limit: Int!) {
              boards(ids: ${'$'}ids) {
                id name
                items_page(limit: ${'$'}limit) {
                  items { id name group { id title } column_values { id text type } }
                }
              }
            }
        """.trimIndent()
        val vars = JSONObject().put("ids", JSONArray().put(boardId.toString())).put("limit", safe)
        val board = query(document, vars).optJSONArray("boards")?.optJSONObject(0)
            ?: return@runCatching "Monday board $boardId was not found."
        val items = board.optJSONObject("items_page")?.optJSONArray("items") ?: JSONArray()
        if (items.length() == 0) return@runCatching "No items returned from ${board.optString("name")}."
        formatItems(items)
    }

    fun createItem(boardId: Long, itemName: String, groupId: String = "", columnValuesJson: String = ""): Result<String> = runCatching {
        require(boardId > 0) { "Monday board ID is required." }
        require(itemName.isNotBlank()) { "Monday item name is required." }
        val document = """
            mutation (${'$'}board: ID!, ${'$'}name: String!, ${'$'}group: String, ${'$'}columns: JSON) {
              create_item(board_id: ${'$'}board, item_name: ${'$'}name, group_id: ${'$'}group, column_values: ${'$'}columns) { id name }
            }
        """.trimIndent()
        val vars = JSONObject()
            .put("board", boardId.toString())
            .put("name", itemName.trim())
            .put("group", groupId.trim().ifBlank { JSONObject.NULL })
            .put("columns", normalizeColumns(columnValuesJson))
        val item = query(document, vars).optJSONObject("create_item") ?: error("Monday did not return the new item.")
        "Monday item created: ${item.optString("name")}\nItem ID: ${item.optString("id")}"
    }

    fun updateItem(boardId: Long, itemId: Long, columnValuesJson: String): Result<String> = runCatching {
        require(boardId > 0 && itemId > 0) { "Monday board ID and item ID are required." }
        require(columnValuesJson.isNotBlank()) { "Column values JSON is required." }
        val document = """
            mutation (${'$'}board: ID!, ${'$'}item: ID!, ${'$'}columns: JSON!) {
              change_multiple_column_values(board_id: ${'$'}board, item_id: ${'$'}item, column_values: ${'$'}columns) { id name }
            }
        """.trimIndent()
        val vars = JSONObject()
            .put("board", boardId.toString())
            .put("item", itemId.toString())
            .put("columns", normalizeColumns(columnValuesJson))
        val item = query(document, vars).optJSONObject("change_multiple_column_values") ?: error("Monday did not return the updated item.")
        "Monday item updated: ${item.optString("name")} (item ${item.optString("id")})."
    }

    private fun formatBoard(board: JSONObject): String = buildString {
        append("MONDAY BOARD\n${board.optString("name")}\nBoard ID: ${board.optString("id")}\n")
        board.optString("description").takeIf(String::isNotBlank)?.let { append("Description: ${it.take(500)}\n") }
        append("\nGROUPS\n")
        val groups = board.optJSONArray("groups") ?: JSONArray()
        for (i in 0 until groups.length()) {
            val group = groups.optJSONObject(i) ?: continue
            append("- ${group.optString("title")} · group_id=${group.optString("id")}\n")
        }
        append("\nCOLUMNS\n")
        val columns = board.optJSONArray("columns") ?: JSONArray()
        for (i in 0 until columns.length()) {
            val column = columns.optJSONObject(i) ?: continue
            append("- ${column.optString("title")} · id=${column.optString("id")} · type=${column.optString("type")}\n")
        }
        val items = board.optJSONObject("items_page")?.optJSONArray("items") ?: JSONArray()
        append("\nITEM SAMPLE\n")
        append(if (items.length() == 0) "No items returned." else formatItems(items))
    }.trim()

    private fun formatItems(items: JSONArray): String = buildList {
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            add(buildString {
                append("[ITEM ${i + 1}] ${item.optString("name")}\nItem ID: ${item.optString("id")}")
                item.optJSONObject("group")?.let { group -> append("\nGroup: ${group.optString("title")} (${group.optString("id")})") }
                val values = item.optJSONArray("column_values") ?: JSONArray()
                val visible = mutableListOf<String>()
                for (j in 0 until values.length()) {
                    val value = values.optJSONObject(j) ?: continue
                    val text = value.optString("text").trim()
                    if (text.isNotBlank()) visible += "${value.optString("id")}=$text"
                }
                if (visible.isNotEmpty()) append("\nValues: ${visible.joinToString(" · ").take(1600)}")
            })
        }
    }.joinToString("\n\n")

    private fun normalizeColumns(raw: String): Any {
        if (raw.isBlank()) return JSONObject.NULL
        val objectValue = JSONObject(raw)
        // Monday's JSON scalar is accepted as a serialized JSON object in GraphQL variables.
        return objectValue.toString()
    }

    private fun query(document: String, variables: JSONObject = JSONObject()): JSONObject {
        val token = secrets.get(SecretStore.MONDAY_API_TOKEN)
            ?: error("Monday is not configured. Add a Monday API token in CASPER Settings → Work Graph.")
        val payload = JSONObject().put("query", document).put("variables", variables).toString()
        val connection = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 30_000
            doOutput = true
            setRequestProperty("Authorization", token)
            setRequestProperty("API-Version", API_VERSION)
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "CASPER-Android/0.5")
        }
        try {
            connection.outputStream.use { it.write(payload.toByteArray(StandardCharsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            check(status in 200..299) { "Monday returned HTTP $status: ${body.take(500)}" }
            val root = JSONObject(body)
            val errors = root.optJSONArray("errors")
            if (errors != null && errors.length() > 0) {
                val messages = buildList {
                    for (i in 0 until errors.length()) errors.optJSONObject(i)?.optString("message")?.takeIf(String::isNotBlank)?.let(::add)
                }
                error("Monday GraphQL error: ${messages.joinToString(" | ").take(700)}")
            }
            return root.optJSONObject("data") ?: JSONObject()
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val ENDPOINT = "https://api.monday.com/v2"
        private const val API_VERSION = "2026-07"
    }
}
