package com.qdmz.dsh

import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.DraftTarget
import com.qdmz.dsh.data.OfflineDraftQueue
import com.qdmz.dsh.data.SendResult
import com.qdmz.dsh.ui.screens.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class ChatDeliveryTest {
    private val target = DraftTarget("host-A", "same-id", null)
    private val model = jsonOf("provider" to "custom", "model" to "model-a")
    private val image = Outgoing("img", "photo.png", "image/png", 1, base64 = "YQ==")

    @Test fun replayAfterRestartKeepsFirstIdAndMode() = runBlocking {
        var disk = ""
        val q = OfflineDraftQueue(null) { disk = it }
        val req = ChatRequest.create("hello", emptyList(), "steer", model)
        repeat(2) { q.enqueue(target, req.text, req.mode, req.id, req.selection) }
        val restarted = OfflineDraftQueue(disk) { disk = it }
        assertEquals(1, restarted.flush(target) {
            assertEquals(req, ChatRequest.replay(it))
            SendResult.SENT
        })
        assertEquals("[]", disk)
    }

    @Test fun matchingSessionIdsOnOtherHostsOrParentsAreIsolated() = runBlocking {
        var disk = ""
        val q = OfflineDraftQueue(null) { disk = it }
        val otherHost = target.copy(instanceId = "host-B")
        val child = target.copy(parentSessionId = "parent-A")
        val otherChild = target.copy(parentSessionId = "parent-B")
        listOf(target, otherHost, child, otherChild).forEach { q.enqueue(it, "hello", "queue", "same-cm", null) }
        val restarted = OfflineDraftQueue(disk) {}
        assertEquals(1, restarted.flush(child) { assertEquals(child, it.target); SendResult.SENT })
        assertEquals(listOf(target, otherHost, otherChild), restarted.drafts.value.map { it.target })
        restarted.clearHost(target.instanceId)
        assertEquals(otherHost, restarted.drafts.value.single().target)
    }

    @Test fun oldDraftsNeverAutoSendOrBindToCurrentHost() = runBlocking {
        val raw = """[{"id":"d1","sessionId":"same-id","clientMessageId":"old","text":"remember me"}]"""
        var disk = ""
        val q = OfflineDraftQueue(raw) { disk = it }
        q.enqueue(target, "new", "queue", "id2", null)
        assertEquals(1, q.flush(target, manual = true) { assertEquals("new", it.text); SendResult.SENT })
        val legacy = OfflineDraftQueue(disk) {}.drafts.value.single()
        assertTrue(legacy.isLegacyFor(target))
        assertEquals("remember me", legacy.text)
        assertEquals(0, q.flush(legacy.target) { fail("unknown host must never send"); SendResult.FAILED })
    }

    @Test fun concurrentRetriesSerializeAndKeepFifo() = runBlocking {
        val q = OfflineDraftQueue(null) {}
        listOf("first", "second").forEach { q.enqueue(target, it, "queue", it, null) }
        val seen = mutableListOf<String>()
        val counts = List(2) { async { q.flush(target) { seen += it.text; yield(); SendResult.SENT } } }.awaitAll()
        assertEquals(listOf("first", "second"), seen)
        assertEquals(2, counts.sum())
        assertTrue(q.drafts.value.isEmpty())
    }

    @Test fun refusalStopsAutoRetryUntilExplicitRetry() = runBlocking {
        var disk = ""
        val q = OfflineDraftQueue(null) { disk = it }
        listOf("first", "second").forEach { q.enqueue(target, it, "queue", it, null) }
        assertEquals(0, q.flush(target) { SendResult.OFFLINE })
        assertEquals(0, q.flush(target) { SendResult.FAILED })
        val restarted = OfflineDraftQueue(disk) {}
        assertEquals(0, restarted.flush(target) { fail("must wait for manual retry"); SendResult.SENT })
        assertEquals(listOf(2, 0), restarted.drafts.value.map { it.attempts })
        assertEquals(2, restarted.flush(target, manual = true) { SendResult.SENT })
    }

    @Test fun cancellationDoesNotCountAsFailure() = runBlocking {
        val q = OfflineDraftQueue(null) {}
        q.enqueue(target, "text", "queue", "cm", null)
        try {
            q.flush(target) { throw CancellationException("left chat") }
            fail("Cancellation swallowed")
        } catch (_: CancellationException) {}
        assertEquals(0, q.drafts.value.single().attempts)
        assertEquals(1, q.flush(target) { SendResult.SENT })
    }

    @Test fun imageReadsStopAtLimitAndSampleBeforeDecode() {
        val exact = ByteArray(1_500_000) { 3 }
        assertArrayEquals(exact, readInlineImage(exact.inputStream()))
        val huge = ByteArray(3_000_000).inputStream()
        assertNull(readInlineImage(huge))
        assertEquals(1_499_999, huge.available())
        assertNull(readInlineImage(byteArrayOf().inputStream()))
        assertEquals(1, imageSample(2400, 3072))
        assertEquals(4, imageSample(12_000, 9_000))
        assertEquals(8, imageSample(1, 16_000))
    }

    @Test fun manualRetryPreservesImageOnlyAndMixedContent() {
        val uploaded = image.copy(base64 = null, uploadId = "upload-123")
        val file = Outgoing("f", "notes", "text/plain", 5, hostPath = "/folder/notes")
        for (req in listOf(ChatRequest.create("", listOf(image), "steer", model),
                ChatRequest.create("hello", listOf(image, uploaded, file), "queue", null))) {
            assertFalse(req.canQueue)
            assertEquals("YQ==", req.blocks.first().str("data"))
            assertEquals(req, ChatRequest.retry(req.localRow()))
            if (req.blocks.size > 1) {
                assertEquals("upload-123", req.blocks[1].str("uploadId"))
                assertEquals("hello\n@/folder/notes", req.blocks.last().str("text"))
            }
        }
    }

    @Test fun snapshotPreservesUnacknowledgedAndReplacesConfirmedRows() {
        val local = ChatRequest.create("", listOf(image), "queue", null).localRow()
        assertEquals(listOf(local), reconcileSnapshot(emptyList(), listOf(local)))
        val ack = jsonOf("id" to "remote", "clientMessageId" to local.str("clientMessageId"))
        assertEquals(listOf(ack), reconcileSnapshot(listOf(ack), listOf(local)))
    }

    @Test fun nonNetworkFailuresDontGetAutomaticallyResent() {
        assertEquals(SendResult.OFFLINE, ApiError(0, "network", "offline").sendFailure())
        assertEquals(SendResult.OFFLINE, IOException("reset").sendFailure())
        for (e in listOf(ApiError(401, "unauthorized", ""), ApiError(400, "invalid", ""),
                ApiError(0, "bad-response", ""), IllegalStateException())) {
            assertEquals(SendResult.FAILED, e.sendFailure())
        }
    }

    @Test fun controllerOfflineRetryDoesNotDuplicateOrLoseImage() = runBlocking {
        // No network address: fail locally in ApiClient, without contacting a device.
        val api = DshApi(ApiClient(HostSession("host-A", credential = "test"), DeviceIdentity.generate("test")))
        val c = ChatController(api, target.sessionId, this)
        val message = ChatRequest.create("hello", emptyList(), "queue", null)
        repeat(2) {
            assertEquals(SendResult.OFFLINE, c.send(message, fromQueue = it > 0))
            assertTrue(c.messages.isEmpty())
        }
        val photo = ChatRequest.create("", listOf(image), "steer", model)
        assertEquals(SendResult.OFFLINE, c.send(photo))
        assertEquals(SendResult.OFFLINE, c.send(ChatRequest.retry(c.messages.single())))
        assertEquals(photo, ChatRequest.retry(c.messages.single()))
        val receipt = jsonOf("id" to "server", "clientMessageId" to photo.id)
        c.merge(listOf(receipt))
        assertEquals(SendResult.SENT, c.send(photo))
        assertEquals(listOf(receipt), c.messages)
    }
}
