package com.attendanceio.api.service.github

import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GitHubContributorServiceTest {
    @Test
    fun `Claude accounts are hidden, people are not`() {
        listOf("claude", "Claude[bot]", "claude-code", "claude-something", "anthropic-claude").forEach { assertTrue(GitHubContributorService.isHidden(it), it) }
        listOf("paramsavjani", "divyanshu07-code", "apurvpandita", "claudia").forEach { assertFalse(GitHubContributorService.isHidden(it), it) }
    }
}
