/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.island

import android.annotation.SuppressLint
import android.content.Context
import android.view.animation.PathInterpolator
import org.json.JSONObject

/** 从当前系统插件读取 music_wave 的路径高度、缓动和循环时长，沿用 Standby 的画笔。 */
internal class StandbySystemWave private constructor(
    private val framesPerSecond: Float,
    private val period: Float,
    private val bars: List<List<Key>>,
) {
    private data class Key(val time: Float, val level: Float, val ease: PathInterpolator?)
    private val result = FloatArray(bars.size)

    fun sample(elapsedNanos: Long): FloatArray {
        val frame = ((elapsedNanos * 1e-9 * framesPerSecond) % period).toFloat()
        for (i in bars.indices) {
            val keys = bars[i]
            val index = keys.indexOfLast { it.time <= frame }.coerceAtLeast(0)
            val key = keys[index]
            val next = keys.getOrNull(index + 1)
            result[i] = if (next == null) key.level else {
                val t = ((frame - key.time) / (next.time - key.time)).coerceIn(0f, 1f)
                key.level + (next.level - key.level) * (key.ease?.getInterpolation(t) ?: t)
            }
        }
        return result
    }

    companion object {
        @SuppressLint("DiscouragedApi")
        fun load(context: Context): StandbySystemWave {
            val pkg = "miui.systemui.plugin"
            val res = context.packageManager.getResourcesForApplication(pkg)
            val id = res.getIdentifier("music_wave", "raw", pkg)
            return res.openRawResource(id).bufferedReader().use { parse(it.readText()) }
        }

        fun parse(json: String): StandbySystemWave {
            val root = JSONObject(json)
            val fps = root.getDouble("fr").toFloat()
            val start = root.getDouble("ip").toFloat()
            val period = root.getDouble("op").toFloat() - start
            require(fps > 0 && period > 0)
            val layers = root.getJSONArray("layers")
            val geometry = IslandRealRhythmGeometry
            val bars = (0 until layers.length()).map { layers.getJSONObject(it) }
                .filter { it.optInt("ty") == 4 }
                .sortedBy { it.getJSONObject("ks").getJSONObject("p").getJSONArray("k").getDouble(0) }
                .map { layer ->
                    val items = layer.getJSONArray("shapes").getJSONObject(0).getJSONArray("it")
                    val parts = (0 until items.length()).map { items.getJSONObject(it) }
                    val scale = parts.first { it.getString("ty") == "tr" }.getJSONObject("s").getJSONArray("k").getDouble(1) / 100
                    val path = parts.first { it.getString("ty") == "sh" }.getJSONObject("ks").getJSONArray("k")
                    require(path.length() >= 2)
                    (0 until path.length()).map { n ->
                        val key = path.getJSONObject(n)
                        val vertices = key.getJSONArray("s").getJSONObject(0).getJSONArray("v")
                        val y = (0 until vertices.length()).map { vertices.getJSONArray(it).getDouble(1) }
                        val height = ((y.max() - y.min()) * scale).toFloat()
                        val level = (height - geometry.MIN_HEIGHT) / (geometry.MAX_HEIGHT - geometry.MIN_HEIGHT)
                        val ease = if (key.has("o") && key.has("i")) {
                            val a = key.getJSONObject("o")
                            val b = key.getJSONObject("i")
                            PathInterpolator(a.getDouble("x").toFloat(), a.getDouble("y").toFloat(),
                                b.getDouble("x").toFloat(), b.getDouble("y").toFloat())
                        } else null
                        Key(key.getDouble("t").toFloat() - start, level.coerceIn(0f, 1f), ease)
                    }
                }
            require(bars.size == geometry.BAR_COUNT)
            return StandbySystemWave(fps, period, bars)
        }
    }
}
