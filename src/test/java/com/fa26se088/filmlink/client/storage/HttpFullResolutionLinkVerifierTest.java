package com.fa26se088.filmlink.client.storage;

import static org.assertj.core.api.Assertions.assertThat;

import com.fa26se088.filmlink.client.storage.FullResolutionLinkVerifier.LinkVerification;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * UC26: kiểm link file gốc chống SSRF. Không gọi Internet: các ca bị chặn dùng IP literal (không
 * phân giải DNS, không gửi request); các ca gửi request dùng {@link HttpServer} trên 127.0.0.1 với
 * verifier tạo bằng constructor chỉ dành cho test (cho phép loopback).
 */
class HttpFullResolutionLinkVerifierTest {

  private HttpServer server;
  private String baseUrl;
  private final List<String> methods = new CopyOnWriteArrayList<>();

  /** Verifier cho phép loopback, timeout ngắn để test chạy nhanh. */
  private HttpFullResolutionLinkVerifier loopbackVerifier;

  @BeforeEach
  void startServer() throws IOException {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.setExecutor(Executors.newFixedThreadPool(4));
    server.createContext("/ok", exchange -> respond(exchange, 200, null));
    server.createContext("/missing", exchange -> respond(exchange, 404, null));
    server.createContext(
        "/no-head",
        exchange -> respond(exchange, "HEAD".equals(exchange.getRequestMethod()) ? 405 : 200, null));
    server.createContext("/hop1", exchange -> respond(exchange, 302, "/hop2"));
    server.createContext("/hop2", exchange -> respond(exchange, 301, baseUrl + "/ok"));
    server.createContext("/loop", exchange -> respond(exchange, 302, "/loop"));
    server.createContext(
        "/to-private", exchange -> respond(exchange, 302, "http://10.0.0.1/file.zip"));
    server.createContext(
        "/to-metadata", exchange -> respond(exchange, 307, "http://169.254.169.254/latest/"));
    server.createContext(
        "/slow",
        exchange -> {
          try {
            Thread.sleep(2_000);
          } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
          }
          respond(exchange, 200, null);
        });
    server.start();
    baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    loopbackVerifier = new HttpFullResolutionLinkVerifier(Duration.ofMillis(800), true);
  }

  @AfterEach
  void stopServer() {
    server.stop(0);
  }

  // --- Mặc định chặn (bản Spring dùng) ---

  @ParameterizedTest(name = "Func113-UTCID01 [{index}] {0}")
  @DisplayName("Func113-UTCID01 verify blocks loopback, private, metadata and CGNAT addresses")
  @ValueSource(
      strings = {
        "http://127.0.0.1/file.zip",
        "http://127.0.0.1:8386/api/v1/files",
        "http://localhost/",
        "http://[::1]/",
        "http://169.254.169.254/latest/meta-data/",
        "http://10.0.0.1/",
        "http://172.16.5.4/",
        "http://192.168.1.10/",
        "http://0.0.0.0/",
        "http://100.64.0.1/",
        "http://224.0.0.1/",
        "http://[fd00::1]/",
        "http://[fe80::1]/"
      })
  void defaultVerifier_blocksInternalAddresses(String url) {
    LinkVerification result = new HttpFullResolutionLinkVerifier().verify(url);

    assertThat(result.reachable()).isFalse();
    assertThat(result.reason()).contains("nội bộ");
  }

  @ParameterizedTest(name = "Func113-UTCID02 [{index}] {0}")
  @DisplayName("Func113-UTCID02 verify rejects ftp, file and gopher schemes")
  @ValueSource(strings = {"ftp://example.com/file.zip", "file:///etc/passwd", "gopher://x/"})
  void defaultVerifier_rejectsNonHttpSchemes(String url) {
    LinkVerification result = new HttpFullResolutionLinkVerifier().verify(url);

    assertThat(result.reachable()).isFalse();
    assertThat(result.reason()).contains("http");
  }

  @Test
  @DisplayName("Func113-UTCID03 verify with default verifier never sends a request to localhost")
  void defaultVerifier_blocksLocalTestServer_noRequestSent() {
    LinkVerification result = new HttpFullResolutionLinkVerifier().verify(baseUrl + "/ok");

    assertThat(result.reachable()).isFalse();
    assertThat(methods).isEmpty();
  }

  @Test
  @DisplayName("Func113-UTCID04 verify rejects a malformed URL and a blank URL")
  void malformedUrl_isRejected() {
    assertThat(new HttpFullResolutionLinkVerifier().verify("http://exa mple.com").reachable())
        .isFalse();
    assertThat(new HttpFullResolutionLinkVerifier().verify("  ").reachable()).isFalse();
  }

  // --- Gửi request thật tới server localhost (constructor dành cho test) ---

  @Test
  @DisplayName("Func113-UTCID05 verify HEAD 200 is reachable")
  void head2xx_isReachable() {
    LinkVerification result = loopbackVerifier.verify(baseUrl + "/ok");

    assertThat(result).isEqualTo(LinkVerification.ok());
    assertThat(methods).containsExactly("HEAD");
  }

  @Test
  @DisplayName("Func113-UTCID06 verify HTTP 404 is unreachable with the status in the reason")
  void non2xx_isUnreachableWithStatusInReason() {
    LinkVerification result = loopbackVerifier.verify(baseUrl + "/missing");

    assertThat(result.reachable()).isFalse();
    assertThat(result.reason()).contains("404");
  }

  @Test
  @DisplayName("Func113-UTCID07 verify falls back to GET when HEAD returns 405")
  void head405_fallsBackToGet() {
    LinkVerification result = loopbackVerifier.verify(baseUrl + "/no-head");

    assertThat(result.reachable()).isTrue();
    assertThat(methods).containsExactly("HEAD", "GET");
  }

  @Test
  @DisplayName("Func113-UTCID08 verify follows redirects (302 then 301) to a 200 page")
  void followsUpToThreeRedirects() {
    LinkVerification result = loopbackVerifier.verify(baseUrl + "/hop1");

    assertThat(result.reachable()).isTrue();
    assertThat(methods).hasSize(3);
  }

  @Test
  @DisplayName("Func113-UTCID09 verify rejects a link redirecting more than 3 times")
  void moreThanThreeRedirects_isRejected() {
    LinkVerification result = loopbackVerifier.verify(baseUrl + "/loop");

    assertThat(result.reachable()).isFalse();
    assertThat(result.reason()).contains("chuyển hướng quá 3");
    // Link gốc + đúng 3 lần đi theo chuyển hướng.
    assertThat(methods).hasSize(4);
  }

  /** Mỗi bước chuyển hướng được kiểm lại host: không bị dẫn tới địa chỉ nội bộ. */
  @Test
  @DisplayName("Func113-UTCID10 verify blocks a redirect to a private or metadata address")
  void redirectToPrivateOrMetadataAddress_isBlocked() {
    LinkVerification toPrivate = loopbackVerifier.verify(baseUrl + "/to-private");
    LinkVerification toMetadata = loopbackVerifier.verify(baseUrl + "/to-metadata");

    assertThat(toPrivate.reachable()).isFalse();
    assertThat(toPrivate.reason()).contains("nội bộ");
    assertThat(toMetadata.reachable()).isFalse();
    assertThat(toMetadata.reason()).contains("nội bộ");
  }

  @Test
  @DisplayName("Func113-UTCID11 verify of a server slower than the timeout is unreachable")
  void slowServer_timesOut() {
    LinkVerification result = loopbackVerifier.verify(baseUrl + "/slow");

    assertThat(result.reachable()).isFalse();
    assertThat(result.reason()).contains("Không truy cập được");
  }

  @Test
  @DisplayName("Func113-UTCID12 verify allowing loopback still blocks other internal ranges")
  void loopbackAllowed_stillBlocksOtherInternalRanges() {
    assertThat(loopbackVerifier.verify("http://10.0.0.1/").reachable()).isFalse();
    assertThat(loopbackVerifier.verify("http://169.254.169.254/").reachable()).isFalse();
  }

  @Test
  @DisplayName("Func113-UTCID13 verify of null url returns \"Link trống.\"")
  void nullUrl_isRejected() {
    LinkVerification result = new HttpFullResolutionLinkVerifier().verify(null);

    assertThat(result.reachable()).isFalse();
    assertThat(result.reason()).isEqualTo("Link trống.");
  }

  @Test
  @DisplayName("Func113-UTCID14 verify of a redirect without Location header is unreachable")
  void redirectWithoutLocation_isRejected() {
    server.createContext("/no-location", exchange -> respond(exchange, 302, null));

    LinkVerification result = loopbackVerifier.verify(baseUrl + "/no-location");

    assertThat(result.reachable()).isFalse();
    assertThat(result.reason()).isEqualTo("Link chuyển hướng nhưng không có địa chỉ đích.");
    assertThat(methods).containsExactly("HEAD");
  }

  @Test
  @DisplayName("Func113-UTCID15 verify blocks 100.127.255.255, the last CGNAT address")
  void cgnatUpperEdge_isBlocked() {
    LinkVerification result =
        new HttpFullResolutionLinkVerifier().verify("http://100.127.255.255/");

    assertThat(result.reachable()).isFalse();
    assertThat(result.reason()).contains("nội bộ");
  }

  @Test
  @DisplayName("Func113-UTCID16 verify HTTP 204 (2xx without body) is reachable")
  void head204_isReachable() {
    server.createContext("/no-content", exchange -> respond(exchange, 204, null));

    LinkVerification result = loopbackVerifier.verify(baseUrl + "/no-content");

    assertThat(result).isEqualTo(LinkVerification.ok());
    assertThat(methods).containsExactly("HEAD");
  }

  private void respond(HttpExchange exchange, int status, String location) throws IOException {
    methods.add(exchange.getRequestMethod());
    if (location != null) {
      exchange.getResponseHeaders().add("Location", location);
    }
    exchange.sendResponseHeaders(status, -1);
    exchange.close();
  }
}
