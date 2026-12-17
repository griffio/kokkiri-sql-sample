package griffio.bookreviews

import de.infix.testBalloon.framework.core.testSuite
import io.ktor.client.HttpClient
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.formUrlEncode
import io.ktor.http.parameters
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.sql.Connection
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val SECRET = "test-only-secret-at-least-32-characters"

private fun ApplicationTestBuilder.browser(): HttpClient = createClient {
    install(HttpCookies)
    followRedirects = false
}

private suspend fun HttpClient.logIn(username: String, password: String = "password123") =
    submitForm("/login", parameters {
        append("username", username)
        append("password", password)
    })

private suspend fun HttpClient.bookId(title: String): String {
    val grid = get("/").bodyAsText()
    return Regex("""/books/(\d+)"[^>]*>${Regex.escape(title)}<""").find(grid)!!.groupValues[1]
}

val RouteIntegrationTests by testSuite {

    test("the catalogue page renders the seeded books") {
        testApplication {
            application { module(routesDb, SECRET) }
            val response = client.get("/")
            assertEquals(HttpStatusCode.OK, response.status)
            val html = response.bodyAsText()
            assertContains(html, "Dune")
            assertContains(html, "Ursula K. Le Guin")
            assertContains(html, "Science Fiction")
        }
    }

    test("a book page renders its authors, genres and reviews") {
        testApplication {
            application { module(routesDb, SECRET) }
            val grid = client.get("/").bodyAsText()
            val bookId = Regex("""/books/(\d+)""").find(grid)!!.groupValues[1]

            val response = client.get("/books/$bookId")
            assertEquals(HttpStatusCode.OK, response.status)
            assertTrue(response.bodyAsText().contains("<article class=\"book-detail\""))
        }
    }

    test("an unknown book is a 404 page, not a crash") {
        testApplication {
            application { module(routesDb, SECRET) }
            val response = client.get("/books/999999")
            assertEquals(HttpStatusCode.NotFound, response.status)
            assertContains(response.bodyAsText(), "Book not found")
        }
    }

    test("the HTMX fragment endpoint returns a bare grid, filtered") {
        testApplication {
            application { module(routesDb, SECRET) }
            val response = client.get("/fragments/books?sort=rating")
            assertEquals(HttpStatusCode.OK, response.status)
            val html = response.bodyAsText()
            assertTrue(!html.contains("<html"), "a fragment must not be a whole page")
            assertContains(html, "The Hobbit")
        }
    }

    test("search narrows the grid, by title and by author") {
        testApplication {
            application { module(routesDb, SECRET) }
            val byTitle = client.get("/fragments/books?q=hobbit").bodyAsText()
            assertContains(byTitle, "The Hobbit")
            assertFalse("Dune" in byTitle, byTitle)

            val byAuthor = client.get("/fragments/books?" + listOf("q" to "le guin").formUrlEncode()).bodyAsText()
            assertContains(byAuthor, "The Dispossessed")
            assertContains(byAuthor, "The Left Hand of Darkness")
            assertFalse("Emma" in byAuthor, byAuthor)

            // The search box keeps what was typed when the page is rendered whole.
            assertContains(client.get("/?q=hobbit").bodyAsText(), "value=\"hobbit\"")
        }
    }

    test("a page past the end is empty and offers the way back") {
        testApplication {
            application { module(routesDb, SECRET) }
            val first = client.get("/fragments/books").bodyAsText()
            assertFalse("pager" in first, "13 books need no pager")

            val second = client.get("/fragments/books?sort=rating&page=2").bodyAsText()
            assertContains(second, "No books match those filters.")
            assertContains(second, "Page 2")
            // The link back keeps the sort and drops the page, which defaults to 1.
            assertContains(second, "href=\"/?sort=rating\"")
            assertContains(second, "hx-push-url=\"/?sort=rating\"")
        }
    }

    test("recommendations are behind the session gate") {
        testApplication {
            application { module(routesDb, SECRET) }
            val anonymous = createClient { followRedirects = false }
            val response = anonymous.get("/recommendations")
            assertEquals(HttpStatusCode.Found, response.status)
            assertEquals("/login", response.headers["Location"])
        }
    }

    test("log in, then see personal recommendations") {
        testApplication {
            application { module(routesDb, SECRET) }
            val browser = browser()

            assertEquals(HttpStatusCode.Unauthorized, browser.logIn("demo", "wrong-password").status)
            assertEquals(HttpStatusCode.Found, browser.logIn("demo").status)

            val recommendations = browser.get("/recommendations")
            assertEquals(HttpStatusCode.OK, recommendations.status)
            val html = recommendations.bodyAsText()
            assertContains(html, "Recommended for you")
            assertContains(html, "The Fellowship of the Ring")
            assertContains(html, "shared author")
        }
    }

    test("register logs the new reader in, and a taken name is a form error") {
        testApplication {
            application { module(routesDb, SECRET) }
            val browser = browser()
            val created = browser.submitForm("/register", parameters {
                append("username", "routey")
                append("email", "routey@example.com")
                append("password", "password123")
            })
            assertEquals(HttpStatusCode.Found, created.status)
            assertContains(browser.get("/").bodyAsText(), "routey")

            val taken = createClient { followRedirects = false }.submitForm("/register", parameters {
                append("username", "ROUTEY")
                append("email", "someone-else@example.com")
                append("password", "password123")
            })
            assertEquals(HttpStatusCode.BadRequest, taken.status)
            assertContains(taken.bodyAsText(), "That username is taken")
        }
    }

    test("log out ends the session") {
        testApplication {
            application { module(routesDb, SECRET) }
            val browser = browser()
            browser.logIn("bob")
            assertEquals(HttpStatusCode.OK, browser.get("/recommendations").status)

            assertEquals(HttpStatusCode.Found, browser.post("/logout").status)
            assertEquals("/login", browser.get("/recommendations").headers["Location"])
        }
    }

    test("a session whose user no longer exists is sent back to log in") {
        testApplication {
            application { module(routesDb, SECRET) }
            val browser = browser()
            browser.submitForm("/register", parameters {
                append("username", "ephemeral")
                append("email", "ephemeral@example.com")
                append("password", "password123")
            })
            assertEquals(HttpStatusCode.OK, browser.get("/recommendations").status)

            routesDb.transaction {
                contextOf<Connection>().prepareStatement("DELETE FROM users WHERE username = 'ephemeral'").use { it.execute() }
            }
            val response = browser.get("/recommendations")
            assertEquals(HttpStatusCode.Found, response.status)
            assertEquals("/login", response.headers["Location"])
        }
    }

    test("a review submitted over HTTP shows up on the book page") {
        testApplication {
            application { module(routesDb, SECRET) }
            val browser = browser()
            browser.logIn("alice")
            val emma = browser.bookId("Emma")

            val posted = browser.submitForm("/books/$emma/review", parameters {
                append("rating", "4.5")
                append("body", "Cleverer than it lets on.")
            })
            assertEquals(HttpStatusCode.Found, posted.status)

            val page = browser.get("/books/$emma").bodyAsText()
            assertContains(page, "Cleverer than it lets on.")
            assertContains(page, "alice")
        }
    }

    test("HTMX: a wrong password swaps in an error list, not a page") {
        testApplication {
            application { module(routesDb, SECRET) }
            val response = client.post("/login") {
                header("HX-Request", "true")
                contentType(ContentType.Application.FormUrlEncoded)
                setBody(listOf("username" to "demo", "password" to "nope").formUrlEncode())
            }
            assertEquals(HttpStatusCode.Unauthorized, response.status)
            val html = response.bodyAsText()
            assertContains(html, "<ul class=\"errors\">")
            assertFalse("<html" in html, html)
        }
    }

    test("HTMX: an anonymous review is told where to log in rather than redirected") {
        testApplication {
            application { module(routesDb, SECRET) }
            val response = createClient { followRedirects = false }.put("/books/1/review") {
                header("HX-Request", "true")
            }
            assertEquals(HttpStatusCode.Unauthorized, response.status)
            assertEquals("/login", response.headers["HX-Redirect"])
        }
    }

    test("HTMX: an invalid rating is retargeted at the form's error slot") {
        testApplication {
            application { module(routesDb, SECRET) }
            val browser = browser()
            browser.logIn("bob")
            val dune = browser.bookId("Dune")
            val response = browser.put("/books/$dune/review") {
                header("HX-Request", "true")
                contentType(ContentType.Application.FormUrlEncoded)
                setBody(listOf("rating" to "4.75").formUrlEncode())
            }
            assertEquals(HttpStatusCode.BadRequest, response.status)
            assertEquals("#form-errors", response.headers["HX-Retarget"])
            assertContains(response.bodyAsText(), "choose a rating")
        }
    }

    test("HTMX: a saved review returns the panel plus out-of-band summary and list") {
        testApplication {
            application { module(routesDb, SECRET) }
            val browser = browser()
            browser.logIn("bob")
            val dune = browser.bookId("Dune")
            val response = browser.put("/books/$dune/review") {
                header("HX-Request", "true")
                contentType(ContentType.Application.FormUrlEncoded)
                setBody(listOf("rating" to "3.5", "body" to "Long.").formUrlEncode())
            }
            assertEquals(HttpStatusCode.OK, response.status)
            val html = response.bodyAsText()
            assertContains(html, "id=\"my-review\"")
            assertContains(html, "id=\"avg-rating\" hx-swap-oob=\"true\"")
            assertContains(html, "id=\"review-list\" hx-swap-oob=\"true\"")
            assertContains(html, "Update review")
        }
    }
}
