package com.fpclient.android.suunto

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.fpclient.android.MainActivity

/**
 * Receives `fpclient://suunto-connect?result=linked|denied|expired|error` after Suunto's sign-in
 * and hands it to [MainActivity] with CLEAR_TOP (which closes the Custom Tab), like
 * [com.fpclient.android.garmin.GarminConnectReturnActivity].
 */
class SuuntoReturnActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val result = intent?.data?.getQueryParameter("result") ?: RESULT_ERROR
        startActivity(
            Intent(this, MainActivity::class.java)
                .putExtra(EXTRA_RESULT, result)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        finish()
    }

    companion object {
        const val EXTRA_RESULT = "com.fpclient.android.SUUNTO_RESULT"
        const val RESULT_LINKED = "linked"
        const val RESULT_DENIED = "denied"
        const val RESULT_EXPIRED = "expired"
        const val RESULT_ERROR = "error"

        fun message(result: String): String = when (result) {
            RESULT_LINKED -> "Suunto linked"
            RESULT_DENIED -> "Suunto was not linked: access was not allowed"
            RESULT_EXPIRED -> "The Suunto sign-in expired. Try connecting again."
            else -> "Suunto could not be linked. Try again later."
        }
    }
}
