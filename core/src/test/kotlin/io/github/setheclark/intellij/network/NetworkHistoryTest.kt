package io.github.setheclark.intellij.network

import com.flocon.data.remote.models.FloconIncomingMessageDataModel
import io.github.openflocon.domain.Protocol
import io.github.openflocon.domain.common.DispatcherProvider
import io.github.openflocon.domain.device.models.DeviceIdAndPackageNameDomainModel
import io.github.openflocon.domain.messages.models.FloconIncomingMessageDomainModel
import io.github.setheclark.intellij.domain.models.NetworkFilter
import io.github.setheclark.intellij.fakes.FakeNetworkStorageSettingsProvider
import io.github.setheclark.intellij.fakes.FakeServer
import io.github.setheclark.intellij.flocon.messages.MessageRemoteDataSourceImpl
import io.github.setheclark.intellij.flocon.network.BodyContent
import io.github.setheclark.intellij.flocon.network.ImageMetadata
import io.github.setheclark.intellij.flocon.network.NetworkCallCategory
import io.github.setheclark.intellij.flocon.network.NetworkCallEntity
import io.github.setheclark.intellij.flocon.network.NetworkMessageMapper
import io.github.setheclark.intellij.flocon.network.NetworkRepositoryImpl
import io.github.setheclark.intellij.flocon.network.NetworkResponse
import io.github.setheclark.intellij.flocon.network.category
import io.github.setheclark.intellij.server.MessageServerStatusDataSource
import io.github.setheclark.intellij.settings.NetworkStorageSettings
import io.github.setheclark.intellij.ui.network.usecase.ObserveFilteredNetworkRequestsUseCase
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.sql.DriverManager

/**
 * Network history through the fake server, on a real SQLite file with the real driver.
 * A "restart" is a new [Harness] on the same database file.
 */
class NetworkHistoryTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val harnesses = mutableListOf<Harness>()

    private val databaseFile: File get() = File(tmp.root, "history/network-history.db")

    @After
    fun tearDown() {
        harnesses.forEach { it.close() }
    }

    private fun harness(file: File = databaseFile, settings: NetworkStorageSettings = NetworkStorageSettings()) =
        Harness(file, settings).also { harnesses += it }

    private fun unopenableFile() = File(tmp.newFile("blocker"), "network-history.db")

    @Test
    fun `calls and bodies are still present after a restart`() = runBlocking<Unit> {
        val first = harness()
        first.sendCall("call-1", appInstance = 1, requestBody = """{"q":1}""", responseBody = """{"ok":true}""")
        first.awaitSession { it.singleOrNull()?.response != null }
        first.close()

        val second = harness()
        second.status.mode.value shouldBe NetworkHistoryMode.Persistent

        val calls = second.awaitSession { it.isNotEmpty() }
        calls.single().callId shouldBe "call-1"
        val stored = second.dataSource.getByCallId("call-1")!!
        stored.request.body shouldBe """{"q":1}"""
        stored.request.headers shouldBe mapOf("Accept" to "application/json")
        stored.response.shouldBeInstanceOf<NetworkResponse.Success>().apply {
            body shouldBe """{"ok":true}"""
            statusCode shouldBe 200
            contentType shouldBe "application/json"
        }
    }

    @Test
    fun `a new app session keeps the previous session and lists only the new one`() = runBlocking<Unit> {
        val first = harness()
        first.sendCall("old-1", appInstance = 1)
        first.sendCall("old-2", appInstance = 1)
        first.awaitSession { it.size == 2 }
        first.close()

        val second = harness()
        second.sendCall("new-1", appInstance = 2)

        second.awaitSession { it.map(NetworkCallEntity::callId) == listOf("new-1") }
        second.dataSource.observeCurrentAppInstance(DEVICE, PACKAGE).first { it == "2" }
        second.dataSource.getByCallId("old-1")!!.appInstance shouldBe "1"
        second.dataSource.getByCallId("old-2")!!.appInstance shouldBe "1"
    }

    @Test
    fun `sessions of other devices and apps do not leak into the list`() = runBlocking<Unit> {
        val h = harness()
        h.sendCall("mine", appInstance = 1)
        h.sendCall("other-device", appInstance = 1, deviceId = "device-2")
        h.sendCall("other-app", appInstance = 1, packageName = "com.other")

        h.awaitSession { it.map(NetworkCallEntity::callId) == listOf("mine") }
    }

    @Test
    fun `a body larger than one megabyte is stored in full`() = runBlocking<Unit> {
        val body = buildString {
            repeat(300_000) { append("line-").append(it).append('\n') }
        }
        (body.length > 3 * 1024 * 1024) shouldBe true

        val h = harness()
        h.sendCall("big", appInstance = 1, responseBody = body)
        h.awaitSession { it.singleOrNull()?.response != null }

        val stored = h.dataSource.getByCallId("big")!!
        stored.response.shouldBeInstanceOf<NetworkResponse.Success>().body shouldBe body
    }

    @Test
    fun `live updates arrive as calls and responses come in`() = runBlocking<Unit> {
        val h = harness()

        h.sendCall("call-1", appInstance = 1, withResponse = false)
        val pending = h.awaitSession { it.size == 1 }
        pending.single().response shouldBe null

        h.sendResponse("call-1", responseBody = "done")
        val answered = h.awaitSession { it.singleOrNull()?.response != null }
        answered.single().response.shouldBeInstanceOf<NetworkResponse.Success>()

        h.sendCall("call-2", appInstance = 1, withResponse = false)
        h.awaitSession { it.size == 2 }.map { it.callId } shouldBe listOf("call-1", "call-2")
    }

    @Test
    fun `neither lists nor observed calls carry bodies`() = runBlocking<Unit> {
        val h = harness()
        h.sendCall("call-1", appInstance = 1, requestBody = "req", responseBody = "res")
        val listed = h.awaitSession { it.singleOrNull()?.response != null }.single()

        listed.request.body shouldBe null
        listed.response.shouldBeInstanceOf<NetworkResponse.Success>().body shouldBe null

        val observed = h.repository.observeCall("call-1").first { it?.response != null }!!
        observed.request.body shouldBe null
        observed.response.shouldBeInstanceOf<NetworkResponse.Success>().body shouldBe null
    }

    @Test
    fun `a body is loaded in full on demand`() = runBlocking<Unit> {
        val h = harness()
        val big = "x".repeat(3 * 1024 * 1024)
        h.sendCall("call-1", appInstance = 1, requestBody = "req", responseBody = big)
        h.awaitSession { it.singleOrNull()?.response != null }

        h.repository.getBody("call-1", BodyType.REQUEST) shouldBe BodyContent.Present("req")
        h.repository.getBody("call-1", BodyType.RESPONSE) shouldBe BodyContent.Present(big)
    }

    @Test
    fun `a call without a body reports empty and a removed call reports purged`() = runBlocking<Unit> {
        val h = harness()
        h.sendCall("call-1", appInstance = 1, requestBody = null, responseBody = "res")
        h.awaitSession { it.singleOrNull()?.response != null }

        h.repository.getBody("call-1", BodyType.REQUEST) shouldBe BodyContent.Empty
        h.repository.getBody("call-1", BodyType.RESPONSE) shouldBe BodyContent.Present("res")

        h.dataSource.deleteByCallId("call-1")
        h.repository.getBody("call-1", BodyType.RESPONSE) shouldBe BodyContent.Purged
        h.repository.getBody("unknown", BodyType.REQUEST) shouldBe BodyContent.Purged
    }

    @Test
    fun `which bodies exist is answered without loading them`() = runBlocking<Unit> {
        val persistent = harness()
        persistent.sendCall("req-only", appInstance = 1, requestBody = "req", responseBody = null)
        persistent.sendCall("res-only", appInstance = 1, requestBody = null, responseBody = "res")
        persistent.sendCall("both", appInstance = 1, requestBody = "req", responseBody = "res")
        persistent.awaitSession { it.size == 3 && it.all { c -> c.response != null } }

        persistent.repository.getBodyTypes("req-only") shouldBe setOf(BodyType.REQUEST)
        persistent.repository.getBodyTypes("res-only") shouldBe setOf(BodyType.RESPONSE)
        persistent.repository.getBodyTypes("both") shouldBe setOf(BodyType.REQUEST, BodyType.RESPONSE)
        persistent.repository.getBodyTypes("unknown") shouldBe emptySet()

        val memory = harness(unopenableFile())
        memory.sendCall("req-only", appInstance = 1, requestBody = "req", responseBody = null)
        memory.awaitSession { it.singleOrNull()?.response != null }
        memory.repository.getBodyTypes("req-only") shouldBe setOf(BodyType.REQUEST)
    }

    @Test
    fun `memory-only history loads bodies on demand too`() = runBlocking<Unit> {
        val h = harness(unopenableFile())
        h.sendCall("call-1", appInstance = 1, requestBody = "req", responseBody = "res")
        h.awaitSession { it.singleOrNull()?.response != null }

        h.repository.getBody("call-1", BodyType.REQUEST) shouldBe BodyContent.Present("req")
        h.repository.getBody("call-1", BodyType.RESPONSE) shouldBe BodyContent.Present("res")
        h.repository.getBody("gone", BodyType.RESPONSE) shouldBe BodyContent.Purged
    }

    @Test
    fun `searching finds calls by request or response body in the current session only`() = runBlocking<Unit> {
        val h = harness()
        h.sendCall("old", appInstance = 1, requestBody = "Needle in the old session", responseBody = "x")
        h.sendCall("req", appInstance = 2, requestBody = """{"q":"Needle"}""", responseBody = "x")
        h.sendCall("res", appInstance = 2, requestBody = "x", responseBody = "a NEEDLE here")
        h.sendCall("none", appInstance = 2, requestBody = "x", responseBody = "x")
        h.sendCall("other-app", appInstance = 2, packageName = "com.other", requestBody = "needle")
        h.awaitSession { it.map(NetworkCallEntity::callId).containsAll(listOf("req", "res", "none")) && it.all { c -> c.response != null } }

        h.search("needle") shouldBe listOf("req", "res")
        h.search("absent") shouldBe emptyList()
    }

    @Test
    fun `memory-only history is searchable by body too`() = runBlocking<Unit> {
        val h = harness(unopenableFile())
        h.sendCall("req", appInstance = 1, requestBody = "Needle", responseBody = "x")
        h.sendCall("none", appInstance = 1, requestBody = "x", responseBody = "x")
        h.awaitSession { it.size == 2 && it.all { c -> c.response != null } }

        h.search("needle") shouldBe listOf("req")
    }

    @Test
    fun `an image flag and its metadata survive a restart and put the call in the images category`() = runBlocking<Unit> {
        val first = harness()
        first.sendCall("pic", appInstance = 1, isImage = true)
        first.sendCall("api", appInstance = 1)
        first.awaitSession { it.size == 2 && it.all { c -> c.response != null } }
        val metadata = ImageMetadata(width = 640, height = 480, sizeBytes = 51_200, format = "webp")
        first.repository.saveImageMetadata("pic", metadata)
        first.repository.saveImageMetadata("api", metadata) // not an image call: nothing to describe
        first.repository.saveImageMetadata("unknown", metadata)
        first.close()

        val second = harness()
        val calls = second.awaitSession { it.size == 2 }.associateBy { it.callId }

        calls.getValue("pic").category shouldBe NetworkCallCategory.IMAGES
        calls.getValue("pic").response.shouldBeInstanceOf<NetworkResponse.Success>().apply {
            isImage shouldBe true
            imageMetadata shouldBe metadata
        }
        calls.getValue("api").category shouldBe NetworkCallCategory.HTTP
        calls.getValue("api").response.shouldBeInstanceOf<NetworkResponse.Success>().apply {
            isImage shouldBe false
            imageMetadata shouldBe null
        }
    }

    @Test
    fun `memory-only history keeps image metadata too`() = runBlocking<Unit> {
        val h = harness(unopenableFile())
        h.sendCall("pic", appInstance = 1, isImage = true)
        h.awaitSession { it.singleOrNull()?.response != null }
        val metadata = ImageMetadata(width = 64, height = 32, sizeBytes = 1_024, format = "png")

        h.repository.saveImageMetadata("pic", metadata)
        h.repository.saveImageMetadata("unknown", metadata)

        h.awaitSession { (it.single().response as? NetworkResponse.Success)?.imageMetadata == metadata }
    }

    @Test
    fun `hiding a category removes its calls from the list and showing it brings them back`() = runBlocking<Unit> {
        val h = harness()
        h.sendCall("pic", appInstance = 1, isImage = true)
        h.sendCall("api", appInstance = 1)
        h.awaitSession { it.size == 2 && it.all { c -> c.response != null } }

        h.list(NetworkFilter()).toSet() shouldBe setOf("pic", "api")
        h.list(NetworkFilter().toggleCategory(NetworkCallCategory.IMAGES)) shouldBe listOf("api")
        h.list(NetworkFilter().toggleCategory(NetworkCallCategory.HTTP)) shouldBe listOf("pic")
        h.list(NetworkFilter().toggleCategory(NetworkCallCategory.IMAGES).toggleCategory(NetworkCallCategory.IMAGES))
            .toSet() shouldBe setOf("pic", "api")
    }

    @Test
    fun `memory-only history keeps the image flag too`() = runBlocking<Unit> {
        val h = harness(unopenableFile())
        h.sendCall("pic", appInstance = 1, isImage = true)
        h.awaitSession { it.singleOrNull()?.response != null }

        h.list(NetworkFilter().toggleCategory(NetworkCallCategory.IMAGES)) shouldBe emptyList()
        h.list(NetworkFilter()) shouldBe listOf("pic")
    }

    @Test
    fun `the last shown category cannot be hidden`() {
        val onlyImages = NetworkCallCategory.entries
            .filter { it != NetworkCallCategory.IMAGES }
            .fold(NetworkFilter()) { filter, category -> filter.toggleCategory(category) }

        onlyImages.hiddenCategories shouldBe NetworkCallCategory.entries.toSet() - NetworkCallCategory.IMAGES
        onlyImages.toggleCategory(NetworkCallCategory.IMAGES) shouldBe onlyImages
    }

    @Test
    fun `deleting a call deletes its bodies`() = runBlocking<Unit> {
        val h = harness()
        h.sendCall("call-1", appInstance = 1, requestBody = "req", responseBody = "res")
        h.sendCall("call-2", appInstance = 1, requestBody = "req", responseBody = "res")
        h.awaitSession { it.size == 2 && it.all { call -> call.response != null } }
        bodyCount() shouldBe 4

        h.dataSource.deleteByCallId("call-1")
        bodyCount() shouldBe 2
        h.dataSource.getByCallId("call-1") shouldBe null

        h.dataSource.deleteByDeviceAndPackage(DEVICE, PACKAGE)
        bodyCount() shouldBe 0
    }

    @Test
    fun `a corrupt database is recreated`() = runBlocking<Unit> {
        databaseFile.parentFile.mkdirs()
        databaseFile.writeText("this is not a sqlite database ".repeat(500))

        val h = harness()
        h.status.mode.value shouldBe NetworkHistoryMode.Persistent

        h.sendCall("call-1", appInstance = 1)
        h.awaitSession { it.size == 1 }
    }

    @Test
    fun `a schema version mismatch recreates the database`() = runBlocking<Unit> {
        val first = harness()
        first.sendCall("call-1", appInstance = 1)
        first.awaitSession { it.size == 1 }
        first.close()
        setUserVersion(99)

        val second = harness()
        second.status.mode.value shouldBe NetworkHistoryMode.Persistent
        second.dataSource.getByCallId("call-1") shouldBe null

        second.sendCall("call-2", appInstance = 1)
        second.awaitSession { it.map(NetworkCallEntity::callId) == listOf("call-2") }
    }

    @Test
    fun `a database that cannot be opened falls back to memory-only history`() = runBlocking<Unit> {
        // The database directory's parent is a regular file, so neither opening nor recreating can succeed.
        val h = harness(unopenableFile())

        h.status.mode.value shouldBe NetworkHistoryMode.MemoryOnly

        h.sendCall("call-1", appInstance = 1, requestBody = "req", responseBody = "res")
        h.awaitSession { it.singleOrNull()?.response != null }
        h.dataSource.getByCallId("call-1")!!.request.body shouldBe "req"
    }

    @Test
    fun `memory-only history keeps its fixed limits`() = runBlocking<Unit> {
        val h = harness(unopenableFile())

        repeat(1_005) { h.sendCall("call-$it", appInstance = 1, withResponse = false) }
        val calls = h.awaitSession { it.lastOrNull()?.callId == "call-1004" }

        calls shouldHaveSize 1_000
        calls.first().callId shouldBe "call-5"

        val tooBig = "x".repeat(2 * 1024 * 1024)
        h.sendCall("big", appInstance = 1, responseBody = tooBig)
        h.awaitSession { it.lastOrNull()?.callId == "big" && it.last().response != null }
        val stored = h.dataSource.getByCallId("big")!!.response.shouldBeInstanceOf<NetworkResponse.Success>()
        (stored.body!!.length < tooBig.length) shouldBe true
    }

    @Test
    fun `memory-only history keeps the previous session and lists only the new one`() = runBlocking<Unit> {
        val h = harness(unopenableFile())
        h.sendCall("old", appInstance = 1)
        h.sendCall("new", appInstance = 2)

        h.awaitSession { it.map(NetworkCallEntity::callId) == listOf("new") }
        h.dataSource.getByCallId("old")!!.appInstance shouldBe "1"
    }

    @Test
    fun `clearing history empties the current session and later calls appear normally`() = runBlocking<Unit> {
        val h = harness()
        h.sendCall("old-1", appInstance = 1, startTime = 10)
        h.sendCall("old-2", appInstance = 1, startTime = 20)
        h.awaitSession { it.size == 2 }

        h.repository.clearHistory(DEVICE, PACKAGE)
        h.awaitSession { it.isEmpty() }

        h.sendCall("new-1", appInstance = 1, startTime = 30)
        h.awaitSession { it.map(NetworkCallEntity::callId) == listOf("new-1") }
    }

    @Test
    fun `a call that started before the clear stays hidden when it arrives after it`() = runBlocking<Unit> {
        val h = harness()
        h.sendCall("old", appInstance = 1, startTime = 20)
        h.awaitSession { it.size == 1 }
        h.repository.clearHistory(DEVICE, PACKAGE)
        h.awaitSession { it.isEmpty() }

        h.sendCall("late", appInstance = 1, startTime = 15)
        h.sendCall("after", appInstance = 1, startTime = 21)

        h.awaitSession { it.map(NetworkCallEntity::callId) == listOf("after") }
    }

    @Test
    fun `clearing history keeps the stored calls and bodies and leaves other sessions devices and apps alone`() = runBlocking<Unit> {
        val h = harness()
        h.sendCall("earlier-session", appInstance = 1, startTime = 10)
        h.sendCall("mine", appInstance = 2, startTime = 20, requestBody = "req", responseBody = "res")
        h.sendCall("other-device", appInstance = 2, startTime = 20, deviceId = "device-2")
        h.sendCall("other-app", appInstance = 2, startTime = 20, packageName = "com.other")
        h.awaitSession { it.map(NetworkCallEntity::callId) == listOf("mine") }

        h.repository.clearHistory(DEVICE, PACKAGE)
        h.awaitSession { it.isEmpty() }

        h.repository.observeCalls("device-2", PACKAGE).first { it.map(NetworkCallEntity::callId) == listOf("other-device") }
        h.repository.observeCalls(DEVICE, "com.other").first { it.map(NetworkCallEntity::callId) == listOf("other-app") }
        h.dataSource.getByCallId("earlier-session")!!.appInstance shouldBe "1"
        h.dataSource.getByCallId("mine")!!.request.body shouldBe "req"
        bodyCount() shouldBe 2
    }

    @Test
    fun `a cleared session stays cleared after a restart and its new calls still appear`() = runBlocking<Unit> {
        val first = harness()
        first.sendCall("old", appInstance = 1, startTime = 10)
        first.awaitSession { it.size == 1 }
        first.repository.clearHistory(DEVICE, PACKAGE)
        first.awaitSession { it.isEmpty() }
        first.close()

        val second = harness()
        second.awaitSession { it.isEmpty() }
        second.sendCall("new", appInstance = 1, startTime = 30)

        second.awaitSession { it.map(NetworkCallEntity::callId) == listOf("new") }
    }

    @Test
    fun `clearing again hides what arrived since the previous clear`() = runBlocking<Unit> {
        val h = harness()
        h.sendCall("first", appInstance = 1, startTime = 10)
        h.awaitSession { it.size == 1 }
        h.repository.clearHistory(DEVICE, PACKAGE)
        h.sendCall("second", appInstance = 1, startTime = 20)
        h.awaitSession { it.map(NetworkCallEntity::callId) == listOf("second") }

        h.repository.clearHistory(DEVICE, PACKAGE)

        h.awaitSession { it.isEmpty() }
    }

    @Test
    fun `clearing history does nothing when there are no calls`() = runBlocking<Unit> {
        val h = harness()
        h.repository.clearHistory(DEVICE, PACKAGE)

        h.sendCall("first", appInstance = 1, startTime = 1)

        h.awaitSession { it.map(NetworkCallEntity::callId) == listOf("first") }
    }

    @Test
    fun `cleared calls are not found by body search`() = runBlocking<Unit> {
        val h = harness()
        h.sendCall("old", appInstance = 1, startTime = 10, requestBody = "needle", responseBody = "x")
        h.awaitSession { it.singleOrNull()?.response != null }
        h.repository.clearHistory(DEVICE, PACKAGE)
        h.sendCall("new", appInstance = 1, startTime = 20, requestBody = "needle", responseBody = "x")
        h.awaitSession { it.map(NetworkCallEntity::callId) == listOf("new") }

        h.search("needle") shouldBe listOf("new")
    }

    @Test
    fun `memory-only history clears the current session the same way`() = runBlocking<Unit> {
        val h = harness(unopenableFile())
        h.sendCall("earlier-session", appInstance = 1, startTime = 10)
        h.sendCall("old", appInstance = 2, startTime = 20)
        h.sendCall("other-device", appInstance = 2, startTime = 20, deviceId = "device-2")
        h.awaitSession { it.map(NetworkCallEntity::callId) == listOf("old") }

        h.repository.clearHistory(DEVICE, PACKAGE)
        h.awaitSession { it.isEmpty() }
        h.sendCall("late", appInstance = 2, startTime = 15)
        h.sendCall("new", appInstance = 2, startTime = 30)

        h.awaitSession { it.map(NetworkCallEntity::callId) == listOf("new") }
        h.repository.observeCalls("device-2", PACKAGE).first { it.map(NetworkCallEntity::callId) == listOf("other-device") }
        h.dataSource.getByCallId("old")!!.appInstance shouldBe "2"
    }

    @Test
    fun `an empty database lists nothing`() = runBlocking<Unit> {
        harness().awaitSession { true }.shouldBeEmpty()
    }

    @Test
    fun `exceeding the maximum size evicts the oldest calls and their bodies until under the limit`() = runBlocking<Unit> {
        val settings = NetworkStorageSettings(maxDatabaseSizeMb = 1)
        val h = harness(settings = settings)
        val body = "x".repeat(200_000)
        repeat(10) { h.sendCall("call-$it", appInstance = 1, responseBody = body) }
        h.awaitSession { calls -> calls.size == 10 && calls.all { it.response != null } }
        (databaseFile.length() > settings.maxDatabaseSizeBytes) shouldBe true

        h.dataSource.enforceRetention(settings.maxDatabaseSizeBytes, settings.maxAgeMillis)

        val remaining = h.awaitSession { it.isNotEmpty() }.map(NetworkCallEntity::callId)
        (remaining.size < 10) shouldBe true
        remaining shouldBe (10 - remaining.size until 10).map { "call-$it" }
        (databaseFile.length() <= settings.maxDatabaseSizeBytes) shouldBe true
        bodyCount() shouldBe remaining.size
        h.dataSource.getByCallId("call-0") shouldBe null
    }

    @Test
    fun `changing the maximum size in the settings trims history without a restart`() = runBlocking<Unit> {
        val provider = FakeNetworkStorageSettingsProvider()
        val h = harness(settings = provider.getSettings())
        val body = "x".repeat(200_000)
        repeat(10) { h.sendCall("call-$it", appInstance = 1, responseBody = body) }
        h.awaitSession { calls -> calls.size == 10 && calls.all { it.response != null } }

        val scheduler = NetworkRetentionScheduler(CoroutineScope(Dispatchers.Default), h.dataSource, provider)
        val job = scheduler.start()
        try {
            delay(200)
            h.awaitSession { true }.size shouldBe 10

            provider.updateSettings(provider.getSettings().copy(maxDatabaseSizeMb = 1))

            h.awaitSession { it.size in 1..9 }
        } finally {
            job.cancel()
        }
        h.dataSource.getByCallId("call-0") shouldBe null
    }

    @Test
    fun `staying under the maximum size evicts nothing`() = runBlocking<Unit> {
        val settings = NetworkStorageSettings(maxDatabaseSizeMb = 1)
        val h = harness(settings = settings)
        repeat(3) { h.sendCall("call-$it", appInstance = 1, responseBody = "small") }
        h.awaitSession { calls -> calls.size == 3 && calls.all { it.response != null } }

        h.dataSource.enforceRetention(settings.maxDatabaseSizeBytes, settings.maxAgeMillis)

        h.awaitSession { true }.map(NetworkCallEntity::callId) shouldBe listOf("call-0", "call-1", "call-2")
    }

    @Test
    fun `calls older than the maximum age are purged with their bodies`() = runBlocking<Unit> {
        val settings = NetworkStorageSettings(maxAgeDays = 7)
        val h = harness(settings = settings)
        h.sendCall("old", appInstance = 1, responseBody = "old body")
        h.awaitSession { it.singleOrNull()?.response != null }
        delay(50)
        val between = System.currentTimeMillis()
        delay(50)
        h.sendCall("recent", appInstance = 1, responseBody = "recent body")
        h.awaitSession { calls -> calls.size == 2 && calls.all { it.response != null } }

        // Seven days after the first call arrived, the second has not yet reached that age.
        h.dataSource.enforceRetention(settings.maxDatabaseSizeBytes, settings.maxAgeMillis, now = between + settings.maxAgeMillis)

        h.awaitSession { it.size == 1 }.single().callId shouldBe "recent"
        h.dataSource.getByCallId("old") shouldBe null
        bodyCount() shouldBe 1
    }

    @Test
    fun `retention is applied again after a restart`() = runBlocking<Unit> {
        val settings = NetworkStorageSettings(maxAgeDays = 1)
        val first = harness(settings = settings)
        first.sendCall("call-1", appInstance = 1)
        first.awaitSession { it.singleOrNull()?.response != null }
        first.close()

        val second = harness(settings = settings)
        second.dataSource.enforceRetention(
            settings.maxDatabaseSizeBytes, settings.maxAgeMillis,
            now =
            System.currentTimeMillis() + 2 * settings.maxAgeMillis,
        )

        second.dataSource.getByCallId("call-1") shouldBe null
    }

    @Test
    fun `purging the last call of an app session removes its clear watermark`() = runBlocking<Unit> {
        val settings = NetworkStorageSettings(maxAgeDays = 7)
        val h = harness(settings = settings)
        h.sendCall("session-1", appInstance = 1, startTime = 10)
        h.awaitSession { it.size == 1 }
        h.dataSource.clearCurrentAppSession(DEVICE, PACKAGE)
        delay(50)
        val between = System.currentTimeMillis()
        delay(50)
        h.sendCall("session-2", appInstance = 2, startTime = 20)
        h.awaitSession { it.size == 1 }
        h.dataSource.clearCurrentAppSession(DEVICE, PACKAGE)
        clearCount() shouldBe 2

        h.dataSource.enforceRetention(settings.maxDatabaseSizeBytes, settings.maxAgeMillis, now = between + settings.maxAgeMillis)

        clearCount() shouldBe 1
    }

    @Test
    fun `a clear watermark is kept while its session still has calls`() = runBlocking<Unit> {
        val settings = NetworkStorageSettings(maxAgeDays = 7)
        val h = harness(settings = settings)
        h.sendCall("call-1", appInstance = 1, startTime = 10)
        h.awaitSession { it.size == 1 }
        h.dataSource.clearCurrentAppSession(DEVICE, PACKAGE)

        h.dataSource.enforceRetention(settings.maxDatabaseSizeBytes, settings.maxAgeMillis)

        clearCount() shouldBe 1
    }

    @Test
    fun `with persistence off history is memory-only and nothing is written to the database`() = runBlocking<Unit> {
        val h = harness(settings = NetworkStorageSettings(persistHistory = false))

        h.status.mode.value shouldBe NetworkHistoryMode.Disabled
        h.sendCall("call-1", appInstance = 1, requestBody = "req", responseBody = "res")
        h.awaitSession { it.singleOrNull()?.response != null }
        h.dataSource.getByCallId("call-1")!!.request.body shouldBe "req"

        databaseFile.exists() shouldBe false
        databaseFile.parentFile.exists() shouldBe false
    }

    @Test
    fun `with persistence off a database from an earlier run is left untouched and not read`() = runBlocking<Unit> {
        val first = harness()
        first.sendCall("stored", appInstance = 1)
        first.awaitSession { it.size == 1 }
        first.close()
        val sizeBefore = databaseFile.length()

        val second = harness(settings = NetworkStorageSettings(persistHistory = false))

        second.dataSource.getByCallId("stored") shouldBe null
        second.dataSource.enforceRetention(0, 0, now = Long.MAX_VALUE)
        databaseFile.length() shouldBe sizeBefore
    }

    private fun bodyCount(): Int = rowCount("network_body")

    private fun clearCount(): Int = rowCount("network_clear")

    private fun rowCount(table: String): Int = DriverManager.getConnection("jdbc:sqlite:${databaseFile.absolutePath}").use { c ->
        c.createStatement().use { s ->
            s.executeQuery("SELECT count(*) FROM $table").use {
                it.next()
                it.getInt(1)
            }
        }
    }

    private fun setUserVersion(version: Int) {
        DriverManager.getConnection("jdbc:sqlite:${databaseFile.absolutePath}").use { c ->
            c.createStatement().use { it.execute("PRAGMA user_version = $version") }
        }
    }

    private class Harness(file: File, settings: NetworkStorageSettings) {
        private val json = Json { ignoreUnknownKeys = true }
        private val scope = CoroutineScope(Dispatchers.Default)
        private val server = FakeServer()
        private val dispatchers = object : DispatcherProvider {
            override val ui: CoroutineDispatcher = Dispatchers.Default
            override val viewModel: CoroutineDispatcher = Dispatchers.Default
            override val domain: CoroutineDispatcher = Dispatchers.Default
            override val data: CoroutineDispatcher = Dispatchers.IO
        }

        val status = NetworkHistoryStatusDataSource()
        val dataSource: NetworkDataSource = NetworkDataSourceFactory(
            location = object : NetworkHistoryLocation {
                override val databaseFile: File = file
            },
            status = status,
            settingsProvider = FakeNetworkStorageSettingsProvider(settings),
            dispatchers = dispatchers,
            json = json,
        ).create()
        val repository = NetworkRepositoryImpl(
            dispatchers = dispatchers,
            networkDataSource = dataSource,
            mapper = NetworkMessageMapper(json),
        )

        private val receiver: Job = scope.launch(Dispatchers.Unconfined) {
            MessageRemoteDataSourceImpl(server, MessageServerStatusDataSource())
                .listenMessages()
                .collect { message -> repository.onMessageReceived(message.address(), message.normalized()) }
        }

        fun close() {
            receiver.cancel()
            scope.cancel()
        }

        suspend fun sendCall(
            callId: String,
            appInstance: Long,
            deviceId: String = DEVICE,
            packageName: String = PACKAGE,
            requestBody: String? = null,
            responseBody: String? = null,
            withResponse: Boolean = true,
            startTime: Long = 1,
            isImage: Boolean = false,
        ) {
            send(
                method = Protocol.FromDevice.Network.Method.LogNetworkCallRequest,
                deviceId = deviceId,
                packageName = packageName,
                appInstance = appInstance,
                body = JsonObject(
                    buildMap {
                        put("floconCallId", JsonPrimitive(callId))
                        put("url", JsonPrimitive("https://example.com/api/$callId"))
                        put("method", JsonPrimitive("GET"))
                        put("startTime", JsonPrimitive(startTime))
                        put("requestHeaders", JsonObject(mapOf("Accept" to JsonPrimitive("application/json"))))
                        requestBody?.let { put("requestBody", JsonPrimitive(it)) }
                    },
                ),
            )
            if (withResponse) {
                sendResponse(callId, responseBody, deviceId, packageName, appInstance, isImage)
            }
        }

        suspend fun sendResponse(
            callId: String,
            responseBody: String?,
            deviceId: String = DEVICE,
            packageName: String = PACKAGE,
            appInstance: Long = 1,
            isImage: Boolean = false,
        ) {
            send(
                method = Protocol.FromDevice.Network.Method.LogNetworkCallResponse,
                deviceId = deviceId,
                packageName = packageName,
                appInstance = appInstance,
                body = JsonObject(
                    buildMap {
                        put("floconCallId", JsonPrimitive(callId))
                        put("durationMs", JsonPrimitive(12.5))
                        put("responseHttpCode", JsonPrimitive(200))
                        put("responseContentType", JsonPrimitive("application/json"))
                        put("responseHeaders", JsonObject(mapOf("Content-Type" to JsonPrimitive("application/json"))))
                        responseBody?.let { put("responseBody", JsonPrimitive(it)) }
                        if (isImage) put("isImage", JsonPrimitive(true))
                    },
                ),
            )
        }

        /** Calls of the current session that match [text] in the call list filter, as the UI sees them. */
        suspend fun search(text: String): List<String> =
            ObserveFilteredNetworkRequestsUseCase(repository)(
                DeviceIdAndPackageNameDomainModel(DEVICE, PACKAGE, 0),
                NetworkFilter(searchText = text),
            ).first().map { it.callId }

        /** Calls of the current session that pass [filter], as the UI sees them. */
        suspend fun list(filter: NetworkFilter): List<String> =
            ObserveFilteredNetworkRequestsUseCase(repository)(
                DeviceIdAndPackageNameDomainModel(DEVICE, PACKAGE, 0),
                filter,
            ).first().map { it.callId }

        /** Waits until the current session of the default device and app satisfies [predicate]. */
        suspend fun awaitSession(predicate: (List<NetworkCallEntity>) -> Boolean): List<NetworkCallEntity> =
            withTimeout(30_000) { repository.observeCalls(DEVICE, PACKAGE).first(predicate) }

        private suspend fun send(method: String, deviceId: String, packageName: String, appInstance: Long, body: JsonObject) {
            server.simulateMessage(
                FloconIncomingMessageDataModel(
                    deviceName = "Pixel",
                    deviceId = deviceId,
                    plugin = Protocol.FromDevice.Network.Plugin,
                    body = json.encodeToString(JsonObject.serializer(), body),
                    method = method,
                    appName = "App",
                    appPackageName = packageName,
                    appInstance = appInstance,
                    platform = "android",
                    versionName = "1.0",
                ),
            )
        }

        private fun FloconIncomingMessageDomainModel.address() = DeviceIdAndPackageNameDomainModel(
            deviceId = deviceId,
            packageName = appPackageName,
            appInstance = appInstance,
        )

        // The real use case matches plugin and method names in lowercase.
        private fun FloconIncomingMessageDomainModel.normalized() = copy(plugin = plugin.lowercase(), method = method.lowercase())
    }

    private companion object {
        const val DEVICE = "device-1"
        const val PACKAGE = "com.example.app"
    }
}
