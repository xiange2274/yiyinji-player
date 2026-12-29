package com.yiyinji.player.source.webdav

import com.yiyinji.player.model.WebDavConfig
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

class WebDavClientTest {

    @get:Rule
    val tmpDir = TemporaryFolder()

    @Test
    fun parsePropfindXml_handlesNamespacesChineseNamesAndSelfSkip() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <D:multistatus xmlns:D="DAV:">
              <D:response>
                <D:href>/dav/audio/</D:href>
                <D:propstat>
                  <D:prop>
                    <D:resourcetype><D:collection/></D:resourcetype>
                  </D:prop>
                </D:propstat>
              </D:response>
              <D:response>
                <D:href>/dav/audio/%E6%97%A5%E8%AF%AD%E6%92%AD%E5%AE%A2/</D:href>
                <D:propstat>
                  <D:prop>
                    <D:resourcetype><D:collection/></D:resourcetype>
                  </D:prop>
                </D:propstat>
              </D:response>
              <D:response>
                <D:href>/dav/audio/01_%E5%BC%80%E5%9C%BA.mp3</D:href>
                <D:propstat>
                  <D:prop>
                    <D:resourcetype/>
                    <D:getcontentlength>123456</D:getcontentlength>
                    <D:getlastmodified>Mon, 28 Dec 2026 10:00:00 GMT</D:getlastmodified>
                  </D:prop>
                </D:propstat>
              </D:response>
            </D:multistatus>
        """.trimIndent()

        val entries = WebDavClient.parsePropfindXml(
            xml = xml,
            requestUrl = "http://127.0.0.1:8080/dav/audio/",
            baseUrl = "http://127.0.0.1:8080/dav",
        )
        assertEquals(2, entries.size)
        val dir = entries.first { it.isDirectory }
        assertEquals("日语播客", dir.name)
        assertEquals("/audio/日语播客", dir.relativePath)

        val file = entries.first { !it.isDirectory }
        assertEquals("01_开场.mp3", file.name)
        assertEquals(123456L, file.sizeBytes)
        assertEquals("/audio/01_开场.mp3", file.relativePath)
    }

    @Test
    fun listDirectoryAndDownload_sendsBasicAuthAndWritesFile() = runBlocking {
        val capturedAuth = AtomicReference<String>("")
        val payloadBytes = "hello-webdav-audio-bytes".toByteArray(StandardCharsets.UTF_8)
        val propfindXml = """
            <?xml version="1.0" encoding="utf-8"?>
            <d:multistatus xmlns:d="DAV:">
              <d:response><d:href>/dav/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop></d:propstat></d:response>
              <d:response><d:href>/dav/sample.mp3</d:href><d:propstat><d:prop><d:resourcetype/><d:getcontentlength>${payloadBytes.size}</d:getcontentlength></d:prop></d:propstat></d:response>
            </d:multistatus>
        """.trimIndent()

        ServerSocket(0).use { server ->
            val port = server.localPort
            val worker = thread(isDaemon = true) {
                repeat(2) {
                    val sock = server.accept()
                    sock.use { s ->
                        val reader = BufferedReader(InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8))
                        val reqLine = reader.readLine().orEmpty()
                        var line = reader.readLine()
                        var contentLen = 0
                        while (!line.isNullOrEmpty()) {
                            if (line.startsWith("Authorization:", ignoreCase = true)) {
                                capturedAuth.set(line.substringAfter(":").trim())
                            } else if (line.startsWith("Content-Length:", ignoreCase = true)) {
                                contentLen = line.substringAfter(":").trim().toIntOrNull() ?: 0
                            }
                            line = reader.readLine()
                        }
                        if (contentLen > 0) {
                            val skipBuf = CharArray(contentLen)
                            reader.read(skipBuf)
                        }
                        val out = s.getOutputStream()
                        if (reqLine.startsWith("PROPFIND")) {
                            val bodyBytes = propfindXml.toByteArray(StandardCharsets.UTF_8)
                            val hdr = "HTTP/1.1 207 Multi-Status\r\nContent-Type: application/xml; charset=utf-8\r\nContent-Length: ${bodyBytes.size}\r\nConnection: close\r\n\r\n"
                            out.write(hdr.toByteArray(StandardCharsets.US_ASCII))
                            out.write(bodyBytes)
                        } else {
                            val hdr = "HTTP/1.1 200 OK\r\nContent-Type: audio/mpeg\r\nContent-Length: ${payloadBytes.size}\r\nConnection: close\r\n\r\n"
                            out.write(hdr.toByteArray(StandardCharsets.US_ASCII))
                            out.write(payloadBytes)
                        }
                        out.flush()
                    }
                }
            }

            val cfg = WebDavConfig(
                id = "test-dav",
                name = "测试源",
                baseUrl = "http://127.0.0.1:$port/dav",
                username = "alice",
                password = "secret",
                rootPath = "/",
            )
            val client = WebDavClient()
            val list = client.listDirectory(cfg, "/")
            assertEquals(1, list.size)
            assertEquals("sample.mp3", list[0].name)
            assertFalse(list[0].isDirectory)
            assertTrue(capturedAuth.get().startsWith("Basic "))

            val dest = tmpDir.newFile("downloaded.mp3")
            client.downloadToFile(cfg, list[0].absoluteUrl, dest)
            assertEquals("hello-webdav-audio-bytes", dest.readText(StandardCharsets.UTF_8))
            worker.join(2000)
        }
    }

    @Test
    fun parsePropfindXml_filtersCrossOriginAndOutOfBasePathEntries() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <D:multistatus xmlns:D="DAV:">
              <D:response>
                <D:href>https://evil.example.com/steal.mp3</D:href>
                <D:propstat><D:prop><D:resourcetype/></D:prop></D:propstat>
              </D:response>
              <D:response>
                <D:href>/dav2/other.mp3</D:href>
                <D:propstat><D:prop><D:resourcetype/></D:prop></D:propstat>
              </D:response>
              <D:response>
                <D:href>/dav/valid.mp3</D:href>
                <D:propstat><D:prop><D:resourcetype/></D:prop></D:propstat>
              </D:response>
            </D:multistatus>
        """.trimIndent()

        val entries = WebDavClient.parsePropfindXml(
            xml = xml,
            requestUrl = "http://127.0.0.1:8080/dav/",
            baseUrl = "http://127.0.0.1:8080/dav",
        )
        assertEquals(1, entries.size)
        assertEquals("valid.mp3", entries[0].name)
    }

    @Test(expected = java.io.IOException::class)
    fun downloadToFile_rejectsCrossOriginUrlToProtectCredentials(): Unit = runBlocking {
        val cfg = WebDavConfig(
            id = "dav-safe",
            name = "安全测试",
            baseUrl = "https://nas.example.com/dav",
            username = "u",
            password = "p",
        )
        val dest = tmpDir.newFile("blocked.mp3")
        WebDavClient().downloadToFile(cfg, "https://attacker.example.com/dav/a.mp3", dest)
    }
}
