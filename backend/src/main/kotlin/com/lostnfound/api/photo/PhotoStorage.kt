package com.lostnfound.api.photo

import com.lostnfound.api.config.PhotoProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * Where photo bytes are kept (decision 0013). Code depends on this interface, so moving to
 * object storage (S3, R2) later means writing one new class.
 */
interface PhotoStorage {
    fun save(key: String, bytes: ByteArray)
    fun load(key: String): ByteArray?
    fun delete(key: String)
}

/** Stores photos as files under one folder (a Docker volume in development). */
class LocalDiskPhotoStorage(root: Path) : PhotoStorage {

    private val root: Path = root.toAbsolutePath().normalize()

    override fun save(key: String, bytes: ByteArray) {
        val target = resolve(key)
        Files.createDirectories(target.parent)
        // Write to a temporary file, then rename: a reader never sees a half-written photo
        val tmp = Files.createTempFile(target.parent, ".upload-", ".tmp")
        try {
            Files.write(tmp, bytes)
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(tmp)
        }
    }

    override fun load(key: String): ByteArray? {
        val path = resolve(key)
        return if (Files.isRegularFile(path)) Files.readAllBytes(path) else null
    }

    override fun delete(key: String) {
        Files.deleteIfExists(resolve(key))
    }

    /** Keys are built from UUIDs by our code; this check still refuses anything like "../../etc". */
    private fun resolve(key: String): Path {
        val path = root.resolve(key).normalize()
        require(path.startsWith(root) && path != root) { "Invalid storage key" }
        return path
    }
}

@Configuration
class PhotoStorageConfig {
    @Bean
    fun photoStorage(props: PhotoProperties): PhotoStorage = LocalDiskPhotoStorage(Path.of(props.dir))
}
