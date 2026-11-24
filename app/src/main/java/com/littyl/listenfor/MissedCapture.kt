package com.littyl.listenfor

import org.json.JSONObject

internal data class FrozenSound(val pcm: ShortArray, val start: Long, val frames: List<Decision>) {
    fun peaks(range: IntRange): JSONObject {
        val peaks = JSONObject()
        frames
            .filter { it.end - start in range.first.toLong()..(range.last.toLong() + 1) }
            .forEach { frame ->
                frame.labels.forEachIndexed { i, n ->
                    peaks.put(n, maxOf(peaks.optDouble(n, 0.0), frame.scores[i].toDouble()))
                }
            }
        return peaks
    }
}

/** Same energy and spectral grouping as Teach, retaining all groups for the timeline. */
internal fun missedCandidates(pcm: ShortArray): List<IntRange> {
    val groups = mutableListOf<IntRange>()
    // Short overlapping analysis blocks keep FFT scratch bounded and adapt to a changing room.
    var from = 0
    while (from < pcm.size) {
        val end = minOf(pcm.size, from + 8 * RATE)
        locateSound(pcm.copyOfRange(from, end), false) { a, b ->
            groups.add((from + a) until (from + b))
        }
        if (end == pcm.size) break
        from += 7 * RATE
    }
    val merged = mutableListOf<IntRange>()
    for (range in groups.sortedBy { it.first }) {
        val prev = merged.lastOrNull()
        if (
            prev != null &&
                range.first <= prev.last &&
                maxOf(range.last, prev.last) - prev.first < 8 * RATE
        )
            merged[merged.lastIndex] = prev.first..maxOf(range.last, prev.last)
        else merged.add(range)
    }
    return merged
}
