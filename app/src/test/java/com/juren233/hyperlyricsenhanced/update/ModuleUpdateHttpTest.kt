/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket

/**
 * 取 update-manifest.json 的网络层：只有某个地址真的返回了内容才算取到。
 * 直连出错（连不上、5xx、403/429）后镜像再回 404，不能当成「发布里没有这个文件」。
 * 用本机起的 HTTP 服务模拟直连和镜像。
 */
class ModuleUpdateHttpTest {

    private lateinit var server: HttpServer
    private val routes = mutableMapOf<String, Pair<Int, String>>()

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val (code, body) = routes[exchange.requestURI.toString()] ?: (404 to "Not Found")
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(code, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
    }

    @After
    fun tearDown() = server.stop(0)

    private val base get() = "http://127.0.0.1:${server.address.port}"

    /** 镜像的写法和真实一致：镜像前缀 + 完整原地址。 */
    private fun http() = ModuleUpdateHttp(mirrors = listOf("$base/mirror/"), apiBase = "$base/api/")

    private fun closedPortUrl(): String {
        val port = ServerSocket(0).use { it.localPort }
        return "http://127.0.0.1:$port/direct/update-manifest.json"
    }

    private fun assertFetchFails(url: String) {
        try {
            val text = http().fetch(url)
            fail("应当失败，实际返回 ${text ?: "null（被当成发布里没有这个文件）"}")
        } catch (expected: IOException) {
            // 预期：失败交给上层判断，不当成「没有」。
        }
    }

    @Test
    fun `direct connection refused then mirror 404 is a failure, not a missing file`() {
        assertFetchFails(closedPortUrl())
    }

    @Test
    fun `direct 5xx then mirror 404 is a failure`() {
        val url = "$base/direct/update-manifest.json"
        routes["/direct/update-manifest.json"] = 503 to "Service Unavailable"
        assertFetchFails(url)
    }

    @Test
    fun `direct 403 or 429 then mirror 404 is a failure`() {
        val url = "$base/direct/update-manifest.json"
        routes["/direct/update-manifest.json"] = 403 to "rate limited"
        assertFetchFails(url)
        routes["/direct/update-manifest.json"] = 429 to "Too Many Requests"
        assertFetchFails(url)
    }

    @Test
    fun `direct 404 is reported as an error too, the release api decides whether the file is missing`() {
        assertFetchFails("$base/direct/update-manifest.json")
    }

    @Test
    fun `content from the direct url or from a mirror is returned`() {
        routes["/direct/update-manifest.json"] = 200 to "direct"
        assertEquals("direct", http().fetch("$base/direct/update-manifest.json"))

        val unreachable = closedPortUrl()
        routes["/mirror/$unreachable"] = 200 to "mirror"
        assertEquals("mirror", http().fetch(unreachable))
    }

    @Test
    fun `release api returns the body only on 200 and throws with the status code otherwise`() {
        routes["/api/releases/latest"] = 200 to """{"tag_name":"v8.4.1","assets":[]}"""
        assertEquals("""{"tag_name":"v8.4.1","assets":[]}""", http().get("releases/latest"))

        for (code in listOf(403, 404, 429, 502)) {
            routes["/api/releases/latest"] = code to "error"
            try {
                http().get("releases/latest")
                fail("HTTP $code 应当失败")
            } catch (error: HttpStatusException) {
                assertEquals(code, error.code)
            }
        }
    }

    @Test
    fun `release api that cannot be reached throws`() {
        val port = ServerSocket(0).use { it.localPort }
        val http = ModuleUpdateHttp(mirrors = emptyList(), apiBase = "http://127.0.0.1:$port/api/")
        try {
            http.get("releases/latest")
            fail("连不上应当失败")
        } catch (error: IOException) {
            assertTrue(error !is HttpStatusException)
        }
    }
}
