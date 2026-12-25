package com.ibrahim.bagprint

import android.app.AlertDialog
import android.os.Looper
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.net.InetSocketAddress

/** An app that stays open must still hear of an update when the user comes back to it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-w360dp-h770dp-xhdpi")
class UpdateTest {
    private fun offered(ms: Long): AlertDialog? {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { Shadows.shadowOf(Looper.getMainLooper()).idle(); (ShadowDialog.getLatestDialog() as? AlertDialog)?.takeIf { it.isShowing }?.let { return it }; Thread.sleep(20) }
        return null
    }

    @Test fun returning() {
        App.ctx = org.robolectric.RuntimeEnvironment.getApplication()
        var code = 1; var down = false; var asked = 0
        val srv = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        srv.createContext("/version.json") { x -> asked++
            val d = """{"code":$code,"name":"9.9","apk":"a.apk","sha256":"00","notes":"x"}""".toByteArray()
            x.sendResponseHeaders(if (down) 500 else 200, d.size.toLong()); x.responseBody.use { it.write(d) } }
        srv.start()
        try {
            Updater.bases = listOf("http://127.0.0.1:${srv.address.port}/"); Updater.nextCheck = 0L
            val a = Robolectric.buildActivity(MainActivity::class.java).setup()
            assertNull("nothing new yet", offered(1500)); assertEquals(1, asked)
            code = 99
            a.pause().resume(); assertNull("asked again too soon", offered(700)); assertEquals(1, asked)
            Updater.nextCheck = 0L; down = true
            a.pause().resume(); assertNull(offered(700)); assertEquals(2, asked)
            down = false   // the connection is back: no waiting
            a.pause().resume(); val d = offered(5000); assertNotNull("not offered on return", d)
            a.pause().resume(); offered(300); assertSame("offered twice", d, ShadowDialog.getLatestDialog())
            d!!.getButton(AlertDialog.BUTTON_NEGATIVE).performClick(); Shadows.shadowOf(Looper.getMainLooper()).idle()
            a.pause().resume(); assertNull("nags after 'later'", offered(700))
        } finally { srv.stop(0) }
    }
}
