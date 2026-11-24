package listenfor.v51

import org.junit.Test

class DoorParityTest {
    private fun open(name: String) =
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
            .context
            .assets
            .open(name)

    @Test
    fun captureClock() =
        open("pcm-fixture.dat").use {
            verifyPcm(
                it,
                open("pcm-tiers.csv").bufferedReader().use { reader -> reader.readLines().drop(1) },
            )
        }

    @Test fun tiersAndEscalation() = open("tier-clock.csv").use(::verifyTiers)
}
