package io.github.setheclark.intellij.image

import io.kotest.matchers.shouldBe
import org.junit.Test

class ImageBytesStoreTest {

    @Test
    fun `the least recently used images are dropped once the limit is exceeded`() {
        val store = ImageBytesStore(maxBytes = 10)
        store.put("a", ByteArray(4))
        store.put("b", ByteArray(4))
        store.get("a") // a is now more recent than b
        store.put("c", ByteArray(4))

        store.get("b") shouldBe null
        store.get("a")?.size shouldBe 4
        store.get("c")?.size shouldBe 4
    }

    @Test
    fun `an image larger than the whole limit is not kept`() {
        val store = ImageBytesStore(maxBytes = 10)
        store.put("big", ByteArray(11))

        store.get("big") shouldBe null
    }

    @Test
    fun `replacing an image does not count it twice`() {
        val store = ImageBytesStore(maxBytes = 10)
        store.put("a", ByteArray(6))
        store.put("a", ByteArray(6))
        store.put("b", ByteArray(4))

        store.get("a")?.size shouldBe 6
        store.get("b")?.size shouldBe 4
    }
}
