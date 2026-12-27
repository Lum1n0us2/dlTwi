package io.github.lum1n0us2.dltwi

import android.content.Intent
import android.widget.FrameLayout
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Run in a fresh emulator. The fixture is local and its WebView cannot load network resources. */
class SessionWebViewTest {
    @Test fun confirmedMediaBecomesReadableInTheSamePage() {
        val runner = InstrumentationRegistry.getInstrumentation()
        val activity = runner.startActivitySync(Intent(runner.targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val url = "https://x.com/alice/status/42"
        val photo = "https://pbs.twimg.com/media/sample?format=jpg&name=small"
        val video = "https://video.twimg.com/ext_tw_video/123/pu/vid/640x360/clip.mp4"
        val fixture = """
            <!doctype html><html><body>
            <article data-testid="tweet">
              <div data-testid="quoteTweet"><a href="/other/status/99"><time>Earlier</time></a></div>
              <time>Today</time>
              <div data-testid="sensitiveMediaWarning"><button id="show">Show</button></div>
              <div id="wrap" style="filter:blur(10px)" role="link">
                <a href="/alice/status/42/photo/1"><img width="140" height="100" src="$photo"></a>
                <a href="/alice/status/42/video/2">
                  <div data-testid="videoPlayer">
                    <video width="140" height="100" preload="none"
                        poster="https://pbs.twimg.com/ext_tw_video_thumb/123/pu/img/preview.jpg">
                      <source type="video/mp4" src="$video">
                    </video>
                  </div>
                </a>
              </div>
            </article>
            <article data-testid="tweet"><a href="/other/status/88"><time>Reply</time></a>
              <a href="/other/status/88/photo/1"><img src="https://pbs.twimg.com/media/wrong.jpg"></a>
            </article>
            <script>
              document.getElementById('show').onclick = function() {
                this.parentNode.remove()
                document.getElementById('wrap').style.filter = 'blur(0px)'
              }
            </script>
            </body></html>
        """.trimIndent()
        val results = LinkedBlockingQueue<String>()
        val hints = LinkedBlockingQueue<String>()
        var reader: XReader? = null
        try {
            runner.runOnMainSync {
                val session = XProfiles.open(activity)
                session.web.settings.blockNetworkLoads = true
                activity.addContentView(session.web, FrameLayout.LayoutParams(-1, -1))
                reader = XReader(session, "42", url, { hints.add(it) }) { results.add(it) }
                reader!!.resume()
                session.web.loadDataWithBaseURL(url, fixture, "text/html", "UTF-8", url)
            }
            val messages = mutableListOf<String>()
            for (i in 1..12) {
                val hint = hints.poll(1, TimeUnit.SECONDS) ?: continue
                messages.add(hint)
                if (hint.contains("보기를")) break
            }
            assertTrue("Expected warning, received $messages", messages.any { it.contains("보기를") })
            assertTrue(results.isEmpty())
            // Simulate the user's explicit confirmation in this synthetic page only.
            runner.runOnMainSync { reader!!.browser.evaluateJavascript("document.getElementById('show').click()", null) }
            val json = results.poll(8, TimeUnit.SECONDS)
            assertNotNull("WebView did not detect the displayed photo", json)
            val post = XPage.resolve("42", json!!) { error("No network expected") }
            assertEquals("alice", post.author)
            assertEquals(2, post.items.size)
            assertEquals(photo.replace("small", "orig"), post.items[0].formats.single().url)
            assertEquals(video, post.items[1].formats.single().url)
        } finally {
            runner.runOnMainSync {
                reader?.close()
                activity.finish()
            }
        }
    }
}
