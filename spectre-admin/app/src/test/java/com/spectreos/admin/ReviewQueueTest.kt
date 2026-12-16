package com.spectreos.admin

import com.spectreos.admin.data.SupportThreadItem
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ReviewQueueTest {
    private val waiting = SupportThreadItem("1", "kay", "K M", "Profile issue", false, "", 3)
    private val replied = SupportThreadItem("2", "sam", "Sam", "Done", true, "", 2)
    private val threads = listOf(replied, waiting)

    @Test fun pendingThreadsComeFirst() {
        assertEquals(listOf(waiting, replied), filterThreads(threads, false, ""))
        assertEquals(listOf(waiting), filterThreads(threads, true, ""))
        assertEquals(emptyList<SupportThreadItem>(), filterThreads(threads, true, "Sam"))
    }

    @Test fun searchChecksUsernameNameAndPreview() {
        for (term in listOf(" @KAY ", "K M", "profile")) {
            assertEquals(listOf(waiting), filterThreads(threads, false, term))
        }
    }

    @Test fun failedSuspensionNeverClosesReport() = runBlocking {
        val status = suspendAndResolve({ Result.failure(Exception()) }, { error("Report must stay open") })
        assertTrue(status.contains("still open"))
    }

    @Test fun failedResolutionIsReportedSeparately() = runBlocking {
        val status = suspendAndResolve({ Result.success(Unit) }, { Result.failure(Exception()) })
        assertTrue(status.contains("could not be closed"))
    }

    @Test fun successfulResolutionFollowsSuspension() = runBlocking {
        val calls = mutableListOf<String>()
        suspendAndResolve({ calls.add("suspend"); Result.success(Unit) }, { calls.add("resolve"); Result.success(Unit) })
        assertEquals(listOf("suspend", "resolve"), calls)
    }
}
