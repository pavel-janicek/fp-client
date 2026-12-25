package com.fpclient.android.wear.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import com.fpclient.android.wear.auth.WearAuthState

/**
 * Landing screen of FitPub Wear.
 *
 * A [RoundSafeList] — the round-safe Wear list used by every screen — hosts everything,
 * so the screen centres the content when it fits and scrolls (crown/touch) when it overflows:
 * on a small round display the Workout and Settings buttons would otherwise fall below the fold.
 * The title is deliberately compact and the app version lives on [SettingsScreen], not here.
 * The position indicator and the round-screen insets ([WearInsets]) are Play's Wear quality
 * requirements: a visible scrollbar while scrolling, and nothing cut off by the circle.
 */
@Composable
fun HomeScreen(
    authState: WearAuthState = WearAuthState(),
    phoneReachable: Boolean? = null,
    authStatus: String? = null,
    pendingSyncCount: Int = 0,
    onRequestCredentials: () -> Unit = {},
    onSignOut: () -> Unit = {},
    onOpenWorkout: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val listState = rememberRoundSafeListState()
    // Content that overflows gets room at the end, so Settings can be scrolled up to full size
    // instead of staying shrunk and faded at the edge. Content that fits must not get it: it is
    // centred, and the room would push the title under the clock. Re-measured when the items change.
    var overflows by remember(authState, authStatus, phoneReachable, pendingSyncCount > 0) { mutableStateOf(false) }
    LaunchedEffect(listState, authState, authStatus, phoneReachable, pendingSyncCount > 0) {
        snapshotFlow { listState.canScrollForward || listState.canScrollBackward }
            .collect { if (it) overflows = true }
    }
    Scaffold(
        modifier = modifier,
        timeText = { TimeText() },
        positionIndicator = { RoundSafeListPositionIndicator(listState) },
    ) {
        RoundSafeList(
            modifier = Modifier.fillMaxSize(),
            state = listState,
            contentPadding = listContentPadding(roomForLastItem = overflows),
            // Few items: centred on the screen, as the old auto-centring list did.
            verticalAlignment = Alignment.CenterVertically,
        ) {
            item {
                Text(
                    text = "FP Wear",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colors.onBackground,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                // Compact sign-in / status line — tapped to sign in (or refresh) from the phone.
                val identityText = when {
                    authState.isSignedIn -> "Signed in as @${authState.username.ifBlank { "user" }} · tap to refresh"
                    authState.expired -> "Sign-in expired · tap to sign in again"
                    authStatus != null -> authStatus
                    phoneReachable == false -> "No paired phone is reachable"
                    phoneReachable == null -> "Looking for phone…"
                    else -> "Not signed in · tap to sign in"
                }
                Text(
                    text = identityText,
                    color = MaterialTheme.colors.primary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = textExtraInset())
                        .clickable(onClick = onRequestCredentials),
                )
            }
            if (authState.isSignedIn || authState.expired) {
                item {
                    Text(
                        text = "Sign out",
                        color = MaterialTheme.colors.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = textExtraInset())
                            .clickable(onClick = onSignOut),
                    )
                }
            }
            if (authState.isSignedIn && phoneReachable == false) {
                item {
                    Text(
                        text = "Using saved sign-in; phone is not reachable",
                        color = MaterialTheme.colors.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = textExtraInset()),
                    )
                }
            }
            item {
                Button(
                    onClick = onOpenWorkout,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (pendingSyncCount > 0) "Workout ($pendingSyncCount pending)" else "Workout")
                }
            }
            item {
                Button(
                    onClick = onOpenSettings,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Settings")
                }
            }
        }
    }
}

@Preview(widthDp = 200, heightDp = 200)
@Composable
private fun HomeScreenPreview() {
    FitPubWearTheme {
        HomeScreen()
    }
}
