package com.juren233.hyperlyricsenhanced.common.lyric

import com.juren233.hyperlyricsenhanced.lyric.model.LyricWord
import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.model.interfaces.IRichLyricLine
import java.text.BreakIterator
import java.util.Locale
import kotlin.math.abs

/**
 * 歌词行分割工具
 * 将 RichLyricLine 按像素宽度分割为左右两部分，保留词级 timing
 */
object RichLyricLineSplitter {

    data class SplitLineResult(
        val left: IRichLyricLine,
        val right: IRichLyricLine
    )

    internal fun separatedSplitWidthPx(textWidthPx: Float, leftMaxWidthPx: Float): Float =
        (textWidthPx / 2f).coerceIn(0f, leftMaxWidthPx.coerceAtLeast(0f))

    /** 每行单独测量。半行宽是目标，左槽放不下首个完整单元时由滚动显示。 */
    fun split(
        line: IRichLyricLine,
        leftMaxWidthPx: Float,
        measureMain: (String) -> Float,
        measureSecondary: (String) -> Float,
    ): SplitLineResult {
        val text = line.text ?: return SplitLineResult(line, RichLyricLine())
        val splitIndex = computeSplitIndex(text, leftMaxWidthPx, measureMain)
            ?: return SplitLineResult(line, RichLyricLine())

        // 分割主文本 words
        val (leftWords, rightWords) = splitWordsAtCharIndex(line.words, splitIndex)
        val lineEnd = effectiveLineEnd(line)
        val splitTime = resolveSplitTime(line, splitIndex, text.length, leftWords, rightWords)

        // 第二行按完整语义单元分割（英文按词，其他文本按字素）。
        // 翻译 timing 故意不沿用原整行 words：左/右半行必须和主句
        // 共用 splitTime，由 LyricLineAssembler 在各自时间窗内重建进度。
        fun supplementIndex(value: String?): Int? = value?.let {
            computeSplitIndex(it, leftMaxWidthPx, measureSecondary, secondary = true)
        }
        val translationSplitIndex = supplementIndex(line.translation)
        val transText = line.translation
        val leftTransText: String?
        val rightTransText: String?

        if (translationSplitIndex != null && !transText.isNullOrEmpty()) {
            leftTransText = transText.substring(0, translationSplitIndex).takeIf { it.isNotEmpty() }
            rightTransText = transText.substring(translationSplitIndex).takeIf { it.isNotEmpty() }
        } else if (!transText.isNullOrEmpty()) {
            leftTransText = transText
            rightTransText = null
        } else {
            leftTransText = null
            rightTransText = null
        }

        // 分割 secondary（按像素宽度独立计算）
        val secondarySplitIndex = supplementIndex(line.secondary)
        val secText = line.secondary
        val leftSecWords: List<LyricWord>?
        val rightSecWords: List<LyricWord>?
        val leftSecText: String?
        val rightSecText: String?

        if (secondarySplitIndex != null && !secText.isNullOrEmpty()) {
            if (!line.secondaryWords.isNullOrEmpty()) {
                val (lsw, rsw) = splitWordsAtCharIndex(line.secondaryWords, secondarySplitIndex)
                leftSecWords = lsw
                rightSecWords = rsw
                leftSecText = lsw.joinToString("") { it.text.orEmpty() }.takeIf { it.isNotEmpty() }
                rightSecText = rsw.joinToString("") { it.text.orEmpty() }.takeIf { it.isNotEmpty() }
            } else {
                leftSecWords = null
                rightSecWords = null
                leftSecText = secText.substring(0, secondarySplitIndex.coerceAtMost(secText.length)).takeIf { it.isNotEmpty() }
                rightSecText = secText.substring(secondarySplitIndex.coerceAtMost(secText.length)).takeIf { it.isNotEmpty() }
            }
        } else if (!secText.isNullOrEmpty()) {
            leftSecWords = line.secondaryWords
            rightSecWords = null
            leftSecText = secText
            rightSecText = null
        } else {
            leftSecWords = null
            rightSecWords = null
            leftSecText = null
            rightSecText = null
        }

        val romaSplitIndex = supplementIndex(line.roma)
        val leftRoma = line.roma?.let { roma ->
            if (romaSplitIndex == null) roma else roma.substring(0, romaSplitIndex)
        }?.takeIf { it.isNotEmpty() }
        val rightRoma = line.roma?.let { roma ->
            romaSplitIndex?.let(roma::substring)
        }?.takeIf { it.isNotEmpty() }

        val leftLine = RichLyricLine(
            begin = line.begin,
            end = splitTime,
            duration = (splitTime - line.begin).coerceAtLeast(0L),
            isAlignedRight = false,
            metadata = line.metadata,
            text = text.substring(0, splitIndex),
            words = leftWords,
            secondary = leftSecText,
            secondaryWords = leftSecWords,
            translation = leftTransText,
            translationWords = null,
            roma = leftRoma
        )

        val rightLine = RichLyricLine(
            begin = splitTime,
            end = lineEnd,
            duration = (lineEnd - splitTime).coerceAtLeast(0L),
            isAlignedRight = false,
            metadata = line.metadata,
            text = text.substring(splitIndex),
            words = rightWords,
            secondary = rightSecText,
            secondaryWords = rightSecWords,
            translation = rightTransText,
            translationWords = null,
            roma = rightRoma
        )

        return SplitLineResult(leftLine, rightLine)
    }

    /**
     * 按字符索引分割 words 列表，跨界 word 按字符比例插值 timing
     */
    private fun splitWordsAtCharIndex(
        words: List<LyricWord>?,
        charIndex: Int
    ): Pair<List<LyricWord>, List<LyricWord>> {
        if (words.isNullOrEmpty()) return Pair(emptyList(), emptyList())

        val leftWords = mutableListOf<LyricWord>()
        val rightWords = mutableListOf<LyricWord>()
        var charPos = 0

        for (word in words) {
            val wordText = word.text.orEmpty()
            val wordEnd = charPos + wordText.length

            when {
                wordEnd <= charIndex -> leftWords.add(word)
                charPos >= charIndex -> rightWords.add(word)
                else -> {
                    // 跨界 word：按字符比例插值 timing
                    val leftLen = charIndex - charPos
                    val rightLen = wordText.length - leftLen
                    val duration = word.end - word.begin
                    val splitMs = word.begin + (duration * leftLen) / wordText.length

                    if (leftLen > 0) {
                        leftWords.add(LyricWord(
                            begin = word.begin, end = splitMs, duration = splitMs - word.begin,
                            text = wordText.substring(0, leftLen), metadata = word.metadata
                        ))
                    }
                    if (rightLen > 0) {
                        rightWords.add(LyricWord(
                            begin = splitMs, end = word.end, duration = word.end - splitMs,
                            text = wordText.substring(leftLen), metadata = word.metadata
                        ))
                    }
                }
            }
            charPos = wordEnd
        }
        return Pair(leftWords, rightWords)
    }

    private fun computeSplitIndex(
        text: String,
        capacity: Float,
        measure: (String) -> Float,
        secondary: Boolean = false,
    ): Int? {
        if (text.length < 2) return null
        val target = separatedSplitWidthPx(measure(text), capacity)
        var low = 0
        var high = text.length
        while (low < high) {
            val middle = (low + high + 1) / 2
            if (measure(text.substring(0, middle)) <= target) low = middle else high = middle - 1
        }

        // 比较目标两侧完整单词或字素的实际宽度。没有可放入左槽的完整单元时允许滚动。
        fun imbalance(index: Int): Float {
            if (index !in 1 until text.length) return Float.POSITIVE_INFINITY
            val left = text.substring(0, index)
            val right = text.substring(index)
            if (left.isBlank() || right.isBlank()) return Float.POSITIVE_INFINITY
            val width = measure(left)
            if (width > capacity) return Float.POSITIVE_INFINITY
            return abs(width - measure(right))
        }
        if (secondary) {
            return SecondaryLyricTextUnits.adjustSplitIndex(text, low, ::imbalance)
                .takeIf { it in 1 until text.length }
        }
        val iterator = BreakIterator.getCharacterInstance(Locale.ROOT)
        iterator.setText(text)
        val before = if (iterator.isBoundary(low)) low else iterator.preceding(low)
        val after = iterator.following(low)
        val back = nearestSafeSplitIndexes(text, before)?.first ?: before
        val forward = nearestSafeSplitIndexes(text, after)?.second ?: after
        val index = if (back <= 0 || imbalance(forward) < imbalance(back)) forward else back
        return index.takeIf {
            it in 1 until text.length && text.substring(0, it).isNotBlank() && text.substring(it).isNotBlank()
        }
    }

    /**
     * 候选分割点落在词簇内部时，给出最近的两个安全边界（词簇起点与终点）；
     * 候选本身已是安全边界（空格/字素交界）时返回 null 表示无需调整。
     */
    internal fun nearestSafeSplitIndexes(text: String, index: Int): Pair<Int, Int>? {
        if (index <= 0 || index >= text.length) return null
        if (!isInsideWordCluster(text, index)) return null

        var backSplit = index
        while (backSplit > 0 && isInsideWordCluster(text, backSplit)) backSplit--

        var forwardSplit = index
        while (forwardSplit < text.length && isInsideWordCluster(text, forwardSplit)) forwardSplit++

        return backSplit to forwardSplit
    }

    private fun isInsideWordCluster(text: String, index: Int): Boolean {
        if (index <= 0 || index >= text.length) return false
        val before = text[index - 1]
        val after = text[index]
        return when {
            isWordClusterChar(before) -> isWordClusterChar(after) || isAttachedPunctuation(after)
            isAttachedPunctuation(before) -> isAttachedPunctuation(after)
            else -> false
        }
    }

    private fun isWordClusterChar(c: Char): Boolean =
        (c.code < 128 && c.isLetterOrDigit()) || isIntraWordConnector(c)

    /** 词内连接符：撇号（I'm）与连字符（well-known）两侧的字母同属一个词簇。 */
    private fun isIntraWordConnector(c: Char): Boolean = c == '\'' || c == '’' || c == '-'

    private fun isAttachedPunctuation(c: Char): Boolean =
        (c.code < 128 && c in ",.!?;:") || c == '…'

    internal fun resolveSplitTime(
        line: IRichLyricLine,
        splitIndex: Int,
        textLength: Int,
        leftWords: List<LyricWord>,
        rightWords: List<LyricWord>,
    ): Long {
        val lineEnd = effectiveLineEnd(line)
        val timedBoundary = rightWords.firstOrNull()?.begin
            ?: leftWords.lastOrNull()?.end
        if (timedBoundary != null && timedBoundary in line.begin..lineEnd) {
            return timedBoundary
        }
        if (lineEnd <= line.begin || textLength <= 0) return line.begin
        return line.begin + (lineEnd - line.begin) * splitIndex / textLength
    }

    private fun effectiveLineEnd(line: IRichLyricLine): Long = when {
        line.end > line.begin -> line.end
        line.duration > 0L -> line.begin + line.duration
        else -> line.begin
    }
}
