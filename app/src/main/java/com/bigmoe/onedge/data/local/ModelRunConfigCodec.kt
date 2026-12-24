package com.bigmoe.onedge.data.local

import com.bigmoe.onedge.core.CacheMode
import com.bigmoe.onedge.core.DecisionPrefixCache
import com.bigmoe.onedge.core.DenseWeights
import com.bigmoe.onedge.core.KvCacheType
import com.bigmoe.onedge.core.LoadConfig
import com.bigmoe.onedge.core.SpecSource
import org.json.JSONArray
import org.json.JSONObject

/**
 * Versioned, credential-free snapshot of the native load configuration.
 *
 * Arrays use LoadConfig's existing native wire layout, which is already pinned by tests and avoids
 * persisting unrelated UI settings, API keys, search keys or external tool headers.
 */
object ModelRunConfigCodec {
    private const val VERSION = 1

    fun encode(config: LoadConfig): String = JSONObject()
        .put("version", VERSION)
        .put("ints", JSONArray(config.toIntArray().toList()))
        .put("floats", JSONArray(config.toFloatArray().toList()))
        .toString()

    fun decode(json: String): LoadConfig? = runCatching {
        val root = JSONObject(json)
        require(root.optInt("version", -1) == VERSION) { "Unsupported model-run config version" }
        val intsJson = root.getJSONArray("ints")
        val floatsJson = root.getJSONArray("floats")
        require(intsJson.length() == LoadConfig.INT_COUNT) { "Invalid integer config length" }
        require(floatsJson.length() == LoadConfig.FLOAT_COUNT) { "Invalid float config length" }
        val i = IntArray(intsJson.length()) { intsJson.getInt(it) }
        val f = FloatArray(floatsJson.length()) { floatsJson.getDouble(it).toFloat() }

        fun <T> enumByCode(values: Array<T>, code: Int, getCode: (T) -> Int): T =
            values.firstOrNull { getCode(it) == code } ?: error("Unknown enum code: $code")

        LoadConfig(
            nCtx = i[0],
            nThreads = i[3],
            nThreadsBatch = i[28],
            batchWidth = i[29],
            temperature = f[0],
            topP = f[1],
            topK = i[4],
            seed = i[30],
            minP = f[2],
            repeatPenalty = f[3],
            repeatLastN = i[44],
            frequencyPenalty = f[4],
            presencePenalty = f[5],
            mmapBaseline = i[25] != 0,
            cacheMode = enumByCode(CacheMode.values(), i[5]) { it.code },
            cacheMb = i[6],
            cacheFloorMb = i[7],
            cacheCeilMb = i[8],
            ioThreads = i[9],
            oDirect = i[21] != 0,
            overlap = i[22] != 0,
            ioTwoWave = i[31] != 0,
            denseWeights = enumByCode(DenseWeights.values(), i[10]) { it.code },
            rowStreamMb = i[32],
            nExpertUsed = i[11],
            dropColdPct = i[12],
            dropRenorm = i[38] != 0,
            dropInPrefill = i[39] != 0,
            substitutePct = i[13],
            prefetchLayers = i[14],
            predictPrefetch = i[15] != 0,
            predictSpecMax = i[16],
            routeAhead = i[17],
            rowStream = i[23] != 0,
            loadAllExpertsForBenchmark = i[40] != 0,
            releaseMmap = i[24] != 0,
            spec = enumByCode(SpecSource.values(), i[18]) { it.code },
            draftMax = i[19],
            mtpPMinPct = i[20],
            metricsCsv = false,
            npuPrefill = i[26] != 0,
            npuLoaders = i[27],
            npuMinTokens = i[33],
            npuRoutedPrefill = i[34] != 0,
            npuRoutedFullPct = i[35],
            ngramMinMatch = i[36],
            ngramMaxMatch = i[37],
            predictionProbe = i[40] != 0,
            decisionPrefixCache = enumByCode(DecisionPrefixCache.values(), i[42]) { it.code },
            forceCache = i[43] != 0,
            cacheTypeK = enumByCode(KvCacheType.values(), i[45]) { it.code },
            cacheTypeV = enumByCode(KvCacheType.values(), i[46]) { it.code },
            ctxCheckpoints = i[47]
        )
    }.getOrNull()
}
