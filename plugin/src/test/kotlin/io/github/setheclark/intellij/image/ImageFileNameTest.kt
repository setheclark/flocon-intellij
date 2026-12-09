package io.github.setheclark.intellij.image

import io.kotest.matchers.shouldBe
import org.junit.Test

class ImageFileNameTest {

    @Test
    fun `the name comes from the url path without its query`() {
        imageFileName("https://cdn.example.com/photos/cat.png?width=200#top", "png") shouldBe "cat.png"
    }

    @Test
    fun `the response format wins over a misleading url extension`() {
        imageFileName("https://cdn.example.com/photo.jpg", "webp") shouldBe "photo.webp"
        imageFileName("https://cdn.example.com/photo.php", "jpeg") shouldBe "photo.jpg"
    }

    @Test
    fun `a url without an extension gets the format as its extension`() {
        imageFileName("https://picsum.photos/id/237/400/300", "jpeg") shouldBe "300.jpg"
    }

    @Test
    fun `without a format the url extension is kept and without either there is none`() {
        imageFileName("https://cdn.example.com/cat.GIF", null) shouldBe "cat.gif"
        imageFileName("https://cdn.example.com/cat", null) shouldBe "cat"
    }

    @Test
    fun `a url that ends with a slash is named image`() {
        imageFileName("https://cdn.example.com/", "png") shouldBe "image.png"
    }
}
