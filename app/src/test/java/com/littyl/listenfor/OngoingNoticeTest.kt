package com.littyl.listenfor

import org.junit.Assert.assertEquals
import org.junit.Test

class OngoingNoticeTest {
    private val calls = mutableListOf<String>()
    private val notice = OngoingNotice(update = { calls += "post" }, remove = { calls += "remove" })

    @Test
    fun nothingIsPostedBeforeTheServiceHoldsIt() {
        notice.refresh()
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun aChangeThatLandsAfterAStopPostsNothing() {
        notice.promoted()
        notice.refresh()
        notice.release()
        // The health refresh that every stop sets off used to arrive here and post it again.
        notice.refresh()
        assertEquals(listOf("post", "remove"), calls)
    }

    @Test
    fun releasingClearsALeftoverEvenWhenNothingWasHeld() {
        notice.release()
        notice.release()
        assertEquals(listOf("remove", "remove"), calls)
    }
}
