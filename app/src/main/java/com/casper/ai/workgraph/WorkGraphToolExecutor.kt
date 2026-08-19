package com.casper.ai.workgraph

import com.casper.ai.security.SecretStore
import com.casper.ai.tools.ToolCall
import com.casper.ai.tools.ToolResult

class WorkGraphToolExecutor(secrets: SecretStore) {
    private val monday = MondayClient(secrets)
    private val github = GitHubClient(secrets)

    fun execute(call: ToolCall): ToolResult? = when (call.name) {
        "monday.status" -> fromResult(monday.status())
        "monday.boards" -> fromResult(monday.boards(call.arguments["limit"]?.toIntOrNull() ?: 25))
        "monday.board_info" -> {
            val boardId = call.arguments["board_id"]?.toLongOrNull()
                ?: return ToolResult(false, "Monday board_id is required.")
            fromResult(monday.boardInfo(boardId, call.arguments["item_limit"]?.toIntOrNull() ?: 20))
        }
        "monday.items" -> {
            val boardId = call.arguments["board_id"]?.toLongOrNull()
                ?: return ToolResult(false, "Monday board_id is required.")
            fromResult(monday.items(boardId, call.arguments["limit"]?.toIntOrNull() ?: 40))
        }
        "monday.create_item" -> {
            val boardId = call.arguments["board_id"]?.toLongOrNull()
                ?: return ToolResult(false, "Monday board_id is required.")
            fromResult(
                monday.createItem(
                    boardId = boardId,
                    itemName = call.arguments["name"].orEmpty(),
                    groupId = call.arguments["group_id"].orEmpty(),
                    columnValuesJson = call.arguments["column_values_json"].orEmpty(),
                )
            )
        }
        "monday.update_item" -> {
            val boardId = call.arguments["board_id"]?.toLongOrNull()
                ?: return ToolResult(false, "Monday board_id is required.")
            val itemId = call.arguments["item_id"]?.toLongOrNull()
                ?: return ToolResult(false, "Monday item_id is required.")
            fromResult(monday.updateItem(boardId, itemId, call.arguments["column_values_json"].orEmpty()))
        }
        "github.status" -> fromResult(github.status())
        "github.repos" -> fromResult(github.repositories(call.arguments["limit"]?.toIntOrNull() ?: 30))
        "github.issues" -> fromResult(
            github.issues(
                repository = call.arguments["repository"].orEmpty(),
                state = call.arguments["state"].orEmpty().ifBlank { "open" },
                limit = call.arguments["limit"]?.toIntOrNull() ?: 30,
            )
        )
        "github.file" -> fromResult(
            github.readFile(
                repository = call.arguments["repository"].orEmpty(),
                path = call.arguments["path"].orEmpty(),
                ref = call.arguments["ref"].orEmpty(),
            )
        )
        "github.workflows" -> fromResult(
            github.workflowRuns(
                repository = call.arguments["repository"].orEmpty(),
                limit = call.arguments["limit"]?.toIntOrNull() ?: 15,
            )
        )
        "github.create_issue" -> fromResult(
            github.createIssue(
                repository = call.arguments["repository"].orEmpty(),
                title = call.arguments["title"].orEmpty(),
                body = call.arguments["body"].orEmpty(),
            )
        )
        "github.comment" -> {
            val number = call.arguments["number"]?.toIntOrNull()
                ?: return ToolResult(false, "GitHub issue/PR number is required.")
            fromResult(
                github.commentIssue(
                    repository = call.arguments["repository"].orEmpty(),
                    issueNumber = number,
                    body = call.arguments["body"].orEmpty(),
                )
            )
        }
        else -> null
    }

    private fun fromResult(result: Result<String>): ToolResult = result.fold(
        onSuccess = { ToolResult(true, it) },
        onFailure = { ToolResult(false, it.message ?: "Work Graph operation failed.") },
    )
}
