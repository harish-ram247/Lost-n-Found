package com.lostnfound.api.photo

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.assertContentEquals
import kotlin.test.assertNull

class LocalDiskPhotoStorageTest {

    @TempDir lateinit var dir: Path

    @Test
    fun `saves, loads and deletes`() {
        val storage = LocalDiskPhotoStorage(dir)
        storage.save("abc/large.jpg", byteArrayOf(1, 2, 3))
        assertContentEquals(byteArrayOf(1, 2, 3), storage.load("abc/large.jpg"))

        storage.delete("abc/large.jpg")
        assertNull(storage.load("abc/large.jpg"))
        storage.delete("abc/large.jpg") // deleting twice is fine
    }

    @Test
    fun `refuses keys that escape the photo folder`() {
        val storage = LocalDiskPhotoStorage(dir.resolve("photos"))
        assertThrows<IllegalArgumentException> { storage.save("../outside.jpg", byteArrayOf(1)) }
        assertThrows<IllegalArgumentException> { storage.load("../../etc/passwd") }
    }
}
