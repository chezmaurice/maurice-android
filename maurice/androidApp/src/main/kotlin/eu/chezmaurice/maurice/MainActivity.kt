package eu.chezmaurice.maurice

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.unit.Density
import eu.chezmaurice.ui.CHROME_TEXT_LIMIT
import eu.chezmaurice.ui.LocalHandheld
import eu.chezmaurice.ui.LocalMemberTextDensity
import eu.chezmaurice.core.session.DeviceInfo
import eu.chezmaurice.core.session.AndroidPairings
import eu.chezmaurice.core.session.PairingsChannels
import eu.chezmaurice.core.session.Session
import eu.chezmaurice.maurice.chat.OpenRequest
import eu.chezmaurice.maurice.chat.OpenTarget
import eu.chezmaurice.core.store.AndroidKeyValueStore
import eu.chezmaurice.carnet.CarnetInMaurice
import eu.chezmaurice.carnet.platform.Offline
import eu.chezmaurice.carnet.platform.forgetsCarnetOfThoseWhoLeave
import eu.chezmaurice.core.push.householdToSwitchTo
import eu.chezmaurice.maurice.sections.AppSections

/** Holds the session for the life of the process, across activity restarts. */
class MauriceApplication : Application() {
    /** The households shared with Carnet: joining, signing in or forgetting one here is the same there. */
    private val pairings by lazy { AndroidPairings(this, PairingsChannels.other(packageName)) }
    val session: Session by lazy {
        val store = AndroidKeyValueStore(this, "maurice")
        eu.chezmaurice.maurice.chat.FreshInstallDefaults.applyOnce(store)
        // Carnet is a section of the app: a push about an entry comes here too.
        Session(store, prefix = "maurice", device = deviceInfo(), shared = pairings).also {
            it.showsEntries = true
            // Whoever leaves the device takes what Carnet kept for them, the section opened or not.
            it.forgetsCarnetOfThoseWhoLeave()
        }
    }

    override fun onCreate() {
        super.onCreate()
        // Carnet, a section of the app since 7 December 2026: what it keeps for offline, and its screens.
        Offline.root = filesDir
        AppSections.carnet = CarnetInMaurice
        // Carnet changed something: taken at once.
        pairings.observe { session.applyShared() }
        debugTower()?.let { eu.chezmaurice.core.signup.towerBaseUrl = it }
        // What the tower shows on the page "this device is waiting".
        val tablet = resources.configuration.smallestScreenWidthDp >= 600
        eu.chezmaurice.maurice.onboarding.ThisDevice.entry = eu.chezmaurice.core.signup.EntryDevice(if (tablet) "tablet" else "phone", Build.MODEL.orEmpty().ifBlank { "Android" }.take(40))
        eu.chezmaurice.maurice.onboarding.ThisDevice.browser = ::openInBrowser
    }

    /**
     * Debug builds only: a tower on the development Mac, to try the entry by
     * mail end to end (iOS's `-MauriceTowerURL`). Set with
     * `adb shell setprop debug.maurice.tower http://10.0.2.2:8790`.
     */
    private fun debugTower(): String? {
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0) return null
        return runCatching {
            Runtime.getRuntime().exec(arrayOf("getprop", "debug.maurice.tower")).inputStream.bufferedReader().readText().trim().trimEnd('/')
        }.getOrNull()?.takeIf { it.startsWith("http") }
    }

    /**
     * A page for the browser, and not for this app: the links of Maurice's
     * mails open here, so the page behind one is handed to the browser by name.
     */
    private fun openInBrowser(url: String) {
        val view = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val browser = packageManager.resolveActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://example.org/")), android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName?.takeIf { it != packageName && it != "android" }
        runCatching { startActivity(view.setPackage(browser)) }
    }

    /** What the household's server is told this app runs on. */
    private fun deviceInfo(): DeviceInfo {
        val info = runCatching { packageManager.getPackageInfo(packageName, 0) }.getOrNull()
        val version = info?.versionName?.let { name ->
            @Suppress("DEPRECATION")
            val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
            "$name ($code)"
        }
        return DeviceInfo(platform = "Android", model = Build.MODEL, osVersion = Build.VERSION.RELEASE, app = "maurice", appVersion = version)
    }
}

class MainActivity : ComponentActivity() {
    /**
     * Labels and controls stop growing at the first of the largest text sizes, as on iOS: the
     * activity's own configuration is held there, so that sheets and menus are too. Replies and
     * the reader follow the member's real size, handed in below.
     */
    override fun attachBaseContext(newBase: Context) {
        val configuration = Configuration(newBase.resources.configuration)
        super.attachBaseContext(
            if (configuration.fontScale <= CHROME_TEXT_LIMIT) newBase
            else newBase.createConfigurationContext(configuration.apply { fontScale = CHROME_TEXT_LIMIT }),
        )
    }

    /** The density at the text size the member set in the system, past the limit of the labels. */
    private fun memberTextDensity(): Density {
        val configuration = Configuration(resources.configuration).apply { fontScale = Resources.getSystem().configuration.fontScale }
        return Density(createConfigurationContext(configuration))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val session = (application as MauriceApplication).session
        // Recreated (a rotation), or reopened from the recent apps: the intent is
        // the first one again, already taken — its invitation used, its share
        // or notification opened. Taking it again would enrol a second time
        // (22 November 2026).
        if (savedInstanceState == null && (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0) takeIntent(intent)
        // What the household admin may buy here: Google Play in the play build, nothing otherwise.
        val billing = billingChannel(this)
        val memberText = memberTextDensity()
        setContent {
            androidx.compose.runtime.CompositionLocalProvider(
                eu.chezmaurice.maurice.store.LocalBilling provides billing,
                LocalMemberTextDensity provides memberText,
                LocalHandheld provides true,
            ) { MauriceApp(session) }
        }
    }

    override fun onResume() {
        super.onResume()
        // Back in front: what Carnet changed meanwhile (a broadcast may not have reached a stopped app).
        (application as MauriceApplication).session.applyShared()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        takeIntent(intent)
    }

    /** A share from another app, or a notification's tap. */
    private fun takeIntent(intent: Intent?) {
        takeShare(this, intent)
        takeEntryNotification(intent)
        // An invitation: https://<foyer>/join?code=… (App Link) or maurice://join?server=…&code=….
        intent?.data?.let { if (eu.chezmaurice.maurice.onboarding.InvitationLinks.open(it.toString(), eu.chezmaurice.maurice.onboarding.AppBrand.Maurice)) intent.data = null }
        // The link of one of Maurice's mails: https://account.chezmaurice.eu/e/<token>.
        intent?.data?.let { if (eu.chezmaurice.maurice.onboarding.MailLinks.open(it.toString())) intent.data = null }
        // An access code, for a Maurice still to be made: maurice://signup?code=… (the tower's "Open" button).
        intent?.data?.let { if (eu.chezmaurice.maurice.onboarding.AccessCodeLinks.open(it.toString())) intent.data = null }
        // maurice://conversations/<id>, from Carnet: in the household on screen.
        intent?.data?.takeIf { it.scheme == "maurice" && it.host == "conversations" }?.lastPathSegment?.let { id ->
            OpenRequest.put(OpenTarget(null, id))
            intent.data = null
        }
        intent?.getStringExtra(MauricePushService.EXTRA_CONVERSATION)?.let { id ->
            OpenRequest.put(OpenTarget(intent.getStringExtra(MauricePushService.EXTRA_HOUSEHOLD), id))
            intent.removeExtra(MauricePushService.EXTRA_CONVERSATION)
        }
    }

    /**
     * A notification about an entry (one shared with the member), tapped: to
     * the household it came from first, as iOS does, then the Carnet section,
     * which opens it — or leaves the member on its list if it is gone.
     */
    private fun takeEntryNotification(intent: Intent?) {
        val entry = intent?.getStringExtra(MauricePushService.EXTRA_ENTRY) ?: return
        val session = (application as MauriceApplication).session
        val state = session.state.value
        householdToSwitchTo(intent.getStringExtra(MauricePushService.EXTRA_HOUSEHOLD), state.households.map { it.id }, state.currentId)?.let { session.selectHousehold(it) }
        AppSections.openSharedEntry(entry)
        intent.removeExtra(MauricePushService.EXTRA_ENTRY)
    }
}
