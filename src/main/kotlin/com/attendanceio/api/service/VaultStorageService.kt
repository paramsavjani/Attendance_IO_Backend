package com.attendanceio.api.service

import com.attendanceio.api.config.StorageProperties
import io.minio.GetObjectArgs
import io.minio.GetObjectResponse
import io.minio.MinioClient
import io.minio.PutObjectArgs
import io.minio.RemoveObjectArgs
import io.minio.errors.ErrorResponseException
import org.springframework.stereotype.Service
import java.io.InputStream

/** Acad Vault PDFs in the private MinIO bucket, under `vault/<uuid>.pdf`. Callers check who may read one first. */
@Service
class VaultStorageService(private val properties: StorageProperties) {
    companion object {
        private const val PREFIX = "vault/"
    }

    private val client: MinioClient? by lazy {
        if (!properties.enabled) return@lazy null
        MinioClient.builder().endpoint(properties.endpoint).credentials(properties.accessKey, properties.secretKey).build()
    }

    val enabled: Boolean get() = properties.enabled

    fun save(key: String, content: InputStream, size: Long) {
        val minio = client ?: throw IllegalStateException("File storage is not configured")
        minio.putObject(
            PutObjectArgs.builder().bucket(properties.bucket).`object`(PREFIX + key)
                .stream(content, size, -1).contentType("application/pdf").build()
        )
    }

    /** The file as a stream the caller must close, or null when storage is off or the file is gone. */
    fun open(key: String): GetObjectResponse? {
        val minio = client ?: return null
        return try {
            minio.getObject(GetObjectArgs.builder().bucket(properties.bucket).`object`(PREFIX + key).build())
        } catch (e: ErrorResponseException) {
            if (e.errorResponse().code() == "NoSuchKey") null else throw e
        }
    }

    fun delete(key: String) {
        client?.removeObject(RemoveObjectArgs.builder().bucket(properties.bucket).`object`(PREFIX + key).build())
    }
}
