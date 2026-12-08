package com.fpclient.android.ui.discover

import org.junit.Assert.assertEquals
import org.junit.Test

class FollowButtonTest {
    @Test
    fun `a Discover row offers a request only when there is no follow and none pending`() {
        assertEquals(FollowButton.REQUEST, followButton(null))
        assertEquals(FollowButton.REQUEST, followButton("NONE"))
        assertEquals(FollowButton.REQUEST, followButton("REJECTED"))
        assertEquals(FollowButton.SENT, followButton("PENDING"))
        assertEquals(FollowButton.FOLLOWING, followButton("ACCEPTED"))
        assertEquals(FollowButton.FOLLOWING, followButton("accepted"))
    }
}
