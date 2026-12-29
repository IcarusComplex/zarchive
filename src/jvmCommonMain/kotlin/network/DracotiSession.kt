package network

import data.STORES
import data.SettingsStore
import java.net.URLDecoder

/**
 * The user's signed-in Dracoti session. Dracoti (Dec 2026) hides prices from anonymous visitors
 * ("Log in to view pricing"), so a search only gets prices when it carries a logged-in cookie.
 *
 * The login form is guarded by Cloudflare Turnstile and the server enforces it ("Please verify
 * that you are human"), so the app can't post a username/password itself. The user signs in on
 * Dracoti's own page instead (desktop: `DracotiBrowserLogin`, Android: `DracotiSignInScreen`) and
 * only WordPress's session cookie is kept here -- the app never sees the password.
 *
 * The cookie is a credential: it's only sent by the strict-TLS client `engine.runSearch` builds
 * for Dracoti, only to [HOST], and must never reach a log.
 */
object DracotiSession {
    const val STORE = "Dracoti"
    const val HOST = "shop.dracoti.co.za"
    const val BASE_URL = "https://$HOST"
    /** Sign-in and registration share this page. */
    const val ACCOUNT_URL = "$BASE_URL/my-account/"

    /** WordPress names its login cookie `wordpress_logged_in_<site hash>`. */
    private const val COOKIE_PREFIX = "wordpress_logged_in_"
    private const val KEY_COOKIE = "dracoti.sessionCookie"
    private const val KEY_EXPIRED = "dracoti.sessionExpired"

    init {
        check(STORES[STORE] == BASE_URL) { "DracotiSession is out of step with STORES" }
    }

    fun isSessionCookie(name: String, value: String): Boolean =
        name.startsWith(COOKIE_PREFIX) && value.isNotBlank() && value != "deleted"

    /** The `name=value` pair to send, or null when signed out or past the cookie's own expiry. */
    @Synchronized
    fun cookie(nowMs: Long = System.currentTimeMillis()): String? {
        val stored = SettingsStore.getSetting(KEY_COOKIE, "").ifBlank { return null }
        val expiresAt = expiryMs(stored.substringAfter('='))
        if (expiresAt != null && expiresAt <= nowMs) {
            forget(expired = true)
            return null
        }
        return stored
    }

    val isSignedIn: Boolean get() = cookie() != null

    /** True when a previous sign-in lapsed, as opposed to never having signed in or signing out. */
    val hasExpired: Boolean get() = !isSignedIn && SettingsStore.getSettingBoolean(KEY_EXPIRED, false)

    @Synchronized
    fun save(name: String, value: String) {
        SettingsStore.setSetting(KEY_COOKIE, "$name=$value")
        SettingsStore.setSettingBoolean(KEY_EXPIRED, false)
    }

    @Synchronized
    fun signOut() = forget(expired = false)

    /**
     * Dracoti hid prices from a request that carried [sentCookie]: the session is no longer valid
     * server-side. Ignored if the user has signed in again since that request was sent.
     */
    @Synchronized
    fun onRejected(sentCookie: String) {
        if (SettingsStore.getSetting(KEY_COOKIE, "") == sentCookie) forget(expired = true)
    }

    private fun forget(expired: Boolean) {
        SettingsStore.setSetting(KEY_COOKIE, "")
        SettingsStore.setSettingBoolean(KEY_EXPIRED, expired)
    }

    /** WordPress embeds the expiry in the value: `username|expiry-epoch-seconds|token|hmac`. */
    internal fun expiryMs(cookieValue: String): Long? = runCatching {
        URLDecoder.decode(cookieValue, "UTF-8").split('|').getOrNull(1)?.toLongOrNull()?.times(1000)
    }.getOrNull()
}
