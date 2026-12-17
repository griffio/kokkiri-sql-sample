package griffio.bookreviews.views

import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FormMethod
import kotlinx.html.a
import kotlinx.html.button
import kotlinx.html.div
import kotlinx.html.emailInput
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.id
import kotlinx.html.label
import kotlinx.html.li
import kotlinx.html.p
import kotlinx.html.passwordInput
import kotlinx.html.textInput
import kotlinx.html.ul

fun FlowContent.authCard(register: Boolean, errors: List<String> = emptyList()) {
    val action = if (register) "/register" else "/login"
    div(classes = "auth-card") {
        h1 { +(if (register) "Create account" else "Log in") }
        form(action = action, method = FormMethod.post) {
            attributes["hx-post"] = action
            attributes["hx-target"] = "#form-errors"
            attributes["hx-swap"] = "innerHTML"
            div(classes = "error-slot") {
                id = "form-errors"
                if (errors.isNotEmpty()) {
                    ul(classes = "errors") {
                        for (error in errors) li { +error }
                    }
                }
            }
            label {
                +"Username"
                textInput(name = "username") { required = true }
            }
            if (register) {
                label {
                    +"Email"
                    emailInput(name = "email") { required = true }
                }
            }
            label {
                +"Password"
                passwordInput(name = "password") { required = true }
            }
            button(type = ButtonType.submit) { +(if (register) "Create account" else "Log in") }
        }
        p(classes = "meta") {
            if (register) {
                +"Already have an account? "
                a(href = "/login") { +"Log in" }
            } else {
                +"No account? "
                a(href = "/register") { +"Create one" }
                +" — or try the demo user: demo / password123"
            }
        }
    }
}
