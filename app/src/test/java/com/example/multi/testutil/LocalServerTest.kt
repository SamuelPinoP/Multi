package com.example.multi.testutil

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException
import java.net.URL

/** The web server that the tests' stand-ins for AI Multi are made of. */
class LocalServerTest {

    private class Greeter : LocalServer() {
        override fun answer(request: Request) = 200 to "Hello"
    }

    /** Whether it answers someone who gives up soon: Windows takes two seconds to say that nobody is there. */
    private fun LocalServer.answersAtOnce(): Boolean = try {
        URL(origin).openConnection().apply { connectTimeout = 10 }.getInputStream().close()
        true
    } catch (e: IOException) {
        false
    }

    /** Now and then one did, so a test that closes it to put AI Multi out of reach failed by chance (#884). */
    @Test
    fun onceClosed_itAnswersNothing() {
        val answers = (1..300).count {
            val server = Greeter()
            // Closed before its first answer, it may not wait for requests yet, and this would prove nothing.
            assertEquals("Hello", URL(server.origin).readText())
            server.close()
            server.answersAtOnce()
        }
        assertEquals("Closed servers that answered", 0, answers)
    }
}
