package listenfor.v5

import kotlin.math.*

/** Same complete-frame clock as frontend.py. Keep one FFT work buffer per extraction. */
internal object TrainingFeatures {
    data class Event(val hop: Int, val vector: DoubleArray, val peaks: DoubleArray, val strength: Double)
    private const val N = 512
    private val hann = DoubleArray(N) { .5 - .5*cos(2*PI*it/(N-1)) }
    private val cosines = DoubleArray(N/2) { cos(-2*PI*it/N) }
    private val sines = DoubleArray(N/2) { sin(-2*PI*it/N) }
    private val reverse = IntArray(N) { Integer.reverse(it) ushr 23 }
    private val edges = DoubleArray(66) { 700*expm1(ln1p(50.0/700) + it*(ln1p(7600.0/700)-ln1p(50.0/700))/65) }
    private val mel = Array(N/2+1) { k ->
        val f = k*16000.0/N
        (0 until 64).map { j -> j to max(0.0, min((f-edges[j])/(edges[j+1]-edges[j]),
            (edges[j+2]-f)/(edges[j+2]-edges[j+1]))) }.filter { it.second>0 }.toTypedArray()
    }

    internal fun spectrum(x: DoubleArray, start: Int, re: DoubleArray, im: DoubleArray, p: DoubleArray) {
        for (k in 0 until N) {
            re[reverse[k]] = x[start+k]*hann[k]
            im[reverse[k]] = 0.0
        }
        var width = 2
        while (width<=N) {
            val half = width/2
            for (base in 0 until N step width) for (j in 0 until half) {
                val a = base+j
                val b = a+half
                val angle = j*N/width
                val r = re[b]*cosines[angle]-im[b]*sines[angle]
                val s = re[b]*sines[angle]+im[b]*cosines[angle]
                re[b] = re[a]-r
                im[b] = im[a]-s
                re[a] += r
                im[a] += s
            }
            width *= 2
        }
        for (k in p.indices) p[k] = re[k]*re[k]+im[k]*im[k]
    }

    fun extract(x: DoubleArray, knock: Boolean): List<Event> {
        val events = mutableListOf<Event>()
        val re = DoubleArray(N)
        val im = DoubleArray(N)
        val power = DoubleArray(N/2+1)
        val e = DoubleArray(64)
        val floor = DoubleArray(64)
        val previous = DoubleArray(64)
        val bands = Array(11) { DoubleArray(16) }
        val flux = DoubleArray(11)
        val logEnergy = DoubleArray(11)
        var last = -100
        for (h in 0 until max(0,(x.size-N)/160+1)) {
            if (h*160+N>x.size) break
            spectrum(x,h*160,re,im,power)
            e.fill(0.0)
            for (k in power.indices) for ((j,w) in mel[k]) e[j] += w*power[k]
            val now = h%11
            flux[now] = 0.0
            bands[now].fill(0.0)
            for (j in e.indices) {
                if (h==0) floor[j] = e[j]
                floor[j] += .025*(e[j]-floor[j])
                val pcen = sqrt(2 + e[j]/(1e-9+floor[j]).pow(.85))-sqrt(2.0)
                flux[now] += max(0.0,pcen-previous[j])/64
                previous[j] = pcen
                bands[now][j/4] += max(0.0,e[j]-.6*floor[j])
            }
            val energy = e.sum()
            logEnergy[now] = ln(max(1e-14,energy))
            if (h<10) continue
            var total = 0.0
            var largest = 0.0
            for (k in 4 until 224) {
                total += power[k]
                largest = max(largest,power[k])
            }
            val share = largest/max(total,1e-14)
            val c = h - if (knock) 6 else 2
            val rise = logEnergy[(c+1)%11]-logEnergy[(c-3)%11]
            if (knock) {
                if (h-last<8 || flux[c%11]<=.045 || flux[c%11]<=flux[(c-1)%11] ||
                    flux[c%11]<flux[(c+1)%11] || rise<=.45) continue
                last = h
            } else if (h%4!=0 || share<.12 || energy/max(1e-14,floor.sum())<=.90) continue
            val v = DoubleArray(20)
            for (j in 0 until 16) v[j] = (0..2).sumOf { bands[(c+it)%11][j] }
            val sum = max(1e-14,v.sum())
            for (j in 0 until 16) v[j] = sqrt(v[j]/sum)
            v[16] = (rise/6).coerceIn(-1.0,1.0)
            v[17] = ((logEnergy[(c+1)%11]-logEnergy[now])/6).coerceIn(-1.0,1.0)
            v[18] = share
            v[19] = min(1.0,3*flux[c%11])
            val peaks = DoubleArray(2)
            var used = -1
            for (j in peaks.indices) {
                var peak = 1
                var highest = 0.0
                for (k in 4 until 224) {
                    if (k!=used && power[k]>highest && power[k]>power[k-1] && power[k]>=power[k+1]) {
                        peak = k
                        highest = power[k]
                    }
                }
                used = peak
                if (highest>.03*total) {
                    val l = ln(max(1e-24,power[peak-1]))
                    val m = ln(max(1e-24,power[peak]))
                    val r = ln(max(1e-24,power[peak+1]))
                    peaks[j] = peak + (.5*(l-r)/min(-1e-12,l-2*m+r)).coerceIn(-.5,.5)
                }
            }
            events.add(Event(h,v,peaks,exp(logEnergy[(c+1)%11])))
        }
        return events
    }
}
