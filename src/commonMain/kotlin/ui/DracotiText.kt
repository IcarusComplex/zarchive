package ui

/** Wording for the Dracoti sign-in dialogs, shared so desktop and Android can't drift apart. */
object DracotiText {
    const val PROMPT_TITLE = "Dracoti hides its prices"
    const val PROMPT_TITLE_EXPIRED = "Your Dracoti sign-in has expired"
    const val PROMPT_BODY =
        "Dracoti only shows prices to customers who are signed in. Without a sign-in, ZArchive can " +
            "still see what Dracoti stocks, but every price shows as N/A."
    const val PROMPT_QUESTION = "Sign in to your Dracoti account to include its prices?"

    const val SIGN_IN = "Sign in"
    const val SIGN_IN_HELP = "Sign in to Dracoti, then run this search with its prices included."
    const val NOT_NOW = "Not now"
    const val NOT_NOW_HELP = "Run this search without Dracoti's prices. You'll be asked again on your next search."
    const val REMOVE = "Remove Dracoti"
    const val REMOVE_HELP =
        "Turn Dracoti off for this search and every one after it. You can turn it back on under " +
            "Stores in Search Options."
    const val DONT_ASK = "Don't show again"
    const val DONT_ASK_HELP =
        "Run this search and stop asking. Dracoti stays on, but its prices show as N/A. You can " +
            "still sign in later from Settings."

    const val SIGN_IN_TITLE = "Sign in to Dracoti"
    const val SIGN_IN_BODY =
        "This opens Dracoti's own login page, because Dracoti checks that a person is signing in. " +
            "ZArchive never sees your password. It only keeps the sign-in session, on this device."
    const val SIGN_IN_TIP =
        "Tick \"Remember me\" on Dracoti's page to stay signed in for longer."
    const val OPEN_LOGIN = "Open login"
    const val OPEN_LOGIN_HELP = "Opens Dracoti's login page. ZArchive carries on by itself once you've signed in."
    const val NO_ACCOUNT = "Don't have an account?"
    const val CREATE_ACCOUNT = "Create one"
    const val CREATE_ACCOUNT_HELP =
        "Opens Dracoti's sign-up page in your browser. Dracoti emails you a link to set a password; " +
            "then come back here and sign in."
    fun orderWarning(hiddenListings: Int, signedIn: Boolean): String {
        val left = if (hiddenListings == 1) "1 in-stock listing has no price and is" else "$hiddenListings in-stock listings have no price and are"
        return if (signedIn) "Dracoti's $left left out of these orders, because this search ran without a sign-in. Search again to include them."
        else "You're not signed in to Dracoti, so its $left left out of these orders."
    }

    const val BACK = "Back"
    const val WAITING = "Waiting for you to sign in on Dracoti's page…"
    const val WINDOW_CLOSED = "The login page was closed before you signed in."
}
