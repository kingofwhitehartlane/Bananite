package ir.mums.stufood.data.auth

import ir.mums.stufood.data.html.snapshotForm
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

/**
 * The control the login page submits with. Exactly one of the two shapes is set:
 *  - an ASP.NET postback link/button: [eventTarget] goes into `__EVENTTARGET`;
 *  - a plain submit button: its [submitName]/[submitValue] pair is sent like a click.
 */
internal class LoginButton(
    val eventTarget: String? = null,
    val submitName: String? = null,
    val submitValue: String = ""
)

/**
 * What the login page offers, read from the page the site has just served.
 *
 * Nothing in here is baked in from a capture: the form action, the names of the username /
 * password / captcha inputs, the login button and the captcha URL are all discovered from
 * the live HTML, so a renamed control or a different server prefix still works, and when
 * something cannot be found [missing] says exactly what, for the message and the log.
 */
internal class LoginPage(
    /** Absolute URL the form posts to ("" when the page has no form). */
    val formAction: String,
    /** Hidden/text inputs of the form (ViewState, EventValidation ...). Session state: never log values. */
    val fields: Map<String, String>,
    /** Absolute URL of the captcha image ("" when the page has none). */
    val captchaSrc: String,
    val userField: String?,
    val passwordField: String?,
    val captchaField: String?,
    val button: LoginButton?
) {
    /** Human-readable names of everything that could not be found; empty when all is there. */
    fun missing(): List<String> = buildList {
        if (formAction.isEmpty()) add("form")
        if (userField == null) add("username input")
        if (passwordField == null) add("password input")
        if (captchaField == null) add("captcha input")
        if (captchaSrc.isEmpty()) add("captcha image")
        if (button == null) add("login button")
    }

    /** True when a form postback has everything it needs. */
    val canPostBack: Boolean
        get() = formAction.isNotEmpty() && userField != null && passwordField != null &&
            captchaField != null && button != null

    /** For the log: what was found, by NAME only (never a field value, never a query string). */
    fun describe(): String =
        "form=${formAction.substringBefore('?').ifEmpty { "-" }} " +
            "user=${userField ?: "-"} password=${passwordField ?: "-"} captcha=${captchaField ?: "-"} " +
            "button=${button?.eventTarget ?: button?.submitName ?: "-"} " +
            "captchaImage=${captchaSrc.substringBefore('?').ifEmpty { "-" }} " +
            "fields=${fields.size}[${fields.keys.joinToString(",")}]"
}

internal object LoginPageParser {

    private val TEXT_TYPES = setOf("text", "tel", "number", "email", "search")
    private val LOGIN_WORDS = listOf("login", "signin", "sign_in", "sign-in")

    /** `WebForm_PostBackOptions("target", ...)` / `__doPostBack('target', ...)` -> target. */
    private val postBackTarget = Regex("""(?:WebForm_PostBackOptions|__doPostBack)\(\s*["']([^"']+)["']""")

    fun parse(html: String, pageUrl: String): LoginPage {
        val doc = Jsoup.parse(html, pageUrl)

        // The login form is the one that holds the password input.
        val password = doc.selectFirst("input[type=password]")
        val form: Element? = password
            ?.let { p -> generateSequence<Element>(p) { it.parent() }.firstOrNull { it.tagName() == "form" } }
            ?: doc.selectFirst("form")
        val scope: Element = form ?: doc

        fun Element.key() = (id() + " " + attr("name")).lowercase()

        val textInputs = scope.select("input").filter {
            it.attr("name").isNotBlank() && it.attr("type").lowercase().ifEmpty { "text" } in TEXT_TYPES
        }
        val captchaInput = textInputs.firstOrNull { "captcha" in it.key() }
        val others = textInputs.filter { it !== captchaInput }
        val userInput = others.firstOrNull { "user" in it.key() } ?: others.firstOrNull()

        // The captcha picture: an <img>, or an <input type=image> (this site uses the latter).
        val pictures = doc.select("img[src], input[type=image][src]")
        val captchaPicture = pictures.firstOrNull { "captcha" in it.id().lowercase() }
            ?: pictures.firstOrNull { "captcha" in it.attr("src").lowercase() }

        return LoginPage(
            formAction = form?.let { it.absUrl("action").ifEmpty { pageUrl } }.orEmpty(),
            fields = if (form != null) snapshotForm(doc) else emptyMap(),
            captchaSrc = captchaPicture?.absUrl("src").orEmpty(),
            userField = userInput?.attr("name"),
            passwordField = password?.attr("name")?.takeIf { it.isNotBlank() },
            captchaField = captchaInput?.attr("name"),
            button = findLoginButton(scope)
        )
    }

    /** `alert('...')` with a string literal, the way WebForms pages often report a result. */
    private val alertLiteral = Regex("""\balert\(\s*(['"])((?:\\.|(?!\1).)*)\1\s*\)""")

    /**
     * Messages a page shows to the person: `alert('...')` texts and visible error elements
     * (`alert-danger`, `text-danger`, ids with msg / message / error). Used to explain a
     * failed form login. Validators that stay hidden until the browser fires them
     * (display:none) are skipped, and a bare `alert` class is NOT used: the site's news box
     * on this very page has it. Heuristic by nature, so callers show a message only when
     * exactly one turns up, and log them all.
     */
    fun messages(html: String): List<String> {
        val found = LinkedHashSet<String>()
        alertLiteral.findAll(html).forEach { m ->
            found += m.groupValues[2].replace("\\'", "'").replace("\\\"", "\"").trim()
        }
        Jsoup.parse(html).select("[class~=(?i)alert-danger|text-danger|validation-summary-errors], [id~=(?i)msg|message|error]")
            .forEach { el ->
                val style = el.attr("style").replace(" ", "").lowercase()
                if ("display:none" in style || el.id().endsWith("Required", ignoreCase = true)) return@forEach
                found += el.text().trim()
            }
        return found.filter { it.isNotEmpty() && it.length <= 200 }.take(5)
    }

    private fun findLoginButton(scope: Element): LoginButton? {
        val candidates = scope.select("a[href], [onclick], button, input[type=submit], input[type=button]")
        for (el in candidates) {
            val script = el.attr("href") + " " + el.attr("onclick")
            val target = postBackTarget.find(script)?.groupValues?.get(1)
            val label = (el.id() + " " + (target ?: el.attr("name"))).lowercase()
            if (LOGIN_WORDS.none { it in label }) continue

            if (target != null) return LoginButton(eventTarget = target)
            val name = el.attr("name")
            if (name.isNotBlank() && el.tagName() != "a") {
                return LoginButton(submitName = name, submitValue = el.attr("value"))
            }
        }
        return null
    }
}
