package com.spectreos.admin

import com.spectreos.admin.data.SupportThreadItem

internal enum class Queue(val title: String) {
    Waiting("Needs reply"), Support("All support"), Reports("Reports"), Email("Email changes"), Moments("Moments")
}

internal fun filterThreads(threads: List<SupportThreadItem>, waitingOnly: Boolean, query: String): List<SupportThreadItem> {
    val term = query.trim().removePrefix("@")
    return threads.filter { thread ->
        (!waitingOnly || !thread.lastFromAdmin) && (term.isBlank() ||
            thread.username.contains(term, true) || thread.displayName.contains(term, true) ||
            thread.lastMessage.contains(term, true))
    }.sortedBy { it.lastFromAdmin }
}

internal suspend fun suspendAndResolve(suspendUser: suspend () -> Result<Unit>, resolve: suspend () -> Result<Unit>): String {
    if (suspendUser().isFailure) return "Could not suspend this user. The report is still open."
    if (resolve().isFailure) return "User suspended. The report could not be closed."
    return "User suspended and report resolved."
}
