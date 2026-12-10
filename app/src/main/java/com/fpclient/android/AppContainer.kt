package com.fpclient.android

import android.content.Context
import com.fpclient.android.data.body.BodyProfileStore
import com.fpclient.android.data.network.ApiClient
import com.fpclient.android.data.network.MailboxClient
import com.fpclient.android.data.repository.ActivityRepository
import com.fpclient.android.data.repository.AnalyticsRepository
import com.fpclient.android.data.repository.AuthRepository
import com.fpclient.android.data.repository.BatchImportRepository
import com.fpclient.android.data.repository.DataExportRepository
import com.fpclient.android.data.repository.FeedbackRepository
import com.fpclient.android.data.repository.KomootImportRepository
import com.fpclient.android.data.repository.NotificationRepository
import com.fpclient.android.data.repository.PrivacyZoneRepository
import com.fpclient.android.data.repository.PushRepository
import com.fpclient.android.data.repository.TimelineRepository
import com.fpclient.android.data.repository.UserRepository
import com.fpclient.android.notifications.MailboxNudgeStore
import com.fpclient.android.notifications.NotificationPollStore
import com.fpclient.android.notifications.PushSubscriptionStore
import com.fpclient.android.recording.RecordingShareManager
import com.fpclient.android.wear.WearWorkoutInboxStore
import com.fpclient.android.data.session.SessionStore
import com.fpclient.android.data.settings.DefaultVisibilityStore
import com.fpclient.android.data.settings.OnboardingStore
import com.fpclient.android.wear.WearUploadDefaultsSync
import com.fpclient.android.garmin.GarminConnectClient
import com.fpclient.android.garmin.GarminConnectStore
import com.fpclient.android.garmin.GarminConnectSync
import com.fpclient.android.garmin.RelayBrand
import com.fpclient.android.una.UnaWatchStore
import com.fpclient.android.una.UnaWatchSync
import com.fpclient.android.una.UnaWatchWorker
import com.fpclient.android.wear.PhoneWearAuthRelay
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Hand-rolled service locator (plain object graph) shared across the app. It deliberately
 * avoids a DI framework so the project stays light and trivially buildable.
 */
class AppContainer(context: Context) {

    val sessionStore: SessionStore by lazy { SessionStore(context) }

    /**
     * Bumped whenever the local user creates an activity so list screens (timeline,
     * profile) can re-fetch instead of showing a stale list that "lost" the entry.
     */
    val activitiesVersion = MutableStateFlow(0)

    private val apiClient: ApiClient by lazy { ApiClient(context, sessionStore) }

    val authRepository: AuthRepository by lazy { AuthRepository(apiClient.api, sessionStore) }
    val timelineRepository: TimelineRepository by lazy { TimelineRepository(apiClient.api) }
    val activityRepository: ActivityRepository by lazy { ActivityRepository(apiClient.api) }
    val userRepository: UserRepository by lazy { UserRepository(apiClient.api) }
    val abuseReportRepository by lazy { com.fpclient.android.data.repository.AbuseReportRepository(apiClient.api) }

    /**
     * Read-only access to a federated activity on its origin instance (see
     * [com.fpclient.android.util.RemoteActivity.origin]). Anonymous: only the detail, likes,
     * comments and boosts reads are meaningful; reactions and boosts still go through
     * [activityRepository] with the home instance's mirror id.
     */
    fun originActivityRepository(serverUrl: String): ActivityRepository =
        ActivityRepository(apiClient.originApi(serverUrl))

    /** Timeline items of federated activities: the fallback detail when their origin refuses. */
    val remoteMirrors = com.fpclient.android.util.RemoteMirrors()

    /** A federated user's profile, read anonymously from their FitPub instance (`RemoteProfile`). */
    fun originUserRepository(serverUrl: String): UserRepository =
        UserRepository(apiClient.originApi(serverUrl))
    val analyticsRepository: AnalyticsRepository by lazy { AnalyticsRepository(apiClient.api) }
    val notificationRepository: NotificationRepository by lazy { NotificationRepository(apiClient.api) }

    /**
     * Remembers how far background notification delivery got (Iteration 8f): the last-seen
     * notification id, which session it belongs to, and whether the push permission was
     * already offered in Settings. Shared by the periodic worker and the Settings → Push card.
     */
    val notificationPollStore: NotificationPollStore by lazy { NotificationPollStore(context) }

    /**
     * Remembers the "dismiss forever" choice for the mailbox-push-disabled nudge banner on the
     * Activity (Notifications) tab. Device-global (not per-account): once the user has actively
     * dismissed the prompt it should never nag again, and enabling push removes the banner anyway
     * (it is gated on the subscription being absent). Shared with `MailboxDisabledBanner`.
     */
    val mailboxNudgeStore: MailboxNudgeStore by lazy { MailboxNudgeStore(context) }

    /**
     * Iteration 8h — the mailbox Web Push subscription (endpoint + app-private keypair +
     * auth secret) and the repository that probes/enables/disables it and decrypts queued
     * blobs. Shared by Settings → Push, the mailbox worker and the 8f poll (which needs to
     * know when 8h owns the announcements).
     */
    val pushSubscriptionStore: PushSubscriptionStore by lazy { PushSubscriptionStore(context) }
    val pushRepository: PushRepository by lazy {
        PushRepository(apiClient.api, MailboxClient(), pushSubscriptionStore, sessionStore)
    }

    val privacyZoneRepository: PrivacyZoneRepository by lazy { PrivacyZoneRepository(apiClient.api) }
    val batchImportRepository: BatchImportRepository by lazy { BatchImportRepository(apiClient.api) }

    /**
     * Komoot import: lists and imports Komoot activities through this instance. Opt-in on the
     * server, so the screen must handle "not enabled here" (the repository's `KomootDisabled`).
     */
    val komootImportRepository: KomootImportRepository by lazy { KomootImportRepository(apiClient.api) }

    /** Feedback to the instance admins; sign-in only, nothing persisted. */
    val feedbackRepository: FeedbackRepository by lazy { FeedbackRepository(apiClient.api) }

    /**
     * Data export (Settings → Data): asks the instance to build a ZIP of the account and
     * streams the finished archive to storage the user picks. The server has no JSON API for
     * it, so this repository is built on the redirect-observing client — see
     * [ApiClient.noRedirectApi].
     */
    val dataExportRepository: DataExportRepository by lazy {
        DataExportRepository(apiClient.noRedirectApi)
    }

    /**
     * Save & share of recorded workouts (Iteration 8d): GPX export from the persisted
     * track file, the pending-upload registry, upload/retry through the regular multipart
     * endpoint. Held here (not in the Record screen) so the retry-on-start pass and the
     * summary screen share one instance — and one pending-upload flow.
     */
    val recordingShareManager: RecordingShareManager by lazy {
        RecordingShareManager(context, activityRepository, activitiesVersion)
    }

    val wearWorkoutInboxStore: WearWorkoutInboxStore by lazy { WearWorkoutInboxStore(context) }

    val onboardingStore: OnboardingStore by lazy { OnboardingStore(context) }

    /** The visibility new activities start with, from every source (Settings → Privacy). */
    val defaultVisibilityStore: DefaultVisibilityStore by lazy {
        DefaultVisibilityStore(context) { WearUploadDefaultsSync.push(context, it) }
    }

    /** This phone's mailbox on the Garmin Connect relay. */
    val garminConnectStore: GarminConnectStore by lazy { GarminConnectStore(context) }

    /** Linking, status and imports through the Garmin Connect relay (PLAN "Garmin Connect API"). */
    val garminConnectSync: GarminConnectSync by lazy {
        GarminConnectSync(
            garminConnectStore, GarminConnectClient(), activityRepository, sessionStore, defaultVisibilityStore, context.cacheDir,
            pushSubscriptionStore.subscription,
        )
    }

    /** This phone's mailbox for Suunto on the same relay (FP Client 4.6.0). */
    val suuntoStore: GarminConnectStore by lazy { GarminConnectStore.suunto(context) }

    /** Linking, status and imports of Suunto workouts through the relay (FP Client 4.6.0). */
    val suuntoSync: GarminConnectSync by lazy {
        GarminConnectSync(
            suuntoStore, GarminConnectClient(RelayBrand.SUUNTO), activityRepository, sessionStore, defaultVisibilityStore,
            context.cacheDir, pushSubscriptionStore.subscription, RelayBrand.SUUNTO,
        )
    }

    /** The UNA Watch chosen in Settings → Watches and the workouts imported from it. */
    val unaWatchStore: UnaWatchStore by lazy { UnaWatchStore(context) }

    /** "Sync now" for a UNA Watch over Bluetooth (PLAN "UNA Watch import over Bluetooth"). */
    val unaWatchSync: UnaWatchSync by lazy {
        UnaWatchSync(unaWatchStore, activityRepository, sessionStore, defaultVisibilityStore, context.cacheDir) { address ->
            UnaWatchWorker.openLink(context, address)
        }
    }

    /**
     * Body metrics a user opts in for calorie recording (height/weight/age/sex). Health data, so
     * it is stored on this phone (encrypted, excluded from backup) and mirrored only to the
     * paired watch for on-watch calorie estimates — never sent to the server.
     */
    val bodyProfileStore: BodyProfileStore by lazy { BodyProfileStore(context) }

    /** Phone-side Data Layer relay: watch handshake diagnostics + reply test. */
    internal val phoneWearAuthRelay: PhoneWearAuthRelay = PhoneWearAuthRelay
}