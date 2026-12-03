package deedleague.platform;

import deedleague.support.AppTest;
import deedleague.support.FakeFacebook;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Forwarded headers are trusted only from Caddy at 127.0.0.1. The redirect URI the application
 * sends Facebook shows which scheme and host it believes the request used.
 */
class ProxyHeadersTest extends AppTest {

    /** Sends a raw GET from {@code localAddress} and returns the redirect_uri in the Location header. */
    private String redirectUriSeenFrom(String localAddress) throws IOException {
        try (Socket socket = new Socket()) {
            socket.bind(new InetSocketAddress(InetAddress.getByName(localAddress), 0));
            socket.connect(new InetSocketAddress("127.0.0.1", port()), 5000);
            socket.setSoTimeout(10000);
            String request = "GET /oauth2/authorization/facebook HTTP/1.1\r\n"
                    + "Host: localhost:" + port() + "\r\n"
                    + "X-Forwarded-Proto: https\r\n"
                    + "X-Forwarded-Host: deedleague.com\r\n"
                    + "X-Forwarded-For: 198.51.100.7\r\n"
                    + "Connection: close\r\n\r\n";
            OutputStream out = socket.getOutputStream();
            out.write(request.getBytes(StandardCharsets.US_ASCII));
            out.flush();
            InputStream in = socket.getInputStream();
            String response = new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
            String location = response.lines().filter(l -> l.regionMatches(true, 0, "Location:", 0, 9))
                    .findFirst().orElseThrow(() -> new AssertionError("no redirect:\n" + response)).substring(9).strip();
            return FakeFacebook.form(URI.create(location).getRawQuery()).get("redirect_uri");
        }
    }

    // @spec PLAT-WEB-001, ACCT-SIGNIN-007
    @Test
    void trustsForwardedHeadersFromLoopback() throws IOException {
        assertEquals("https://deedleague.com/login/oauth2/code/facebook", redirectUriSeenFrom("127.0.0.1"));
    }

    // @spec PLAT-WEB-002
    @Test
    void ignoresForwardedHeadersFromAnyOtherAddress() throws IOException {
        String uri = redirectUriSeenFrom("127.0.0.2");
        assertTrue(uri.startsWith("http://localhost:" + port() + "/"), "forwarded headers from 127.0.0.2 were trusted: " + uri);
    }
}
