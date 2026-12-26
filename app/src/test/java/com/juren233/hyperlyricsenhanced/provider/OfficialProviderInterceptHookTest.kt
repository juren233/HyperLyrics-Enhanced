/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.provider

import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.EOFException
import java.io.IOException
import java.lang.reflect.Executable
import java.lang.reflect.Proxy

class OfficialProviderInterceptHookTest {

    @Test
    fun interceptCanRewriteTheResultAfterProceed() {
        val chain = FakeChain(result = "original")
        val hooker = OfficialProviderInterceptHooker(
            OfficialProviderInterceptor { call -> "${call.proceed()}-hooked" },
        )

        assertEquals("original-hooked", hooker.intercept(chain))
        assertEquals(1, chain.proceedCalls)
    }

    @Test
    fun interceptCanSkipTheOriginalMethod() {
        val chain = FakeChain(result = "original")
        val hooker = OfficialProviderInterceptHooker(
            OfficialProviderInterceptor { "replacement" },
        )

        assertEquals("replacement", hooker.intercept(chain))
        assertEquals(0, chain.proceedCalls)
    }

    @Test
    fun fallsBackToOriginalWhenInterceptorThrowsBeforeProceed() {
        val chain = FakeChain(result = "original")
        var fallback: Throwable? = null
        val hooker = OfficialProviderInterceptHooker(
            interceptor = OfficialProviderInterceptor { error("boom") },
            onFallback = { fallback = it },
        )

        assertEquals("original", hooker.intercept(chain))
        assertEquals(1, chain.proceedCalls)
        assertNotNull(fallback)
    }

    @Test
    fun replaysProceedResultWhenInterceptorThrowsAfterProceed() {
        val chain = FakeChain(result = "original")
        val hooker = OfficialProviderInterceptHooker(
            OfficialProviderInterceptor { call ->
                call.proceed()
                error("boom")
            },
        )

        assertEquals("original", hooker.intercept(chain))
        assertEquals(1, chain.proceedCalls)
    }

    @Test
    fun rethrowsProceedFailureWithoutCallingOriginalTwice() {
        val chain = FakeChain(failure = IllegalStateException("original failure"))
        val hooker = OfficialProviderInterceptHooker(
            OfficialProviderInterceptor { call -> call.proceed() },
        )

        val error = assertThrows(IllegalStateException::class.java) {
            hooker.intercept(chain)
        }
        assertEquals("original failure", error.message)
        assertEquals(1, chain.proceedCalls)
    }

    @Test
    fun forwardsRewrittenArgumentsToProceed() {
        val chain = FakeChain(result = "original")
        val hooker = OfficialProviderInterceptHooker(
            OfficialProviderInterceptor { call -> call.proceed(arrayOf("rewritten")) },
        )

        hooker.intercept(chain)

        assertArrayEquals(arrayOf<Any?>("rewritten"), chain.lastProceedArgs)
    }

    @Test
    fun reportsTheFirstCallbackOnlyOnce() {
        var firstCallbacks = 0
        val hooker = OfficialProviderInterceptHooker(
            interceptor = OfficialProviderInterceptor { call -> call.proceed() },
            onFirstCallback = { firstCallbacks += 1 },
        )

        hooker.intercept(FakeChain(result = "first"))
        hooker.intercept(FakeChain(result = "second"))

        assertEquals(1, firstCallbacks)
    }

    @Test
    fun restoresCallStateAfterNestedInvocation() {
        lateinit var hooker: OfficialProviderInterceptHooker
        var nestedResult: Any? = null
        val outer = FakeChain(
            receiver = "outer",
            result = "outer-result",
            onProceed = {
                nestedResult = hooker.intercept(
                    FakeChain(receiver = "inner", result = "inner-result"),
                )
            },
        )
        hooker = OfficialProviderInterceptHooker(
            OfficialProviderInterceptor { call ->
                val receiver = call.thisObject
                "${receiver}:${call.proceed()}"
            },
        )

        assertEquals("outer:outer-result", hooker.intercept(outer))
        assertEquals("inner:inner-result", nestedResult)
    }

    @Test
    fun reportsAnyOriginalMethodFailureWithoutFallbackAndRethrowsOnce() {
        listOf(
            ObfuscatedStreamResetException("stream was reset: CANCEL"),
            ObfuscatedStreamResetException("stream was reset: REFUSED_STREAM"),
            IOException("Canceled"),
            EOFException(),
            IllegalStateException("original failure"),
        ).forEach { original ->
            val chain = FakeChain(failure = original)
            val originalFailures = mutableListOf<Throwable>()
            val fallbacks = mutableListOf<Throwable>()
            val hooker = OfficialProviderInterceptHooker(
                interceptor = OfficialProviderInterceptor { call -> call.proceed() },
                onFallback = { fallbacks += it },
                onOriginalFailure = { originalFailures += it },
            )

            val thrown = assertThrows(original.javaClass) {
                hooker.intercept(chain)
            }
            assertSame(original, thrown)
            assertEquals(1, chain.proceedCalls)
            assertEquals("expected originalFailure callback for $original", 1, originalFailures.size)
            assertSame(original, originalFailures.single())
            assertTrue("expected no fallback callback for $original", fallbacks.isEmpty())
        }
    }

    @Test
    fun realPluginErrorAfterOriginalFailureIsStillRecordedSeparately() {
        val firstOriginal = ObfuscatedStreamResetException("stream was reset: CANCEL")
        val secondOriginal = IOException("Canceled")
        val pluginError = IllegalStateException("plugin bug")
        val originalFailures = mutableListOf<Throwable>()
        val fallbacks = mutableListOf<Throwable>()
        var failInPlugin = false
        val hooker = OfficialProviderInterceptHooker(
            interceptor = OfficialProviderInterceptor { call ->
                if (failInPlugin) throw pluginError
                call.proceed()
            },
            onFallback = { fallbacks += it },
            onOriginalFailure = { originalFailures += it },
        )

        assertSame(
            firstOriginal,
            assertThrows(IOException::class.java) { hooker.intercept(FakeChain(failure = firstOriginal)) },
        )
        assertSame(
            secondOriginal,
            assertThrows(IOException::class.java) { hooker.intercept(FakeChain(failure = secondOriginal)) },
        )

        failInPlugin = true
        val fallbackChain = FakeChain(result = "original")
        assertEquals("original", hooker.intercept(fallbackChain))
        assertEquals(1, fallbackChain.proceedCalls)

        assertEquals(1, originalFailures.size)
        assertSame(firstOriginal, originalFailures.single())
        assertEquals(1, fallbacks.size)
        assertSame(pluginError, fallbacks.single())
    }

    @Test
    fun pluginExceptionBeforeProceedUsesFallbackEvenWithCancelMessage() {
        val pluginError = IOException("stream was reset: CANCEL")
        val chain = FakeChain(result = "original")
        val originalFailures = mutableListOf<Throwable>()
        val fallbacks = mutableListOf<Throwable>()
        val hooker = OfficialProviderInterceptHooker(
            interceptor = OfficialProviderInterceptor { throw pluginError },
            onFallback = { fallbacks += it },
            onOriginalFailure = { originalFailures += it },
        )

        assertEquals("original", hooker.intercept(chain))
        assertEquals(1, chain.proceedCalls)
        assertTrue(originalFailures.isEmpty())
        assertEquals(1, fallbacks.size)
        assertSame(pluginError, fallbacks.single())
    }

    @Test
    fun pluginExceptionAfterOriginalFailureUsesFallbackAndRethrowsOriginal() {
        val original = ObfuscatedStreamResetException("stream was reset: CANCEL")
        val pluginError = IOException("stream was reset: CANCEL")
        val chain = FakeChain(failure = original)
        val originalFailures = mutableListOf<Throwable>()
        val fallbacks = mutableListOf<Throwable>()
        val hooker = OfficialProviderInterceptHooker(
            interceptor = OfficialProviderInterceptor { call ->
                try {
                    call.proceed()
                } catch (_: IOException) {
                    throw pluginError
                }
            },
            onFallback = { fallbacks += it },
            onOriginalFailure = { originalFailures += it },
        )

        val thrown = assertThrows(IOException::class.java) {
            hooker.intercept(chain)
        }
        assertSame(original, thrown)
        assertEquals(1, chain.proceedCalls)
        assertTrue(originalFailures.isEmpty())
        assertEquals(1, fallbacks.size)
        assertSame(pluginError, fallbacks.single())
    }

    @Test
    fun pluginExceptionAfterProceedSuccessUsesFallbackWithoutOriginalFailure() {
        val pluginError = IllegalStateException("post-hook bug")
        val chain = FakeChain(result = "original")
        val originalFailures = mutableListOf<Throwable>()
        val fallbacks = mutableListOf<Throwable>()
        val hooker = OfficialProviderInterceptHooker(
            interceptor = OfficialProviderInterceptor { call ->
                call.proceed()
                throw pluginError
            },
            onFallback = { fallbacks += it },
            onOriginalFailure = { originalFailures += it },
        )

        assertEquals("original", hooker.intercept(chain))
        assertEquals(1, chain.proceedCalls)
        assertTrue(originalFailures.isEmpty())
        assertEquals(1, fallbacks.size)
        assertSame(pluginError, fallbacks.single())
    }

    @Test
    fun describeOfficialProviderFailureIncludesTypeAndHandlesBlankMessage() {
        assertEquals(
            "ObfuscatedStreamResetException: stream was reset: CANCEL",
            describeOfficialProviderFailure(ObfuscatedStreamResetException("stream was reset: CANCEL")),
        )
        assertEquals("EOFException", describeOfficialProviderFailure(EOFException()))
        assertEquals("IllegalStateException", describeOfficialProviderFailure(IllegalStateException("   ")))
    }

    @Test
    fun hostLogsOriginalFailureAsWarnAndPluginFailureAsError() {
        data class LogEntry(val priority: Int, val tag: String?, val message: String, val error: Throwable?)

        val logs = mutableListOf<LogEntry>()
        var capturedHooker: XposedInterface.Hooker? = null
        val hookHandle = Proxy.newProxyInstance(
            XposedInterface.HookHandle::class.java.classLoader,
            arrayOf(XposedInterface.HookHandle::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "unhook" -> null
                else -> error("Unexpected HookHandle call: ${method.name}")
            }
        } as XposedInterface.HookHandle
        val hookBuilder = Proxy.newProxyInstance(
            XposedInterface.HookBuilder::class.java.classLoader,
            arrayOf(XposedInterface.HookBuilder::class.java),
        ) { _, method, args ->
            when (method.name) {
                "intercept" -> {
                    capturedHooker = args?.get(0) as XposedInterface.Hooker
                    hookHandle
                }
                else -> error("Unexpected HookBuilder call: ${method.name}")
            }
        } as XposedInterface.HookBuilder
        val framework = Proxy.newProxyInstance(
            XposedInterface::class.java.classLoader,
            arrayOf(XposedInterface::class.java),
        ) { _, method, args ->
            when (method.name) {
                "hook" -> hookBuilder
                "log" -> {
                    val values = requireNotNull(args)
                    logs += LogEntry(
                        priority = values[0] as Int,
                        tag = values[1] as String?,
                        message = values[2] as String,
                        error = values.getOrNull(3) as Throwable?,
                    )
                    null
                }
                else -> error("Unexpected framework call: ${method.name}")
            }
        } as XposedInterface
        val module = object : XposedModule() {}.apply { attachFramework(framework) {} }
        val host = OfficialProviderHookHost(
            module = module,
            targetClassLoader = javaClass.classLoader!!,
            packageName = "com.example.music",
            processName = "com.example.music",
        )
        try {
            val target = Any::class.java.getMethod("toString")
            var failInPlugin = false
            host.intercept(target) { call ->
                if (failInPlugin) throw IllegalStateException("plugin crash")
                call.proceed()
            }
            val hooker = requireNotNull(capturedHooker)

            val cancelFailure = ObfuscatedStreamResetException("stream was reset: CANCEL")
            assertSame(
                cancelFailure,
                assertThrows(IOException::class.java) { hooker.intercept(FakeChain(failure = cancelFailure)) },
            )
            // 后续其他原方法异常也不再被误报成插件回调错误。
            val eofFailure = EOFException()
            assertSame(
                eofFailure,
                assertThrows(EOFException::class.java) { hooker.intercept(FakeChain(failure = eofFailure)) },
            )

            failInPlugin = true
            assertEquals("original", hooker.intercept(FakeChain(result = "original")))

            val warnEntry = logs.single { it.priority == Log.WARN }
            assertNull(warnEntry.tag)
            assertNull(warnEntry.error)
            assertTrue(warnEntry.message.startsWith("[OfficialProviderHookHost] "))
            assertTrue(warnEntry.message.contains("原方法抛出异常，已原样抛出"))
            assertTrue(warnEntry.message.contains("ObfuscatedStreamResetException: stream was reset: CANCEL"))
            assertFalse(warnEntry.message.contains("回退"))

            val errorEntry = logs.single { it.priority == Log.ERROR }
            assertNull(errorEntry.tag)
            assertTrue(errorEntry.message.startsWith("[OfficialProviderHookHost] "))
            assertTrue(errorEntry.message.contains("拦截回调异常，已回退原调用结果"))
            assertTrue(errorEntry.message.contains("IllegalStateException: plugin crash"))
        } finally {
            host.dexWatchdogTimeoutScheduler?.shutdownNow()
        }
    }

    private class ObfuscatedStreamResetException(message: String) : IOException(message)

    private class FakeChain(
        private val receiver: Any? = "receiver",
        private val argumentList: List<Any?> = listOf("arg"),
        var result: Any? = "original",
        var failure: Throwable? = null,
        private val onProceed: (() -> Unit)? = null,
    ) : XposedInterface.Chain {
        var proceedCalls = 0
            private set
        var lastProceedArgs: Array<out Any?>? = null
            private set

        override fun getExecutable(): Executable = Any::class.java.getMethod("toString")

        override fun getThisObject(): Any? = receiver

        override fun getArgs(): List<Any?> = argumentList

        override fun getArg(index: Int): Any? = argumentList[index]

        override fun proceed(): Any? {
            onProceed?.invoke()
            proceedCalls += 1
            failure?.let { throw it }
            return result
        }

        override fun proceed(args: Array<out Any?>): Any? {
            proceedCalls += 1
            lastProceedArgs = args
            failure?.let { throw it }
            return result
        }

        override fun proceedWith(thisObject: Any): Any? {
            proceedCalls += 1
            failure?.let { throw it }
            return result
        }

        override fun proceedWith(thisObject: Any, args: Array<out Any?>): Any? {
            proceedCalls += 1
            lastProceedArgs = args
            failure?.let { throw it }
            return result
        }
    }
}
