package griffio.bookreviews.e2e

import com.microsoft.playwright.Playwright
import de.infix.testBalloon.framework.core.testSuite
import griffio.bookreviews.module
import griffio.bookreviews.e2eDb
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import kotlin.test.assertTrue

/** Playwright journeys; activated only by `./gradlew e2eTest` (E2E=1). No Docker: the
 * database is an embedded PostgreSQL, so the only precondition is a browser. */
val JourneyTests by testSuite {
    if (System.getenv("E2E") != "1") {
        test("skipped - run ./gradlew e2eTest") {}
        return@testSuite
    }
    test("browse, log in, review a book, see recommendations") {
        val server = embeddedServer(Netty, port = 0) { module(e2eDb, "e2e-test-secret") }.start(wait = false)
        val port = server.engine.resolvedConnectors().first().port
        val base = "http://localhost:$port"
        try {
            Playwright.create().use { playwright ->
                val browser = playwright.chromium().launch()
                val page = browser.newPage()

                page.navigate("$base/")
                assertTrue(page.title().contains("Books"))
                assertTrue(page.locator(".card").count() > 5, "seeded catalogue renders")

                // Typing searches as you go: the debounced HTMX trigger swaps the grid.
                page.fill("input[name=q]", "orwell")
                page.waitForCondition { page.locator(".card").count() == 2 }
                assertTrue(page.locator("#book-grid").textContent().contains("Animal Farm"))
                page.fill("input[name=q]", "")
                page.waitForCondition { page.locator(".card").count() > 5 }

                page.navigate("$base/login")
                page.fill("input[name=username]", "demo")
                page.fill("input[name=password]", "password123")
                page.click("button:has-text('Log in')")
                page.waitForSelector("text=demo")

                page.click("a:has-text('1984')")
                page.waitForSelector("#my-review")
                page.click("label[for=star-40]")
                page.fill("textarea[name=body]", "Chilling, and chillingly relevant.")
                page.click("button:has-text('Post review')")
                page.waitForSelector("button:has-text('Update review')")
                assertTrue(page.locator("#review-list").textContent().contains("demo"))

                page.click("a:has-text('For you')")
                page.waitForSelector("text=Recommended for you")
                assertTrue(page.locator(".card").count() > 0, "personal recommendations render")

                browser.close()
            }
        } finally {
            server.stop(500, 1000)
        }
    }
}
