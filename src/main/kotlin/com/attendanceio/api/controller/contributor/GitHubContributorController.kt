package com.attendanceio.api.controller.contributor

import com.attendanceio.api.service.github.GitHubContributor
import com.attendanceio.api.service.github.GitHubContributorService
import org.springframework.http.CacheControl
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.concurrent.TimeUnit

/** The app's code contributors and their photos, served from the server's cache of GitHub (public data). */
@RestController
@RequestMapping("/api/contributors/github")
class GitHubContributorController(private val service: GitHubContributorService) {

    @GetMapping
    fun list(): ResponseEntity<List<GitHubContributor>> =
        ResponseEntity.ok().cacheControl(CacheControl.maxAge(10, TimeUnit.MINUTES).cachePublic()).body(service.contributors())

    @GetMapping("/avatar/{login}")
    fun avatar(@PathVariable login: String): ResponseEntity<ByteArray> {
        val photo = service.avatar(login) ?: return ResponseEntity.notFound().build()
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(photo.contentType))
            .cacheControl(CacheControl.maxAge(7, TimeUnit.DAYS).cachePublic())
            .eTag(photo.etag)
            .body(photo.bytes)
    }
}
