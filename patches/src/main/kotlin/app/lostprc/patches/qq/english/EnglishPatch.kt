package app.lostprc.patches.qq.english

import app.lostprc.patches.shared.Constants.COMPATIBILITY_QQ_ENGLISH
import app.morphe.patcher.patch.resourcePatch
import org.w3c.dom.Element
import java.util.Properties
import java.util.logging.Logger

private const val TRANSLATIONS = "/qq/english/strings.properties"

@Suppress("unused")
val englishPatch = resourcePatch(
    name = "English UI",
    description = "Replaces QQ's Chinese UI strings with English translations.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_QQ_ENGLISH)
    dependsOn(feedsTitlesPatch)

    execute {
        val translations = Properties().apply {
            val stream = object {}.javaClass.getResourceAsStream(TRANSLATIONS)
                ?: throw IllegalStateException("Missing $TRANSLATIONS in patches bundle")
            stream.reader(Charsets.UTF_8).use(::load)
        }

        // ponytail: only <string> in values/ is replaced (default locale, so English shows on any device locale);
        // plurals/string-arrays and text hardcoded in dex, native NT kernel or H5 pages stay Chinese.
        var replaced = 0
        document("res/values/strings.xml").use { document ->
            val strings = document.getElementsByTagName("string")
            for (i in 0 until strings.length) {
                val element = strings.item(i) as Element
                // Leave styled strings intact rather than flattening spans and links.
                if (element.getElementsByTagName("*").length != 0) continue
                val english = translations.getProperty(element.getAttribute("name")) ?: continue
                element.textContent = escape(english)
                replaced++
            }
        }
        check(replaced > 0) { "No English translations matched this APK" }

        Logger.getLogger("EnglishQQ").info("English UI: replaced $replaced of ${translations.size} translated strings")
    }
}

/** Escapes text so aapt2 keeps it literally. */
internal fun escape(text: String): String {
    val escaped = text.replace("\\", "\\\\").replace("'", "\\'").replace("\"", "\\\"")
        .replace("\n", "\\n").replace("\t", "\\t")
    return "\"$escaped\""
}
