package me.jagajaga.persist

import android.webkit.WebView
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import me.jagajaga.persist.android.OfflineHtml
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.text.TextLayoutResult
import me.jagajaga.persist.ui.markdown.MarkdownText
import me.jagajaga.persist.ui.viewer.AppUriHandler
import me.jagajaga.persist.ui.viewer.LinkRouter
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ArtifactLinkTest {
    @get:Rule val compose = createComposeRule()

    @Test fun offlineDiagramCanRunItsOwnControls() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val html = ctx.cacheDir.resolve("diagram-test.html")
        html.writeText("""<button onclick="document.title='selected'">Switch</button>""")
        compose.setContent { OfflineHtml(html) }
        var browser: WebView? = null
        compose.waitUntil(10000) {
            runCatching { onView(isAssignableFrom(WebView::class.java)).check { view, _ -> browser = view as WebView } }
            browser != null
        }
        val clicked = java.util.concurrent.atomic.AtomicBoolean()
        compose.waitUntil(10000) {
            compose.runOnUiThread {
                browser!!.evaluateJavascript("document.querySelector('button')?.click(); document.title") {
                    if (it == "\"selected\"") clicked.set(true)
                }
            }
            clicked.get()
        }
        compose.runOnUiThread {
            check(browser!!.settings.blockNetworkLoads)
            check(!browser!!.settings.allowFileAccess && !browser!!.settings.allowContentAccess)
        }
    }

    @Test fun tapBothLinks() {
        val old = LinkRouter.handler
        val opened = mutableListOf<String>()
        LinkRouter.handler = AppUriHandler({ error("External link: $it") }, { path, _ -> opened += path })
        try {
            compose.setContent {
                MarkdownText("[Open the interactive setup diagram](sandbox:/mnt/data/setup.html) · [View the cloud flow as an image](sandbox:/mnt/data/setup.png)")
            }
            val node = compose.onNodeWithText("Open the interactive", substring = true)
            val layout = mutableListOf<TextLayoutResult>()
            node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layout) }
            val result = layout.first()
            for (word in listOf("diagram", "image")) {
                val point = result.getBoundingBox(result.layoutInput.text.text.indexOf(word)).center
                node.performTouchInput { click(point) }
                compose.waitForIdle()
            }
            assertEquals(listOf("/mnt/data/setup.html", "/mnt/data/setup.png"), opened)
        } finally {
            LinkRouter.handler = old
        }
    }
}
