package com.casper.ai.permissions

sealed interface PermissionDecision {
    data object Allow : PermissionDecision
    data class Confirm(val reason: String) : PermissionDecision
    data class Deny(val reason: String) : PermissionDecision
}
