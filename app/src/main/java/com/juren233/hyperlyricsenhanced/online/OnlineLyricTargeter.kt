package com.juren233.hyperlyricsenhanced.online

import android.content.Context
import com.juren233.hyperlyricsenhanced.common.lyric.AppleMissingLyricsSourceStatus
import com.juren233.hyperlyricsenhanced.common.lyric.RomanizationPolicy
import com.juren233.hyperlyricsenhanced.common.lyric.OnlineTranslationContentPolicy
import com.juren233.hyperlyricsenhanced.lyric.LrcLine
import com.juren233.hyperlyricsenhanced.online.cache.CachedSearchSource
import com.juren233.hyperlyricsenhanced.online.cache.OnlineLyricCacheSong
import com.juren233.hyperlyricsenhanced.online.cache.OnlineLyricCacheRequest
import com.juren233.hyperlyricsenhanced.online.model.LyricsLine
import com.juren233.hyperlyricsenhanced.online.model.LyricsResult
import com.juren233.hyperlyricsenhanced.online.model.SearchSource
import com.juren233.hyperlyricsenhanced.online.model.SongSearchResult
import com.juren233.hyperlyricsenhanced.online.model.Source
import com.juren233.hyperlyricsenhanced.online.utils.ChineseUtils
import com.juren233.hyperlyricsenhanced.utils.LogManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.text.Normalizer
import kotlin.math.abs

object OnlineLyricTargeter {
    private const val TIMEOUT_MS = 5000L
    private const val PASS_SCORE = 85
    internal const val NEAR_MISS_MIN_SCORE = 50
    internal const val STRONG_DURATION_TOLERANCE_MS = 1_500L

    /**
     * 低于 [PASS_SCORE] 但仍可能由强身份（标题精确相等 + 时长接近）
     * 和歌词重叠校验放行的候选。歌词已在此处抓取，由调用方做最终验证。
     */
    data class NearMissCandidate(
        val score: Int,
        val lines: List<LrcLine>,
        val durationVerified: Boolean,
    )

    data class FetchOutcome(
        val lines: List<LrcLine>? = null,
        val wordLines: List<LyricsLine>? = null,
        val nearMiss: NearMissCandidate? = null,
        val sourceStatuses: List<AppleMissingLyricsSourceStatus> = emptyList(),
        val selectedSource: Source? = null,
        val rawAppleTtml: String? = null,
        val sourceLyricId: String? = null,
        val sourceLyricSha256: String? = null,
    )

    suspend fun fetchBestLyric(
        context: Context,
        pkgName: String,
        title: String,
        artist: String,
        durationMs: Long,
        originalTitle: String? = null,
        originalArtist: String? = null,
        preferOriginalMetadata: Boolean = false,
        preferredSource: Source? = null,
        requireTranslation: Boolean = false,
        fallbackToOtherSources: Boolean = true,
        sourceOrder: List<Source>? = null,
        statusSourceOrder: List<Source>? = null,
        album: String? = null,
        originalAlbum: String? = null,
        collectSourceStatuses: Boolean = false,
        requireExactVersion: Boolean = false,
        cacheSong: OnlineLyricCacheSong? = null,
        raceSources: Boolean = false,
        onProgress: (suspend (FetchOutcome) -> Unit)? = null,
    ): List<LrcLine>? = fetchBestLyricWithNearMiss(
        context = context,
        pkgName = pkgName,
        title = title,
        artist = artist,
        durationMs = durationMs,
        originalTitle = originalTitle,
        originalArtist = originalArtist,
        preferOriginalMetadata = preferOriginalMetadata,
        preferredSource = preferredSource,
        requireTranslation = requireTranslation,
        fallbackToOtherSources = fallbackToOtherSources,
        sourceOrder = sourceOrder,
        statusSourceOrder = statusSourceOrder,
        album = album,
        originalAlbum = originalAlbum,
        collectSourceStatuses = collectSourceStatuses,
        requireExactVersion = requireExactVersion,
        cacheSong = cacheSong,
        raceSources = raceSources,
        onProgress = onProgress,
    ).lines

    suspend fun fetchBestLyricWithNearMiss(
        context: Context,
        pkgName: String,
        title: String,
        artist: String,
        durationMs: Long,
        originalTitle: String? = null,
        originalArtist: String? = null,
        preferOriginalMetadata: Boolean = false,
        preferredSource: Source? = null,
        requireTranslation: Boolean = false,
        fallbackToOtherSources: Boolean = true,
        sourceOrder: List<Source>? = null,
        statusSourceOrder: List<Source>? = null,
        album: String? = null,
        originalAlbum: String? = null,
        collectSourceStatuses: Boolean = false,
        allowArtistIdentityNearMiss: Boolean = false,
        requireExactVersion: Boolean = false,
        /** The song this search's cached responses are filed under; null derives one from the query. */
        cacheSong: OnlineLyricCacheSong? = null,
        /** Sources picked by hand: their remembered misses are asked again. */
        retryMissSources: Set<Source> = emptySet(),
        /**
         * 「自动」来源：搜索源同时开始，先到先得、逐字优先（见 [SearchSourceRaceSelection]）；
         * 关闭时按 [sourceOrder] 取第一个通过的来源。
         */
        raceSources: Boolean = false,
        /** 赛马中途的升级（先到的结果、之后替换它的逐字结果），最终结果仍是返回值。 */
        onProgress: (suspend (FetchOutcome) -> Unit)? = null,
    ): FetchOutcome {
        val outcome = performSearch(
            context = context,
            pkgName = pkgName,
            title = title,
            artist = artist,
            durationMs = durationMs,
            originalTitle = originalTitle,
            originalArtist = originalArtist,
            preferOriginalMetadata = preferOriginalMetadata,
            preferredSource = preferredSource,
            requireTranslation = requireTranslation,
            fallbackToOtherSources = fallbackToOtherSources,
            sourceOrder = sourceOrder,
            statusSourceOrder = statusSourceOrder,
            album = album,
            originalAlbum = originalAlbum,
            collectSourceStatuses = collectSourceStatuses,
            requireExactVersion = requireExactVersion,
            allowArtistIdentityNearMiss = allowArtistIdentityNearMiss,
            cacheRequest = OnlineLyricCacheRequest(
                song = cacheSong ?: OnlineLyricCacheSong.forQuery(pkgName, title, artist, durationMs, album),
                retryMissSources = retryMissSources,
            ),
            raceSources = raceSources,
            onProgress = onProgress,
        )
        if (outcome.lines != null) {
            return FetchOutcome(
                lines = outcome.lines,
                wordLines = outcome.wordLines,
                sourceStatuses = outcome.sourceStatuses,
                selectedSource = outcome.selectedSource,
            )
        }
        val nearMiss = outcome.nearMiss ?: return FetchOutcome(
            sourceStatuses = outcome.sourceStatuses,
        )
        val lyricsResult = withTimeoutOrNull(TIMEOUT_MS) {
            try {
                nearMiss.source.getLyrics(nearMiss.song)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LogManager.w(
                    "OnlineTargeter",
                    "获取近失候选歌词异常: 源=${nearMiss.source.sourceType.name}, ${e.message}",
                )
                null
            }
        }
        if (lyricsResult == null ||
            (lyricsResult.original.isEmpty() && lyricsResult.translated.isNullOrEmpty())
        ) {
            return FetchOutcome(sourceStatuses = outcome.sourceStatuses)
        }
        val lines = toLrcLines(lyricsResult)
        if (lines.isEmpty()) return FetchOutcome()
        (nearMiss.source as? CachedSearchSource)?.confirm(nearMiss.song, nearMiss.score, lyricsResult)
        if (requireTranslation && lines.none {
                OnlineTranslationContentPolicy.isMeaningful(it.translation)
            }
        ) {
            return FetchOutcome(sourceStatuses = outcome.sourceStatuses)
        }
        val wordLines = toWordLines(lyricsResult)
        LogManager.d(
            "OnlineTargeter",
            "近失候选歌词: 源=${nearMiss.source.sourceType.name}, " +
                "得分=${nearMiss.score}, 行数=${lines.size}, " +
                "时长已校验=${nearMiss.durationVerified}",
        )
        return FetchOutcome(
            lines = lines,
            wordLines = wordLines,
            nearMiss = NearMissCandidate(
                score = nearMiss.score,
                lines = lines,
                durationVerified = nearMiss.durationVerified,
            ),
            sourceStatuses = mergeStatuses(
                outcome.sourceStatuses,
                statusFor(nearMiss.source.sourceType, lyricsResult, lines),
            ),
            selectedSource = nearMiss.source.sourceType,
        )
    }

    private suspend fun performSearch(
        context: Context,
        pkgName: String,
        title: String,
        artist: String,
        durationMs: Long,
        originalTitle: String?,
        originalArtist: String?,
        preferOriginalMetadata: Boolean,
        preferredSource: Source?,
        requireTranslation: Boolean,
        fallbackToOtherSources: Boolean,
        sourceOrder: List<Source>?,
        statusSourceOrder: List<Source>?,
        album: String?,
        originalAlbum: String?,
        collectSourceStatuses: Boolean,
        allowArtistIdentityNearMiss: Boolean = false,
        requireExactVersion: Boolean = false,
        cacheRequest: OnlineLyricCacheRequest,
        raceSources: Boolean,
        onProgress: (suspend (FetchOutcome) -> Unit)?,
    ): SearchOutcome {
        val ne = LyricApiProvider.getNeSource(context)
        val qm = LyricApiProvider.qmSource
        val cache = CachedSearchSource.cacheFor(context)
        val sourcesByType = mapOf(
            Source.NE to ne,
            Source.QM to qm,
            Source.KUWO to LyricApiProvider.kuwoSource,
            Source.KUGOU to LyricApiProvider.kugouSource,
        ).mapValues { (_, source) -> CachedSearchSource(source, cache, cacheRequest) }
        // TTML 目录源按平台 ID 直取，不参与歌名搜索；它们由调用方单独处理。
        val requestedSourceOrder = sourceOrder?.distinct().orEmpty()
        val resolvedSourceOrder = if (requestedSourceOrder.isEmpty()) {
            resolveSourceOrder(
                pkgName = pkgName,
                preferredSource = preferredSource,
                fallbackToOtherSources = fallbackToOtherSources,
            )
        } else {
            requestedSourceOrder.filterNot(Source::isTtmlCatalog)
        }
        val sources = resolvedSourceOrder.mapNotNull(sourcesByType::get)
        val searchedSourceTypes = resolvedSourceOrder.toSet()
        val statusOnlySources = statusSourceOrder?.filterNot(Source::isTtmlCatalog)
            ?.distinct()
            .orEmpty()
            .filterNot(searchedSourceTypes::contains)
            .mapNotNull(sourcesByType::get)

        val resolvedTitle = originalTitle?.takeIf { it.isNotBlank() } ?: title
        val resolvedArtist = originalArtist?.takeIf { it.isNotBlank() } ?: artist
        val hasDistinctOriginalMetadata = shouldRetryWithOriginalMetadata(
            title,
            artist,
            originalTitle,
            originalArtist,
        )
        val searches = resolveMetadataSearchOrder(
            preferOriginalMetadata = preferOriginalMetadata,
            hasDistinctOriginalMetadata = hasDistinctOriginalMetadata,
        ).map { useOriginalMetadata ->
            if (useOriginalMetadata) {
                SearchMetadata(resolvedTitle, resolvedArtist, "Apple 内部原名")
            } else {
                SearchMetadata(title, artist, "当前元数据")
            }
        }
        var bestNearMiss: NearMiss? = null
        val allSourceStatuses = linkedMapOf<Source, AppleMissingLyricsSourceStatus>()
        searches.forEachIndexed { index, metadata ->
            if (index > 0 && metadata.label == "Apple 内部原名") {
                LogManager.d(
                    "OnlineTargeter",
                    "使用 Apple 内部原名重试: ${metadata.title} / ${metadata.artist}"
                )
            }
            val outcome = searchSources(
                context = context,
                sources = sources,
                title = metadata.title,
                artist = metadata.artist,
                durationMs = durationMs,
                requireTranslation = requireTranslation,
                metadataLabel = metadata.label,
                album = album,
                originalAlbum = originalAlbum,
                collectSourceStatuses = collectSourceStatuses,
                requireExactVersion = requireExactVersion,
                allowArtistIdentityNearMiss = allowArtistIdentityNearMiss,
                statusSources = if (index == 0) statusOnlySources else emptyList(),
                raceSources = raceSources,
                onProgress = onProgress,
            )
            if (collectSourceStatuses) {
                outcome.sourceStatuses.forEach { status -> allSourceStatuses.mergeStatus(status) }
            }
            if (outcome.lines != null) {
                if (!collectSourceStatuses) {
                    return SearchOutcome(
                        lines = outcome.lines,
                        wordLines = outcome.wordLines,
                        selectedSource = outcome.selectedSource,
                        sourceStatuses = allSourceStatuses.values.toList(),
                    )
                }
                return SearchOutcome(
                    lines = outcome.lines,
                    wordLines = outcome.wordLines,
                    sourceStatuses = allSourceStatuses.values.toList(),
                    selectedSource = outcome.selectedSource,
                )
            }
            if (outcome.nearMiss != null) {
                bestNearMiss = if (bestNearMiss == null) {
                    outcome.nearMiss
                } else {
                    preferNearMiss(bestNearMiss, outcome.nearMiss)
                }
            }
        }
        return SearchOutcome(
            nearMiss = bestNearMiss,
            sourceStatuses = allSourceStatuses.values.toList(),
            selectedSource = bestNearMiss?.source?.sourceType,
        )
    }

    private suspend fun searchSources(
        context: Context,
        sources: List<SearchSource>,
        title: String,
        artist: String,
        durationMs: Long,
        requireTranslation: Boolean,
        metadataLabel: String,
        album: String?,
        originalAlbum: String?,
        collectSourceStatuses: Boolean,
        statusSources: List<SearchSource> = emptyList(),
        allowArtistIdentityNearMiss: Boolean = false,
        requireExactVersion: Boolean = false,
        raceSources: Boolean = false,
        onProgress: (suspend (FetchOutcome) -> Unit)? = null,
    ): SearchOutcome {

        val keyword = "$title $artist"
        val albumKeyword = originalAlbum?.trim()?.takeIf(String::isNotEmpty)
        val fallbackKeyword = if (albumKeyword == null) title else "$title $albumKeyword"
        LogManager.d(
            "OnlineTargeter",
            "正在搜索: 类型=$metadataLabel, 关键词=\"$keyword\", " +
                "源顺序=${sources.joinToString { it.sourceType.name }}"
        )

        val cleanLocalTitle = cleanString(context, title)
        val localArtists = splitArtists(artist).map { cleanString(context, it) }
        val multiCredit = isMultiCreditArtist(localArtists)
        val cleanLocalAlbum = normalizeAlbum(context, album.orEmpty())
        LogManager.d(
            "OnlineTargeter",
            "专辑比对: 类型=$metadataLabel, 原始专辑=\"$album\", " +
                "归一化=\"$cleanLocalAlbum\""
        )
        val featureKeywords = listOf("live", "remastered", "翻唱", "cover")
        val localFeatures = if (requireExactVersion) versionFeatures(title) else
            featureKeywords.filter { title.lowercase().contains(it) }
        // 用未清洗的歌名取版本标记：cleanString 会删掉括号，「Young (KOYU Remix)」清洗后与「Young」相同。
        val localVersionFeatures = versionFeatures(title).toSet()

        if (raceSources && sources.size > 1) {
            return raceSearchSources(
                sources = sources,
                statusSources = statusSources,
                collectSourceStatuses = collectSourceStatuses,
                metadataLabel = metadataLabel,
                multiCredit = multiCredit,
                allowArtistIdentityNearMiss = allowArtistIdentityNearMiss,
                onProgress = onProgress,
            ) { source, allowFallbackRetry ->
                evaluateSource(
                    context = context,
                    source = source,
                    title = title,
                    keyword = keyword,
                    fallbackKeyword = fallbackKeyword,
                    artist = artist,
                    durationMs = durationMs,
                    requireTranslation = requireTranslation,
                    metadataLabel = metadataLabel,
                    cleanLocalTitle = cleanLocalTitle,
                    localArtists = localArtists,
                    localFeatures = localFeatures,
                    localVersionFeatures = localVersionFeatures,
                    cleanLocalAlbum = cleanLocalAlbum,
                    requireExactVersion = requireExactVersion,
                    multiCredit = multiCredit,
                    allowFallbackRetry = allowFallbackRetry,
                )
            }
        }

        val parallelEvaluations = if (collectSourceStatuses) {
            val candidateTypes = sources.mapTo(linkedSetOf()) { it.sourceType }
            val statusOnlyWork = statusSources
                .filterNot { it.sourceType in candidateTypes }
            val work = buildList {
                sources.forEach { add(it to true) }
                statusOnlyWork.forEach { add(it to false) }
            }
            coroutineScope {
                val evaluations = work.associate { (source, allowFallbackRetry) ->
                    source.sourceType to async {
                        source.sourceType to evaluateSource(
                            context = context,
                            source = source,
                            title = title,
                            keyword = keyword,
                            fallbackKeyword = fallbackKeyword,
                            artist = artist,
                            durationMs = durationMs,
                            requireTranslation = requireTranslation,
                            metadataLabel = metadataLabel,
                            cleanLocalTitle = cleanLocalTitle,
                            localArtists = localArtists,
                            localFeatures = localFeatures,
                            localVersionFeatures = localVersionFeatures,
                            cleanLocalAlbum = cleanLocalAlbum,
                            requireExactVersion = requireExactVersion,
                            multiCredit = multiCredit,
                            allowFallbackRetry = allowFallbackRetry,
                        )
                    }
                }
                if (
                    shouldWaitForStatusOnlySources(
                        candidateSourceCount = sources.size,
                        statusOnlySourceCount = statusOnlyWork.size,
                    )
                ) {
                    evaluations.values.awaitAll().toMap()
                } else {
                    // 严格歌词源切换只需要等待目标源。其他来源的状态已有历史值，
                    // 不能让无关网络请求把目标行长期卡在「获取中」。
                    val candidateResults = sources.associate { source ->
                        evaluations.getValue(source.sourceType).await()
                    }
                    statusOnlyWork.forEach { source ->
                        evaluations[source.sourceType]?.cancel()
                    }
                    candidateResults
                }
            }
        } else {
            emptyMap()
        }

        var bestScore = -1
        var bestNearMiss: NearMiss? = null
        var selectedSuccess: SourceAttempt? = null
        val sourceStatuses = linkedMapOf<Source, AppleMissingLyricsSourceStatus>()

        for (source in sources) {
            val evaluation = if (collectSourceStatuses) {
                parallelEvaluations.getValue(source.sourceType)
            } else {
                evaluateSource(
                    context = context,
                    source = source,
                    title = title,
                    keyword = keyword,
                    fallbackKeyword = fallbackKeyword,
                    artist = artist,
                    durationMs = durationMs,
                    requireTranslation = requireTranslation,
                    metadataLabel = metadataLabel,
                    cleanLocalTitle = cleanLocalTitle,
                    localArtists = localArtists,
                    localFeatures = localFeatures,
                    localVersionFeatures = localVersionFeatures,
                    cleanLocalAlbum = cleanLocalAlbum,
                    requireExactVersion = requireExactVersion,
                    multiCredit = multiCredit,
                    allowFallbackRetry = true,
                )
            }
            var attempt = evaluation.attempt
            if (collectSourceStatuses) {
                evaluation.statuses.forEach { status -> sourceStatuses.mergeStatus(status) }
            }
            if (attempt.lines != null) {
                val timed = hasTimedOnlineLyrics(attempt.lines, attempt.wordLines)
                if (selectedSuccess == null) {
                    selectedSuccess = attempt
                } else if (!hasTimedOnlineLyrics(selectedSuccess.lines, selectedSuccess.wordLines) && timed) {
                    selectedSuccess = attempt
                }
                if (!collectSourceStatuses && timed) {
                    return SearchOutcome(
                        lines = attempt.lines,
                        wordLines = attempt.wordLines,
                        selectedSource = source.sourceType,
                    )
                }
            }
            if (attempt.song != null) {
                if (attempt.score > bestScore) bestScore = attempt.score
                if (!attempt.passAttempted) {
                    nearMissFor(source, attempt, multiCredit, allowArtistIdentityNearMiss)
                        ?.let { nearMiss ->
                            bestNearMiss = if (bestNearMiss == null) {
                                nearMiss
                            } else {
                                preferNearMiss(bestNearMiss, nearMiss)
                            }
                        }
                }
            }
        }
        if (collectSourceStatuses) {
            // 补充歌词弹窗要求每个来源都给出「已检索到」或「检索失败」，
            // 不能因为某来源不在候选顺序里就显示「未检索」。这里只补状态，
            // 不参与歌词/近失候选选择。
            statusSources.forEach { statusSource ->
                parallelEvaluations[statusSource.sourceType]
                    ?.statuses
                    ?.forEach { status -> sourceStatuses.mergeStatus(status) }
            }
        }
        if (selectedSuccess == null) {
            LogManager.d(
                "OnlineTargeter",
                "歌词未命中: 类型=$metadataLabel, 最佳得分=$bestScore, 阈值=$PASS_SCORE"
            )
        }
        return SearchOutcome(
            lines = selectedSuccess?.lines,
            wordLines = selectedSuccess?.wordLines,
            nearMiss = bestNearMiss,
            sourceStatuses = sourceStatuses.values.toList(),
            selectedSource = selectedSuccess?.song?.source ?: bestNearMiss?.source?.sourceType,
        )
    }

    private data class SourceEvaluation(
        val attempt: SourceAttempt,
        val statuses: List<AppleMissingLyricsSourceStatus>,
    )

    /**
     * 「自动」来源的搜索源赛马：所有来源同时开始，按到达顺序交给 [SearchSourceRaceSelection]。
     * 选择每变一次且还有来源没答完，就经 [onProgress] 先交出去。同类（同为逐字或同为逐行）评分更高的会替换先到的，
     * 所以要等所有来源答完才有定论。没有来源通过时，近失候选照旧在全部答完后裁决。
     */
    private suspend fun raceSearchSources(
        sources: List<SearchSource>,
        statusSources: List<SearchSource>,
        collectSourceStatuses: Boolean,
        metadataLabel: String,
        multiCredit: Boolean,
        allowArtistIdentityNearMiss: Boolean,
        onProgress: (suspend (FetchOutcome) -> Unit)?,
        evaluate: suspend (source: SearchSource, allowFallbackRetry: Boolean) -> SourceEvaluation,
    ): SearchOutcome = coroutineScope {
        val candidateTypes = sources.mapTo(linkedSetOf()) { it.sourceType }
        val statusOnly = if (collectSourceStatuses) {
            statusSources.filterNot { it.sourceType in candidateTypes }
        } else {
            emptyList()
        }
        val work = sources.map { it to true } + statusOnly.map { it to false }
        val completions = Channel<Pair<SearchSource, SourceEvaluation>>(Channel.UNLIMITED)
        work.forEach { (source, allowFallbackRetry) ->
            launch { completions.send(source to evaluate(source, allowFallbackRetry)) }
        }
        val evaluations = mutableMapOf<Source, SourceEvaluation>()
        // 来源状态按来源顺序合并，与到达先后无关。
        fun statusesSoFar(): List<AppleMissingLyricsSourceStatus> {
            if (!collectSourceStatuses) return emptyList()
            val merged = linkedMapOf<Source, AppleMissingLyricsSourceStatus>()
            work.forEach { (source, _) ->
                evaluations[source.sourceType]?.statuses?.forEach { merged.mergeStatus(it) }
            }
            return merged.values.toList()
        }
        val selection = SearchSourceRaceSelection<Pair<Source, SourceAttempt>>(
            wordTimed = { (_, attempt) -> isWordTimedOnlineLyrics(attempt.wordLines) },
            score = { (_, attempt) -> attempt.score },
            timed = { (_, attempt) -> hasTimedOnlineLyrics(attempt.lines, attempt.wordLines) },
        )
        var bestScore = -1
        var bestNearMiss: NearMiss? = null
        var pending = work.size
        while (pending > 0) {
            val (source, evaluation) = completions.receive()
            pending--
            evaluations[source.sourceType] = evaluation
            if (source.sourceType !in candidateTypes) continue
            val attempt = evaluation.attempt
            if (attempt.song != null && attempt.score > bestScore) bestScore = attempt.score
            if (attempt.lines != null) {
                if (selection.offer(source.sourceType to attempt)) {
                    LogManager.d(
                        "OnlineTargeter",
                        "赛马选中: 类型=$metadataLabel, 源=${source.sourceType.name}, " +
                            "逐字=${isWordTimedOnlineLyrics(attempt.wordLines)}, " +
                            "得分=${attempt.score}, 未答=$pending",
                    )
                    if (pending > 0) {
                        onProgress?.invoke(
                            FetchOutcome(
                                lines = attempt.lines,
                                wordLines = attempt.wordLines,
                                sourceStatuses = statusesSoFar(),
                                selectedSource = source.sourceType,
                            )
                        )
                    }
                }
            } else if (attempt.song != null && !attempt.passAttempted) {
                nearMissFor(source, attempt, multiCredit, allowArtistIdentityNearMiss)?.let { nearMiss ->
                    bestNearMiss = bestNearMiss?.let { preferNearMiss(it, nearMiss) } ?: nearMiss
                }
            }
        }
        val selected = selection.selected
        if (selected == null) {
            LogManager.d(
                "OnlineTargeter",
                "歌词未命中: 类型=$metadataLabel, 最佳得分=$bestScore, 阈值=$PASS_SCORE"
            )
        }
        SearchOutcome(
            lines = selected?.second?.lines,
            wordLines = selected?.second?.wordLines,
            nearMiss = bestNearMiss,
            sourceStatuses = statusesSoFar(),
            selectedSource = selected?.first ?: bestNearMiss?.source?.sourceType,
        )
    }

    private suspend fun evaluateSource(
        context: Context,
        source: SearchSource,
        title: String,
        keyword: String,
        fallbackKeyword: String,
        artist: String,
        durationMs: Long,
        requireTranslation: Boolean,
        metadataLabel: String,
        cleanLocalTitle: String,
        localArtists: List<String>,
        localFeatures: List<String>,
        localVersionFeatures: Set<String>,
        cleanLocalAlbum: String,
        requireExactVersion: Boolean,
        multiCredit: Boolean,
        allowFallbackRetry: Boolean,
    ): SourceEvaluation {
        val sourceKeyword = if (source.sourceType == Source.KUGOU && artist.isNotBlank()) {
            "$artist - $title"
        } else {
            keyword
        }
        val statuses = mutableListOf<AppleMissingLyricsSourceStatus>()
        var attempt = scoreSource(
            context = context,
            source = source,
            keyword = sourceKeyword,
            leadingResults = { metadataCandidates(source, title, artist, durationMs) },
            durationMs = durationMs,
            requireTranslation = requireTranslation,
            metadataLabel = metadataLabel,
            cleanLocalTitle = cleanLocalTitle,
            localArtists = localArtists,
            localFeatures = localFeatures,
            localVersionFeatures = localVersionFeatures,
            cleanLocalAlbum = cleanLocalAlbum,
            requireExactVersion = requireExactVersion,
        )
        statuses += attempt.status
        if (allowFallbackRetry && attempt.lines == null && !attempt.passAttempted) {
            for (variant in artistSearchVariants(artist)) {
                val variantKeyword = if (source.sourceType == Source.KUGOU) {
                    "$variant - $title"
                } else {
                    "$title $variant"
                }
                LogManager.d(
                    "OnlineTargeter",
                    "候选未命中，使用歌手净化关键词重试: " +
                        "源=${source.sourceType.name}, 关键词=\"$variantKeyword\"",
                )
                val retry = scoreSource(
                    context = context,
                    source = source,
                    keyword = variantKeyword,
                    durationMs = durationMs,
                    requireTranslation = requireTranslation,
                    metadataLabel = metadataLabel,
                    cleanLocalTitle = cleanLocalTitle,
                    localArtists = localArtists,
                    localFeatures = localFeatures,
                    localVersionFeatures = localVersionFeatures,
                    cleanLocalAlbum = cleanLocalAlbum,
                    requireExactVersion = requireExactVersion,
                )
                statuses += retry.status
                attempt = betterSourceAttempt(attempt, retry)
                if (attempt.lines != null || attempt.passAttempted) break
            }
        }
        if (
            allowFallbackRetry &&
            multiCredit &&
            !attempt.passAttempted &&
            (attempt.song == null || !attempt.artistMatched)
        ) {
            LogManager.d(
                "OnlineTargeter",
                "多人署名候选无歌手交集，使用歌曲名+原名专辑降级重试: " +
                    "源=${source.sourceType.name}, 关键词=\"$fallbackKeyword\"",
            )
            val retry = scoreSource(
                context = context,
                source = source,
                keyword = fallbackKeyword,
                durationMs = durationMs,
                requireTranslation = requireTranslation,
                metadataLabel = metadataLabel,
                cleanLocalTitle = cleanLocalTitle,
                localArtists = localArtists,
                localFeatures = localFeatures,
                localVersionFeatures = localVersionFeatures,
                cleanLocalAlbum = cleanLocalAlbum,
                requireExactVersion = requireExactVersion,
            )
            statuses += retry.status
            attempt = betterSourceAttempt(attempt, retry)
        }
        return SourceEvaluation(attempt = attempt, statuses = statuses)
    }

    /**
     * 来源按拆开的歌名/歌手直接匹配到的候选（目前只有 QQ 源支持，见 [SearchSource.searchByMetadata]）。
     * 失败或超时只记日志，不影响关键词搜索。
     */
    private suspend fun metadataCandidates(
        source: SearchSource,
        title: String,
        artist: String,
        durationMs: Long,
    ): List<SongSearchResult> = withTimeoutOrNull(TIMEOUT_MS) {
        try {
            source.searchByMetadata(title, artist, durationMs, "/")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LogManager.w(
                "OnlineTargeter",
                "按歌名匹配异常: 源=${source.sourceType.name}, ${e.message}",
            )
            emptyList()
        }
    }.orEmpty()

    private suspend fun scoreSource(
        context: Context,
        source: SearchSource,
        keyword: String,
        leadingResults: suspend () -> List<SongSearchResult> = { emptyList() },
        durationMs: Long,
        requireTranslation: Boolean,
        metadataLabel: String,
        cleanLocalTitle: String,
        localArtists: List<String>,
        localFeatures: List<String>,
        localVersionFeatures: Set<String>,
        cleanLocalAlbum: String,
        requireExactVersion: Boolean,
    ): SourceAttempt {
        // 直接匹配与关键词搜索并行；直接匹配到的候选排在前面（同分时优先），
        // 与关键词结果按条目去重后走同一套打分。
        val (leading, searched) = coroutineScope {
            val leadingJob = async { leadingResults() }
            val searchJob = async {
                withTimeoutOrNull(TIMEOUT_MS) {
                    try {
                        source.search(keyword, 1, "/", 20, durationMs)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        LogManager.w(
                            "OnlineTargeter",
                            "搜索异常: 源=${source.sourceType.name}, ${e.message}",
                        )
                        null
                    }
                }
            }
            leadingJob.await() to searchJob.await()
        }
        val results = (leading + searched.orEmpty())
            .distinctBy { it.source to it.id }
        if (results.isEmpty()) {
            LogManager.d(
                "OnlineTargeter",
                "搜索结果为空: 源=${source.sourceType.name}, 关键词=\"$keyword\"",
            )
            return SourceAttempt(
                status = AppleMissingLyricsSourceStatus(
                    source = source.sourceType.name,
                    searched = true,
                )
            )
        }
        LogManager.d(
            "OnlineTargeter",
            "搜索结果: 源=${source.sourceType.name}, 关键词=\"$keyword\", " +
                "数量=${results.size}",
        )

        var localBestScore = -1
        var bestSong: SongSearchResult? = null
        var titleMatched = false
        var durationClose = false
        var artistMatched = false

        for (song in results) {
            if (requireExactVersion && !isExactVersionMatch(
                    localTitle = cleanLocalTitle,
                    localArtists = localArtists,
                    localDurationMs = durationMs,
                    remoteTitle = cleanString(context, song.title),
                    remoteArtists = splitArtists(song.artist).map { cleanString(context, it) },
                    remoteDurationMs = song.duration,
                    localFeatures = localFeatures,
                    remoteFeatures = versionFeatures(song.title),
                )
            ) continue
            if (hasExtraVersionFeatures(localVersionFeatures, song.title)) {
                LogManager.d(
                    "OnlineTargeter",
                    "跳过版本不符的候选: \"${song.title}\" - \"${song.artist}\", " +
                        "源=${song.source}, 本地版本标记=$localVersionFeatures",
                )
                continue
            }
            val score = calculateScore(
                context,
                song,
                cleanLocalTitle,
                localArtists,
                localFeatures,
                durationMs,
                cleanLocalAlbum,
            )
            val songTitleMatches = isStrongTitleMatch(
                cleanLocalTitle,
                cleanString(context, song.title),
            )
            val songDurationClose = isStrongDurationMatch(durationMs, song.duration)
            val songArtistMatches = hasCommonArtist(
                localArtists,
                splitArtists(song.artist).map { cleanString(context, it) },
            )
            if (score > localBestScore) {
                localBestScore = score
                bestSong = song
                titleMatched = songTitleMatches
                durationClose = songDurationClose
                artistMatched = songArtistMatches
            }
        }

        LogManager.d(
            "OnlineTargeter",
            "评分: \"${bestSong?.title}\" - \"${bestSong?.artist}\", 关键词=\"$keyword\", " +
                "得分=$localBestScore, 阈值=$PASS_SCORE, 通过=${localBestScore >= PASS_SCORE}",
        )

        if (localBestScore >= PASS_SCORE && bestSong != null) {
            val lyricsResult = withTimeoutOrNull(TIMEOUT_MS) {
                try {
                    source.getLyrics(bestSong)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    LogManager.w(
                        "OnlineTargeter",
                        "获取歌词异常: 源=${source.sourceType.name}, ${e.message}",
                    )
                    null
                }
            }
            if (lyricsResult != null &&
                (lyricsResult.original.isNotEmpty() || !lyricsResult.translated.isNullOrEmpty())
            ) {
                val list = toLrcLines(lyricsResult)
                if (list.isNotEmpty()) {
                    (source as? CachedSearchSource)?.confirm(bestSong, localBestScore, lyricsResult)
                    if (requireTranslation && list.none {
                            OnlineTranslationContentPolicy.isMeaningful(it.translation)
                        }
                    ) {
                        LogManager.d(
                            "OnlineTargeter",
                            "当前源无可用翻译，继续尝试后续源: " +
                                "源=${source.sourceType.name}",
                        )
                        return SourceAttempt(
                            song = bestSong,
                            score = localBestScore,
                            titleMatched = titleMatched,
                            durationClose = durationClose,
                            artistMatched = artistMatched,
                            passAttempted = true,
                            status = statusFor(source.sourceType, lyricsResult, list),
                        )
                    }
                    LogManager.d(
                        "OnlineTargeter",
                        "歌词命中: 类型=$metadataLabel, 源=${source.sourceType.name}, " +
                            "关键词=\"$keyword\", 得分=$localBestScore, 行数=${list.size}",
                    )
                    return SourceAttempt(
                        lines = list,
                        wordLines = toWordLines(lyricsResult),
                        song = bestSong,
                        score = localBestScore,
                        titleMatched = titleMatched,
                        durationClose = durationClose,
                        artistMatched = artistMatched,
                        status = statusFor(source.sourceType, lyricsResult, list),
                    )
                }
            }
            return SourceAttempt(
                song = bestSong,
                score = localBestScore,
                titleMatched = titleMatched,
                durationClose = durationClose,
                artistMatched = artistMatched,
                passAttempted = true,
                status = AppleMissingLyricsSourceStatus(
                    source = source.sourceType.name,
                    searched = true,
                ),
            )
        }
        return SourceAttempt(
            song = bestSong,
            score = localBestScore,
            titleMatched = titleMatched,
            durationClose = durationClose,
            artistMatched = artistMatched,
            status = AppleMissingLyricsSourceStatus(
                source = source.sourceType.name,
                searched = true,
            ),
        )
    }

}
