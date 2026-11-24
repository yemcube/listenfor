package listenfor.v5

import java.io.DataInputStream
import java.io.File
import kotlin.math.abs

/** Host verification only. Stream contains the portable bank, PCM and Python expectations. */
fun main(args: Array<String>) {
    DataInputStream(File(args.single()).inputStream().buffered()).use { input ->
        val bank = List(input.readInt()) { DoubleArray(20) { input.readDouble() } }
        repeat(input.readInt()) {
            val knock = input.readBoolean()
            val seed = input.readInt()
            fun clips() = List(input.readInt()) { DoubleArray(input.readInt()) { input.readDouble() } }
            val takes = clips()
            val backgrounds = clips()
            val wrong = clips()
            val confusers = clips()
            val start = System.nanoTime()
            val profile = PersonalTrainer.train(takes,knock,bank,backgrounds,wrong,seed.toLong(),confusers)
            val ms = (System.nanoTime()-start)/1e6
            var error = 0.0
            for (vectors in listOf(listOf(profile.weights),profile.prototypes,profile.landmarks)) {
                check(input.readInt()==vectors.size)
                for (vector in vectors) for (value in vector) error=maxOf(error,abs(value-input.readDouble()))
            }
            println("knock=$knock seed=$seed training_ms=$ms max_abs_error=$error")
            check(error<1e-7)
        }
        check(input.read()==-1)
    }
}
