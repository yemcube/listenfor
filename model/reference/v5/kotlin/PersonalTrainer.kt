package listenfor.v5

import kotlin.math.*

/** PCM is mono signed PCM16 divided by 32768. Run off the audio thread. */
object PersonalTrainer {
    data class Profile(val weights: DoubleArray, val prototypes: List<DoubleArray>, val landmarks: List<DoubleArray>)
    private class Random(seed: Long) {
        var state = seed and 0xffffffffL
        fun draw(): Double {
            state = (1664525L*state+1013904223L) and 0xffffffffL
            return state/4294967296.0
        }
        fun index(n: Int) = (draw()*n).toInt()
    }

    private fun candidates(x: DoubleArray, knock: Boolean, limit: Int): List<TrainingFeatures.Event> {
        val padded = DoubleArray(3200+x.size+1600)
        x.copyInto(padded,3200)
        val ordered = TrainingFeatures.extract(padded,knock).sortedByDescending { it.strength }
        if (ordered.isEmpty()) return ordered
        return ordered.take(limit).takeWhile { it.strength>=.025*ordered[0].strength }
    }

    private fun quietest(take: DoubleArray): DoubleArray? {
        if (take.size<1600) return null
        var best = Double.POSITIVE_INFINITY
        var start = 0
        for (i in 0..take.size-1600 step 1600) {
            var energy = 0.0
            for (j in i until i+1600) energy += take[j]*take[j]
            if (energy<best) {
                best = energy
                start = i
            }
        }
        return take.copyOfRange(start,start+1600)
    }

    private fun fit(pos: List<DoubleArray>, neg: List<DoubleArray>): DoubleArray {
        val weights = DoubleArray(21)
        val gradient = DoubleArray(21)
        repeat(100) {
            gradient.fill(0.0)
            for (label in 1 downTo 0) {
                val rows = if (label==1) pos else neg
                for (x in rows) {
                    var activation = weights.last()
                    for (j in x.indices) activation += x[j]*weights[j]
                    val p = 1/(1+exp(-activation.coerceIn(-30.0,30.0)))
                    val residual = (label-p)*.5/rows.size
                    for (j in x.indices) gradient[j] += residual*x[j]
                    gradient[20] += residual
                }
            }
            for (j in weights.indices) weights[j] += 2*(gradient[j] - if (j<20) .003*weights[j] else 0.0)
        }
        return weights
    }

    fun train(takes: List<DoubleArray>, knock: Boolean, negativeBank: List<DoubleArray>,
              backgrounds: List<DoubleArray> = emptyList(), wrong: List<DoubleArray> = emptyList(),
              seed: Long = 5, confusers: List<DoubleArray> = emptyList()): Profile {
        require(takes.size>=3 && negativeBank.isNotEmpty())
        val rng = Random(seed)
        val vectors = mutableListOf<DoubleArray>()
        val peaks = mutableListOf<DoubleArray>()
        val units = mutableListOf<DoubleArray>()
        val shots = takes.take(12)
        for (take in shots) for (event in candidates(take,knock,8)) {
            vectors.add(event.vector)
            peaks.add(event.peaks)
            val leading = if (knock) 7 else 4
            val start = max(0,(event.hop-leading)*160-3200)
            val width = if (knock) 1600 else 4800
            units.add(take.copyOfRange(min(start,take.size),min(start+width,take.size)))
        }
        require(units.isNotEmpty()) { "No eligible events in taught takes" }
        val positive = vectors.toMutableList()
        val negative = negativeBank.toMutableList()
        val beds = backgrounds.filter { it.isNotEmpty() }.ifEmpty { shots.mapNotNull(::quietest) }
            .ifEmpty { listOf(DoubleArray(1600)) }
        for (clip in beds.take(8)+wrong.takeLast(5)+confusers.take(8)) {
            for (e in candidates(clip.copyOf(min(clip.size,320000)),knock,16)) negative.add(e.vector)
        }
        repeat(18) { j ->
            val count = 1 + if (knock) j%6 else j%2
            val delay = .1+1.1*rng.draw()
            val starts = IntArray(count)
            starts[0] = 3200
            for (i in 1 until count) {
                val gap = if (j%2==0) delay else .1+1.1*rng.draw()
                starts[i] = starts[i-1]+(gap*16000).toInt()
            }
            val sig = DoubleArray(starts.last()+6400)
            val gain = 10.0.pow((-30+36*rng.draw())/20)
            val pole = .12+.80*rng.draw()
            val echo = 160+rng.index(640)
            for (start in starts) {
                val unit = units[rng.index(units.size)]
                val force = 10.0.pow((-10+20*rng.draw())/20)
                var memory = 0.0
                for (k in unit.indices) {
                    val y = (1-pole)*unit[k]+memory
                    memory = pole*y
                    val z = y*gain*force
                    sig[start+k] += z
                    sig[start+k+echo] += .25*z
                }
            }
            val bed = beds[rng.index(beds.size)]
            val offset = rng.index(bed.size)
            for (i in sig.indices) sig[i] = (sig[i]+bed[(offset+i)%bed.size]).coerceIn(-1.0,1.0)
            val width = if (knock) 2400 else 5200
            for (e in TrainingFeatures.extract(sig,knock)) {
                if (starts.any { 512+160*e.hop in it..it+width }) positive.add(e.vector)
            }
        }
        return Profile(fit(positive,negative),vectors,peaks)
    }
}
