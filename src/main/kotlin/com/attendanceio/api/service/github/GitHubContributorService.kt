package com.attendanceio.api.service.github

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import tools.jackson.databind.ObjectMapper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

data class GitHubContributor(
    val login: String,
    /** Path on this backend that serves the cached photo; changes when the photo does. */
    val avatarPath: String,
    /** GitHub's own photo URL, for the app to fall back on if ours fails to load. */
    val githubAvatarUrl: String,
    val profileUrl: String,
    val contributions: Int
)

class GitHubAvatar(val bytes: ByteArray, val contentType: String, val etag: String)

/**
 * The code contributors of the app's two repos, fetched from GitHub by the server and cached, so phones never call
 * GitHub themselves: GitHub allows only 60 unauthenticated calls an hour per IP, and a campus Wi-Fi shares one IP.
 * Photos are cached here too. When GitHub can't be reached, the last good list and photos keep being served.
 */
@Service
class GitHubContributorService(
    private val objectMapper: ObjectMapper,
    @Value("\${app.github.token:}") private val token: String
) {
    private val log = LoggerFactory.getLogger(GitHubContributorService::class.java)
    private val http = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()

    @Volatile private var people: List<GitHubContributor> = emptyList()
    @Volatile private var fetchedAt = 0L
    private val avatars = ConcurrentHashMap<String, GitHubAvatar>()
    private val avatarSources = ConcurrentHashMap<String, String>() // login -> GitHub photo URL
    private val avatarFetched = ConcurrentHashMap<String, String>() // login -> URL the cached photo came from
    private val avatarTriedAt = ConcurrentHashMap<String, Long>()
    private val lock = Any()

    fun contributors(): List<GitHubContributor> {
        if (System.currentTimeMillis() - fetchedAt > LIST_TTL_MS) refresh()
        return people
    }

    fun avatar(login: String): GitHubAvatar? {
        val key = login.lowercase()
        if (avatars[key] == null) {
            contributors() // the first request after a restart may come for a photo
            // A photo that failed during the refresh is retried on demand, at most once a minute per person
            val source = avatarSources[key]
            val now = System.currentTimeMillis()
            if (avatars[key] == null && source != null && now - (avatarTriedAt[key] ?: 0L) > AVATAR_RETRY_MS) {
                avatarTriedAt[key] = now
                cacheAvatar(login, source)
            }
        }
        return avatars[key]
    }

    private fun refresh() = synchronized(lock) {
        if (System.currentTimeMillis() - fetchedAt <= LIST_TTL_MS) return
        try {
            val byLogin = linkedMapOf<String, Triple<String, String, Int>>() // login -> (avatar url, profile, commits)
            for (repo in REPOS) {
                val body = get("https://api.github.com/repos/$repo/contributors?per_page=100", json = true)
                    ?: throw IllegalStateException("GitHub contributors for $repo could not be fetched")
                for (c in objectMapper.readTree(String(body))) {
                    val login = c.path("login").asString()
                    if (c.path("type").asString() != "User" || isHidden(login)) continue
                    val seen = byLogin[login]
                    val commits = c.path("contributions").asInt() + (seen?.third ?: 0)
                    byLogin[login] = Triple(c.path("avatar_url").asString(), c.path("html_url").asString(), commits)
                }
            }
            val list = byLogin.map { (login, v) ->
                cacheAvatar(login, v.first)
                val etag = avatars[login.lowercase()]?.etag ?: "0"
                GitHubContributor(login, "/api/contributors/github/avatar/$login?v=$etag", v.first, v.second, v.third)
            }.sortedByDescending { it.contributions }
            people = list
            log.info("GitHub contributors refreshed: {} people", list.size)
        } catch (e: Exception) {
            log.warn("GitHub contributors refresh failed, keeping the last list ({} people)", people.size, e)
        } finally {
            // Retry a failed refresh sooner than a successful one, but not on every request
            fetchedAt = if (people.isEmpty()) System.currentTimeMillis() - LIST_TTL_MS + RETRY_MS else System.currentTimeMillis()
        }
    }

    private fun cacheAvatar(login: String, url: String) {
        val key = login.lowercase()
        avatarSources[key] = url
        if (avatars[key] != null && avatarFetched[key] == url) return
        val sized = url + (if ('?' in url) "&" else "?") + "s=160"
        val req = HttpRequest.newBuilder(URI.create(sized)).timeout(Duration.ofSeconds(15)).GET().build()
        try {
            val res = http.send(req, HttpResponse.BodyHandlers.ofByteArray())
            if (res.statusCode() != 200) return log.warn("Avatar for {} returned {}", login, res.statusCode())
            val type = res.headers().firstValue("content-type").orElse("image/png")
            avatars[key] = GitHubAvatar(res.body(), type, Integer.toHexString(res.body().contentHashCode()))
            avatarFetched[key] = url
        } catch (e: Exception) {
            log.warn("Avatar for {} could not be fetched", login, e)
        }
    }

    private fun get(url: String, json: Boolean): ByteArray? {
        val req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15)).GET()
            .header("User-Agent", "attendance-io-backend")
        if (json) req.header("Accept", "application/vnd.github+json")
        if (token.isNotBlank()) req.header("Authorization", "Bearer $token")
        val res = http.send(req.build(), HttpResponse.BodyHandlers.ofByteArray())
        if (res.statusCode() != 200) {
            log.warn("GitHub {} returned {}", url, res.statusCode())
            return null
        }
        return res.body()
    }

    companion object {
        val REPOS = listOf("paramsavjani/Attendance_IO_Frontend", "paramsavjani/Attendance_IO_Backend")
        private const val LIST_TTL_MS = 30 * 60_000L
        private const val RETRY_MS = 5 * 60_000L
        private const val AVATAR_RETRY_MS = 60_000L
        private val HIDDEN = setOf("claude", "claude[bot]", "claude-code", "claude-code[bot]", "claude-ai", "anthropic-claude")

        /** Claude's GitHub accounts are AI tooling, not people, so they are never listed. */
        fun isHidden(login: String): Boolean {
            val name = login.lowercase()
            return name in HIDDEN || name.startsWith("claude-") || "anthropic" in name
        }
    }
}
