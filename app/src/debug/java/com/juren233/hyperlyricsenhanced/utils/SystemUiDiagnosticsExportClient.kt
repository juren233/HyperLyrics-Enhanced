/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.utils

import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.Bundle
import android.os.ResultReceiver
import com.juren233.hyperlyricsenhanced.common.bridge.sendBroadcastSharingIdentity
import com.juren233.hyperlyricsenhanced.common.diagnostics.SystemUiLyricDiagnosticsIpc
import com.juren233.hyperlyricsenhanced.root.diagnostics.SystemUiLyricDiagnosticBuffer
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume

/**
 * App 侧导出全部日志时向 SystemUI 按需拉取 Debug 诊断快照。
 *
 * 严格校验证书/UID、requestId 与负载上限，不信任未知 UID 或跨请求回调；
 * 失败或超时只输出失败原因，绝不阻断原日志导出。
 */
internal object SystemUiDiagnosticsExportClient {
    const val enabled: Boolean = true

    sealed interface FetchResult {
        data class Success(val payload: SystemUiLyricDiagnosticBuffer.DiagnosticsPayload) : FetchResult
        data class Failure(val reason: String) : FetchResult
    }

    suspend fun pullSectionLines(
        context: Context,
        timeoutMs: Long = SystemUiLyricDiagnosticsIpc.DEFAULT_TIMEOUT_MS,
    ): List<String> = when (val result = fetch(context, timeoutMs)) {
        is FetchResult.Success -> SystemUiLyricDiagnosticsIpc.formatReportLines(result.payload)
        is FetchResult.Failure -> listOf("SystemUI 诊断拉取失败: reason=${result.reason}")
    }

    suspend fun fetch(
        context: Context,
        timeoutMs: Long = SystemUiLyricDiagnosticsIpc.DEFAULT_TIMEOUT_MS,
        callingUidProvider: () -> Int = Binder::getCallingUid,
        resolveSystemUiUid: (Context) -> Int = { ctx ->
            SystemUiLyricDiagnosticsIpc.resolvePackageUid(ctx, SystemUiLyricDiagnosticsIpc.SYSTEM_UI_PACKAGE)
        },
        requestIdGenerator: () -> String = SystemUiLyricDiagnosticsIpc::newRequestId,
        maxWireBytes: Int = SystemUiLyricDiagnosticsIpc.MAX_WIRE_BYTES,
        maxRawBytes: Int = SystemUiLyricDiagnosticsIpc.MAX_RAW_PAYLOAD_BYTES,
        sendBroadcast: (Context, Intent) -> Unit = { ctx, intent ->
            ctx.sendBroadcastSharingIdentity(intent)
        },
    ): FetchResult {
        val expectedSystemUiUid = resolveSystemUiUid(context)
        if (expectedSystemUiUid < 0) {
            return FetchResult.Failure("systemui_uid_unavailable")
        }

        val requestId = requestIdGenerator()
        val lastRejectedReason = AtomicReference<String?>(null)
        val completed = AtomicBoolean(false)

        val result = withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<FetchResult> { continuation ->
                val cancelled = AtomicBoolean(false)
                continuation.invokeOnCancellation {
                    cancelled.set(true)
                    completed.set(true)
                }

                // ResultReceiver(null) 在 Binder 线程同步回调，才能拿到真实的 Binder.getCallingUid()
                val receiver = object : ResultReceiver(null) {
                    override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                        if (cancelled.get() || completed.get()) return
                        val callerUid = runCatching(callingUidProvider).getOrDefault(-1)
                        if (callerUid < 0 || callerUid != expectedSystemUiUid) {
                            lastRejectedReason.compareAndSet(
                                null,
                                "untrusted_callback_uid(caller=$callerUid,expected=$expectedSystemUiUid)",
                            )
                            return
                        }
                        if (resultData == null) {
                            lastRejectedReason.compareAndSet(null, "empty_result_bundle")
                            return
                        }
                        val responseRequestId = resultData.getString(SystemUiLyricDiagnosticsIpc.KEY_REQUEST_ID)
                        if (responseRequestId != requestId) {
                            lastRejectedReason.compareAndSet(
                                null,
                                "request_id_mismatch(expected=$requestId,actual=${responseRequestId ?: "null"})",
                            )
                            return
                        }
                        val hostToken = SystemUiLyricDiagnosticsIpc.hostToken(resultData)
                        if (hostToken == null) {
                            lastRejectedReason.compareAndSet(null, "missing_host_token")
                            return
                        }

                        val resolved: FetchResult = when (resultCode) {
                            SystemUiLyricDiagnosticsIpc.RESULT_ERROR -> {
                                val errorReason = resultData
                                    .getString(SystemUiLyricDiagnosticsIpc.KEY_ERROR_REASON)
                                    ?.takeIf { it.isNotBlank() }
                                    ?: "unknown"
                                FetchResult.Failure("systemui_error:$errorReason")
                            }
                            SystemUiLyricDiagnosticsIpc.RESULT_OK -> {
                                val wireBytes = resultData.getByteArray(SystemUiLyricDiagnosticsIpc.KEY_PAYLOAD_BYTES)
                                if (wireBytes == null) {
                                    FetchResult.Failure("missing_payload_bytes")
                                } else {
                                    when (
                                        val decoded = SystemUiLyricDiagnosticsIpc.decodeBoundedPayload(
                                            wireBytes = wireBytes,
                                            maxWireBytes = maxWireBytes,
                                            maxRawBytes = maxRawBytes,
                                        )
                                    ) {
                                        is SystemUiLyricDiagnosticsIpc.DecodeResult.Ok ->
                                            FetchResult.Success(decoded.payload)
                                        is SystemUiLyricDiagnosticsIpc.DecodeResult.Error ->
                                            FetchResult.Failure(decoded.reason)
                                    }
                                }
                            }
                            else -> {
                                lastRejectedReason.compareAndSet(null, "unexpected_result_code:$resultCode")
                                return
                            }
                        }

                        if (completed.compareAndSet(false, true) && continuation.isActive) {
                            continuation.resume(resolved)
                        }
                    }
                }

                val intent = SystemUiLyricDiagnosticsIpc.createRequestIntent(requestId, receiver)
                runCatching { sendBroadcast(context, intent) }.onFailure { error ->
                    if (completed.compareAndSet(false, true) && continuation.isActive) {
                        continuation.resume(
                            FetchResult.Failure("broadcast_send_failed:${error.javaClass.simpleName}"),
                        )
                    }
                }
            }
        }

        if (result != null) return result
        completed.set(true)
        val rejected = lastRejectedReason.get()
        return if (rejected != null) {
            FetchResult.Failure("rejected_or_timed_out:$rejected")
        } else {
            FetchResult.Failure("timeout_no_response(${timeoutMs}ms)")
        }
    }
}
