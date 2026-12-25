package com.fpclient.android.suunto

/**
 * Suunto's sport number (the Workout API's `activityId`, see Suunto's "Supported sport types"
 * list) as a FitPub activity type. Like the Garmin mapping, a sport FitPub has no close type
 * for stays null, which leaves the type FitPub read from the FIT file.
 */
object SuuntoSports {

    private val TYPES: Map<Int, String> = buildMap {
        fun put(type: String, vararg ids: Int) = ids.forEach { put(it, type) }
        // Running, trail running, treadmill, track and field, orienteering, track running, vertical running
        put("RUN", 1, 22, 53, 59, 60, 103, 115)
        // Cycling, mountain biking, indoor cycling, gravel, e-biking, e-MTB, hand cycling, cyclocross
        put("RIDE", 2, 10, 52, 99, 105, 106, 109, 114)
        // Walking, Nordic walking
        put("WALK", 0, 24)
        // Hiking, trekking
        put("HIKE", 11, 70)
        // Swimming, open water swimming
        put("SWIM", 21, 85)
        // Cross-country skiing, roller skiing, skate skiing, classic skiing
        put("NORDIC_SKI", 3, 56, 117, 118)
        // Downhill skiing, telemark skiing
        put("ALPINE_SKI", 13, 84)
        // Ski touring, backcountry skiing, ski mountaineering
        put("BACKCOUNTRY_SKI", 31, 107, 116)
        // Snowboarding, splitboarding
        put("SNOWBOARD", 30, 110)
        // Rowing, indoor rowing
        put("ROWING", 15, 57)
        put("KAYAKING", 72)
        // Paddling, canoeing
        put("CANOEING", 14, 82)
        // Roller skating
        put("INLINE_SKATING", 12)
        put("ROCK_CLIMBING", 29)
        put("MOUNTAINEERING", 83)
        put("TENNIS", 34)
        // Yoga/pilates, pilates, yoga
        put("YOGA", 51, 120, 121)
        // Outdoor gym, gym, fitness class, crossfit, crosstrainer, stretching, kettlebell,
        // aerobics, circuit training, jump rope, calisthenics
        put("WORKOUT", 20, 23, 32, 54, 55, 58, 63, 69, 73, 102, 104)
    }

    /** The FitPub type for Suunto's sport number, or null to leave FitPub's own guess. */
    fun fitPubActivityType(suuntoActivityId: Int?): String? = suuntoActivityId?.let { TYPES[it] }
}
