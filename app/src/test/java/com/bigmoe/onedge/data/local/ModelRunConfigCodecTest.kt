package com.bigmoe.onedge.data.local

import com.bigmoe.onedge.core.CacheMode
import com.bigmoe.onedge.core.DecisionPrefixCache
import com.bigmoe.onedge.core.DenseWeights
import com.bigmoe.onedge.core.KvCacheType
import com.bigmoe.onedge.core.LoadConfig
import com.bigmoe.onedge.core.SpecSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ModelRunConfigCodecTest {

    private fun sampleConfig() = LoadConfig(
        nCtx = 8192,
        nThreads = 6,
        nThreadsBatch = 4,
        batchWidth = 256,
        temperature = 0.42f,
        topP = 0.87f,
        topK = 27,
        seed = 1234,
        minP = 0.08f,
        repeatPenalty = 1.12f,
        repeatLastN = 192,
        frequencyPenalty = 0.15f,
        presencePenalty = -0.05f,
        mmapBaseline = false,
        cacheMode = CacheMode.AUTO,
        cacheMb = -1,
        cacheFloorMb = 2048,
        cacheCeilMb = 4096,
        ioThreads = 5,
        oDirect = false,
        overlap = true,
        ioTwoWave = true,
        denseWeights = DenseWeights.PINNED,
        rowStreamMb = 96,
        nExpertUsed = 6,
        dropColdPct = 66,
        dropRenorm = false,
        dropInPrefill = true,
        substitutePct = 12,
        prefetchLayers = 3,
        predictPrefetch = true,
        predictSpecMax = 8,
        routeAhead = 2,
        rowStream = true,
        loadAllExpertsForBenchmark = true,
        releaseMmap = true,
        spec = SpecSource.NGRAM,
        draftMax = 5,
        mtpPMinPct = 13,
        metricsCsv = false,
        npuPrefill = true,
        npuLoaders = 7,
        npuMinTokens = 48,
        npuRoutedPrefill = false,
        npuRoutedFullPct = 73,
        ngramMinMatch = 4,
        ngramMaxMatch = 11,
        predictionProbe = true,
        decisionPrefixCache = DecisionPrefixCache.OFF,
        forceCache = false,
        cacheTypeK = KvCacheType.Q5_0,
        cacheTypeV = KvCacheType.Q4_0,
        ctxCheckpoints = 9
    )

    @Test
    fun nativeLoadConfigRoundTripsWithoutLosingFields() {
        val original = sampleConfig()
        val encoded = ModelRunConfigCodec.encode(original)
        val decoded = ModelRunConfigCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(original, decoded)
    }

    @Test
    fun unknownVersionOrTruncatedPayloadIsRejected() {
        assertNull(ModelRunConfigCodec.decode("""{"version":99,"ints":[],"floats":[]}"""))
        assertNull(ModelRunConfigCodec.decode("""{"version":1,"ints":[1,2],"floats":[]}"""))
        assertNull(ModelRunConfigCodec.decode("not-json"))
    }

    @Test
    fun secretsAndUiSettingsAreNotPartOfTheSnapshot() {
        val encoded = ModelRunConfigCodec.encode(sampleConfig())
        org.junit.Assert.assertFalse(encoded.contains("api"))
        org.junit.Assert.assertFalse(encoded.contains("externalTools"))
        org.junit.Assert.assertFalse(encoded.contains("searchKey"))
    }
}
