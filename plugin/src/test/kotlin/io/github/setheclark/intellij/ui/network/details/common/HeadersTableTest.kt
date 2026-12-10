package io.github.setheclark.intellij.ui.network.details.common

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HeadersTableTest {

    @Test
    fun `a header is copied as one name and value line, with the value untouched`() {
        headerLine("Authorization", "Bearer abc:def") shouldBe "Authorization: Bearer abc:def"
        headerLine("Accept", "text/html, application/json;q=0.9") shouldBe "Accept: text/html, application/json;q=0.9"
        headerLine("X-Empty", "") shouldBe "X-Empty: "
    }

    @Test
    fun `the checkmark shows right away and goes after the flash time`() = runTest {
        val states = mutableListOf<Boolean>()

        val flash = launch { flashCopied { states += it } }
        runCurrent()
        states shouldBe listOf(true)

        advanceTimeBy(COPIED_FLASH_MILLIS - 1)
        runCurrent()
        states shouldBe listOf(true)

        advanceTimeBy(1)
        runCurrent()
        states shouldBe listOf(true, false)
        flash.cancelAndJoin()
        currentTime shouldBe COPIED_FLASH_MILLIS
    }

    @Test
    fun `a flash that is cancelled by a newer click turns the checkmark off first`() = runTest {
        val states = mutableListOf<Boolean>()

        val first = launch { flashCopied { states += it } }
        runCurrent()
        first.cancelAndJoin()

        states shouldBe listOf(true, false)
    }
}
