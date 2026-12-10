package com.fpclient.android.garmin

/**
 * Which watch brand a relay mailbox serves. Garmin and Suunto (FP Client 4.6.0) share the relay
 * (`fitpub-garmin-relay`), the mailbox model, [GarminConnectClient], [GarminConnectStore] and
 * [GarminConnectSync]; this says where on the relay and how imports are labelled.
 */
enum class RelayBrand(
    /** First path segment on the relay: `/garmin/mailbox`, `/suunto/mailbox`. */
    val path: String,
    val displayName: String,
) {
    GARMIN("garmin", "Garmin"),
    SUUNTO("suunto", "Suunto"),
    ;

    /** The relay can wake the phone through ntfy for this brand (Garmin only so far). */
    val wake: Boolean get() = this == GARMIN

    /**
     * The attribution every imported activity carries as its description: "<Brand> <model>", or
     * the brand alone when the model is unknown. Garmin's brand guidelines require it; for Suunto
     * it names the source without implying any partnership (API agreement 8.3), and it never
     * contains the Suunto username (7.1(k)).
     */
    fun attribution(deviceName: String?): String {
        val model = deviceName?.trim().orEmpty()
        return when {
            model.isEmpty() || model.equals("unknown", ignoreCase = true) -> displayName
            model.startsWith(displayName, ignoreCase = true) -> model
            else -> "$displayName $model"
        }
    }
}
