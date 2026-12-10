package listenfor.v51

import kotlin.math.*
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

/** The packet path reads the decimated signal on demand. It must equal building all of it. */
class LazyFrontEndTest {
    private fun audio(seconds: Int): DoubleArray {
        val random = Random(11)
        return DoubleArray(16000 * seconds) { i ->
            val burst = if (i % 6400 < 900) exp(-(i % 6400) / 160.0) else 0.0
            .4 * burst * sin(2 * PI * 620 * i / 16000) +
                .08 * sin(2 * PI * 880 * i / 16000) * if (i % 16000 < 8000) 1 else 0 +
                (random.nextDouble() - .5) * .002
        }
    }

    @Test
    fun basebandElementsAndAtomsMatchTheWholeArrayBitForBit() {
        val x = audio(4)
        val whole = Signatures.baseband(x)
        for (i in whole.indices) assertEquals(
            whole[i].toRawBits(),
            Signatures.basebandAt(x, i).toRawBits(),
        )
        val events = Signatures.extract(x)
        assertTrue(events.any { it.hit } && events.any { !it.hit })
        // The live buffer is longer than the audio in it.
        val buffer = x.copyOf(x.size + 4096)
        for (e in events) assertArrayEquals(
            Signatures.atom(whole, e),
            Signatures.atom(buffer, x.size, e),
            0.0,
        )
    }
}
