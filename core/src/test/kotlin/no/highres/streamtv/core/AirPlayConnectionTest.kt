package no.highres.streamtv.core

import no.highres.streamtv.core.airplay.AirPlayConnection
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket

class AirPlayConnectionTest {
    /** Regression: the port must be the receiver's, not the unconnected Socket's own port (0). */
    @Test fun connectsToTheGivenPort() {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            AirPlayConnection("127.0.0.1", server.localPort, connectTimeoutMs = 2000).use { conn ->
                assertTrue(conn.isOpen)
            }
        }
    }
}
