package griffio.bookreviews.views

import griffio.bookreviews.records.CurrentUser
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.withCharset
import io.ktor.server.application.ApplicationCall
import io.ktor.server.html.respondHtml
import io.ktor.server.response.respondText
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FormMethod
import kotlinx.html.HTML
import kotlinx.html.TagConsumer
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.div
import kotlinx.html.form
import kotlinx.html.head
import kotlinx.html.li
import kotlinx.html.link
import kotlinx.html.main
import kotlinx.html.meta
import kotlinx.html.nav
import kotlinx.html.script
import kotlinx.html.span
import kotlinx.html.stream.appendHTML
import kotlinx.html.title
import kotlinx.html.ul

fun HTML.layout(me: CurrentUser?, pageTitle: String, content: FlowContent.() -> Unit) {
    attributes["lang"] = "en"
    head {
        meta(charset = "utf-8")
        meta(name = "viewport", content = "width=device-width, initial-scale=1")
        title { +"$pageTitle · Book Reviews" }
        link(rel = "stylesheet", href = "/static/css/site.css")
        script(src = "/static/js/htmx.min.js") {}
        script(src = "/static/js/site.js") { defer = true }
    }
    body {
        nav(classes = "topnav") {
            a(href = "/", classes = "brand") { +"Book Reviews" }
            div(classes = "nav-links") {
                a(href = "/") { +"Books" }
                if (me != null) {
                    a(href = "/recommendations") { +"For you" }
                    span(classes = "who") { +me.username }
                    form(action = "/logout", method = FormMethod.post, classes = "inline") {
                        button(type = ButtonType.submit, classes = "linklike") { +"Log out" }
                    }
                } else {
                    a(href = "/login") { +"Log in" }
                }
            }
        }
        main(classes = "container") { content() }
    }
}

suspend fun ApplicationCall.respondPage(
    me: CurrentUser?,
    pageTitle: String,
    status: HttpStatusCode = HttpStatusCode.OK,
    content: FlowContent.() -> Unit,
) = respondHtml(status) { layout(me, pageTitle, content) }

/** Renders an HTMX fragment: one or more top-level elements, no page shell. */
suspend fun ApplicationCall.respondFragment(
    status: HttpStatusCode = HttpStatusCode.OK,
    block: TagConsumer<StringBuilder>.() -> Unit,
) {
    val html = buildString { appendHTML(prettyPrint = false).block() }
    respondText(html, ContentType.Text.Html.withCharset(Charsets.UTF_8), status)
}

fun TagConsumer<*>.errorList(errors: List<String>) {
    ul(classes = "errors") {
        for (error in errors) li { +error }
    }
}
