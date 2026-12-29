package ui

import data.CollectionRows
import data.DesktopCollectionRepo
import data.DesktopSearchListRepo
import data.DesktopSearchResultRepo
import data.SavedResultSnapshots
import data.SearchListCards
import data.SearchLists
import data.Settings
import network.DracotiSession
import network.isDracotiPriceGated
import org.jetbrains.exposed.sql.Database
import org.jetbrains.exposed.sql.SchemaUtils
import org.jetbrains.exposed.sql.transactions.transaction
import org.jsoup.Jsoup
import java.io.File
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DracotiSignInTest {
    private val cookieName = "wordpress_logged_in_abc123"
    private fun cookieValue(expiresAtMs: Long, token: String = "tok") = "someone%7C${expiresAtMs / 1000}%7C$token%7Chmac"
    private val inAWeek = System.currentTimeMillis() + 7 * 24 * 60 * 60 * 1000L

    @BeforeTest fun freshDatabase() {
        val tempDb = File.createTempFile("zarchive-test-dracoti-", "").also { it.delete() }
        Database.connect("jdbc:h2:file:${tempDb.absolutePath};DB_CLOSE_DELAY=-1", driver = "org.h2.Driver")
        transaction { SchemaUtils.create(Settings, SearchLists, SearchListCards, SavedResultSnapshots, CollectionRows) }
    }

    private fun viewModel() = SearchViewModel(
        searchListRepo = DesktopSearchListRepo(),
        searchResultRepo = DesktopSearchResultRepo(),
        collectionRepo = DesktopCollectionRepo(),
        platformActions = PlatformActions(),
    )

    @Test fun `not now runs the search and asks again next time`() {
        val vm = viewModel()
        var runs = 0
        repeat(2) { i ->
            vm.withDracotiPrompt { runs++ }
            assertEquals(DracotiDialog.PROMPT, vm.dracotiDialog)
            assertEquals(i, runs)
            vm.skipDracotiSignIn()
            assertEquals(DracotiDialog.NONE, vm.dracotiDialog)
            assertEquals(i + 1, runs)
        }
    }

    @Test fun `removing Dracoti persists and stops the prompt`() {
        val vm = viewModel()
        var runs = 0
        vm.withDracotiPrompt { runs++ }
        vm.removeDracoti()
        assertEquals(1, runs)

        val restarted = viewModel()
        assertFalse(DracotiSession.STORE in restarted.enabledStores)
        restarted.withDracotiPrompt { runs++ }
        assertEquals(2, runs)
    }

    @Test fun `don't show again keeps Dracoti on and stops the prompt`() {
        val vm = viewModel()
        var runs = 0
        vm.withDracotiPrompt { runs++ }
        vm.suppressDracotiSignIn()

        val restarted = viewModel()
        assertTrue(DracotiSession.STORE in restarted.enabledStores)
        restarted.withDracotiPrompt { runs++ }
        assertEquals(2, runs)
    }

    @Test fun `signing in runs the waiting search, and a lapsed session prompts again`() {
        val vm = viewModel()
        var runs = 0
        vm.withDracotiPrompt { runs++ }
        vm.showDracotiSignIn()
        vm.leaveDracotiSignIn()
        assertEquals(DracotiDialog.PROMPT, vm.dracotiDialog)

        vm.showDracotiSignIn()
        vm.onDracotiLoginSucceeded(cookieName, cookieValue(inAWeek))
        assertEquals(1, runs)
        vm.withDracotiPrompt { runs++ }
        assertEquals(2, runs)

        DracotiSession.onRejected(DracotiSession.cookie()!!)
        vm.withDracotiPrompt { runs++ }
        assertEquals(2, runs)
        assertEquals(DracotiDialog.PROMPT, vm.dracotiDialog)
        assertTrue(vm.dracotiSessionExpired)
    }

    @Test fun `session honours the expiry inside the cookie`() {
        DracotiSession.save(cookieName, cookieValue(inAWeek))
        assertEquals("$cookieName=${cookieValue(inAWeek)}", DracotiSession.cookie())
        assertNull(DracotiSession.cookie(nowMs = inAWeek + 1))
        assertTrue(DracotiSession.hasExpired)
    }

    @Test fun `a rejection of an older session leaves a newer sign-in alone`() {
        DracotiSession.save(cookieName, cookieValue(inAWeek, "old"))
        val old = DracotiSession.cookie()!!
        DracotiSession.save(cookieName, cookieValue(inAWeek, "new"))
        DracotiSession.onRejected(old)
        assertTrue(DracotiSession.isSignedIn)
    }

    @Test fun `recognises Dracoti's hidden price markup`() {
        // Tile markup as served Dec 2026.
        val hidden = """<ul><li class="product"><a href="https://shop.dracoti.co.za/product/bolt/"><h2>Bolt</h2><span class="price"><a href="https://shop.dracoti.co.za/my-account/">Log in to view pricing</a></span></a></li></ul>"""
        val hiddenOnProductPage = """<p class="price"><a href="https://shop.dracoti.co.za/my-account/">Log in to view pricing</a></p>"""
        val shown = """<a href="https://shop.dracoti.co.za/my-account/">My account</a><li class="product"><span class="price">R30.00</span></li>"""
        assertTrue(isDracotiPriceGated(Jsoup.parse(hidden)))
        assertTrue(isDracotiPriceGated(Jsoup.parse(hiddenOnProductPage)))
        assertFalse(isDracotiPriceGated(Jsoup.parse(shown)))
    }
}
