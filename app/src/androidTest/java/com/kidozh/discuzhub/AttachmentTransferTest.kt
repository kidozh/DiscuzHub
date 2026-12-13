package com.kidozh.discuzhub

import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.kidozh.discuzhub.database.DiscuzDatabase
import com.kidozh.discuzhub.entities.Discuz
import com.kidozh.discuzhub.entities.User
import com.kidozh.discuzhub.hub.DownloadRef
import com.kidozh.discuzhub.hub.DownloadStore
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class AttachmentTransferTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun originalPostIsRecheckedWhenRetryingAndDownloadBelongsOnlyToCurrentAccount() {
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val folder = UUID.randomUUID().toString()
        val base = "http://127.0.0.1:${server.localPort}/$folder"
        val fetched = AtomicInteger()
        val files = AtomicInteger()
        val fixture = thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = try { server.accept() } catch (_: java.io.IOException) { break }
                socket.use {
                    it.soTimeout = 10000
                    val input = it.getInputStream().bufferedReader()
                    val header = input.readLine().orEmpty()
                    while (!input.readLine().isNullOrBlank()) { }
                    val (status, body) = when {
                        header.contains("/$folder/api/mobile/") && header.contains("module=viewthread") &&
                            header.contains("tid=31") && header.contains("viewpid=45") -> {
                            val attempt = fetched.incrementAndGet()
                            "200 OK" to """{"Variables":{"member_uid":"0","thread":{"tid":"31"},"postlist":[{"pid":45,"tid":31,
                                "attachments":{"9":{"aid":9,"filename":"test.txt","aidencode":"key$attempt"}}}]}}"""
                        }
                        header.contains("/$folder/forum.php?mod=attachment&aid=key1 ") -> {
                            files.incrementAndGet()
                            "503 Unavailable" to "error"
                        }
                        header.contains("/$folder/forum.php?mod=attachment&aid=key2 ") -> {
                            files.incrementAndGet()
                            "200 OK" to "verified content"
                        }
                        else -> "404 Not Found" to "missing"
                    }
                    it.getOutputStream().write(("HTTP/1.1 $status\r\nContent-Type: text/plain\r\n" +
                        "Content-Length: ${body.toByteArray().size}\r\nConnection: close\r\n\r\n$body").toByteArray())
                }
            }
        }
        val dao = DiscuzDatabase.getInstance(context).forumInformationDao
        dao.insert(Discuz(base, "Transfer test", "X3.5", "UTF-8", 5, "", 0, 0, "", 0, "", "", "", false, false))
        val site = checkNotNull(dao.getBBSInformationByBaseURL(folder))
        val store = DownloadStore(context, site, null)
        val ref = DownloadRef(31, 45, 9, "test.txt")
        val wm = WorkManager.getInstance(context)
        val job = "${store.tag}:${ref.id}"
        fun attempt(): WorkInfo.State {
            val before = wm.getWorkInfosByTag(job).get().map { it.id }
            store.enqueue(ref)
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(90)
            while (System.nanoTime() < deadline) {
                wm.getWorkInfosByTag(job).get().firstOrNull { it.id !in before && it.state.isFinished }?.let { return it.state }
                Thread.sleep(150)
            }
            error("Worker did not finish")
        }
        try {
            assertEquals(WorkInfo.State.FAILED, attempt())
            assertFalse(store.target(ref).exists())
            assertEquals(WorkInfo.State.SUCCEEDED, attempt())
            assertEquals(2, fetched.get())
            assertEquals(2, files.get())
            val uri = FileProvider.getUriForFile(context, context.packageName + ".attachments", store.target(ref))
            assertEquals("verified content", context.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() })
            val other = DownloadStore(context, site, User(null, "", 99, "Test", "", 0, 0).apply { id = 1 })
            assertFalse(other.target(ref).exists())
            assertFalse(other.history.contains(ref.id))
            assertFalse(store.history.all.toString().contains("key2"))
        } finally {
            wm.cancelUniqueWork(job).result.get()
            store.remove(ref)
            server.close()
            fixture.join(2000)
            dao.delete(site)
        }
    }
}
