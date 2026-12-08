package com.fpclient.android.una

import com.garmin.fit.Decode
import com.garmin.fit.FileIdMesgListener
import com.garmin.fit.MesgBroadcaster
import com.garmin.fit.SessionMesgListener
import java.io.ByteArrayInputStream

/** The start of the workout in a FIT file, for FitPub's start-time duplicate check. */
internal object UnaFitStart {
    fun epochMs(fit: ByteArray): Long? = runCatching {
        var session: Long? = null
        var created: Long? = null
        val decode = Decode()
        val broadcaster = MesgBroadcaster(decode)
        broadcaster.addListener(SessionMesgListener { mesg ->
            if (session == null) session = mesg.startTime?.date?.time
        })
        broadcaster.addListener(FileIdMesgListener { mesg ->
            if (created == null) created = mesg.timeCreated?.date?.time
        })
        decode.read(ByteArrayInputStream(fit), broadcaster, broadcaster)
        session ?: created
    }.getOrNull()
}
