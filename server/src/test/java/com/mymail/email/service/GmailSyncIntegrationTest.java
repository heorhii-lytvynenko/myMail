package com.mymail.email.service;

import com.google.api.client.http.HttpTransport;
import com.google.api.client.http.LowLevelHttpRequest;
import com.google.api.client.http.LowLevelHttpResponse;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.client.testing.http.MockLowLevelHttpRequest;
import com.google.api.client.testing.http.MockLowLevelHttpResponse;
import com.google.api.services.gmail.Gmail;
import com.google.auth.oauth2.AccessToken;
import com.mymail.MailApplication;
import com.mymail.integration.google.entities.GoogleAccount;
import com.mymail.integration.google.factory.GmailClientFactory;
import com.mymail.integration.google.repository.GoogleAccountRepository;
import com.mymail.integration.google.service.GoogleOAuthService;
import com.mymail.integration.google.service.GoogleSettings;
import com.mymail.user.entities.User;
import com.mymail.user.repository.UserRepository;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@Testcontainers
@SpringBootTest(classes = MailApplication.class, properties = {
        "auth0.domain=tenant.invalid", "auth0.audience=test-api", "auth0.client-id=test", "auth0.client-secret=test",
        "google.oauth.enabled=true", "google.oauth.client-id=test-client",
        "google.oauth.client-secret=test-secret",
        "google.oauth.token-encryption-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
        "logging.level.root=ERROR", "spring.main.banner-mode=off"})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class GmailSyncIntegrationTest {
    @Container static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        properties.add("spring.datasource.username", POSTGRES::getUsername);
        properties.add("spring.datasource.password", POSTGRES::getPassword);
    }

    private static final long START = Instant.parse("2026-01-01T00:00:00Z").getEpochSecond();

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserRepository users;
    @Autowired GoogleAccountRepository accounts;
    @MockitoBean GoogleOAuthService google;
    @MockitoBean GmailClientFactory clients;
    final FakeGmail inbox = new FakeGmail();

    @BeforeEach void setup() {
        jdbc.execute("truncate table emails, google_oauth_states, google_accounts, users cascade");
        User user = new User();
        user.setIdpId("alice");
        user.setEmail("alice@example.com");
        users.save(user);
        GoogleAccount account = new GoogleAccount();
        account.setUser(user);
        account.setGoogleUserId("gmail@example.com");
        account.setEmail("gmail@example.com");
        account.setGrantedScope(GoogleSettings.SCOPE);
        account.setAccessToken(new AccessToken("access", Date.from(Instant.now().plusSeconds(3600))));
        accounts.save(account);
        when(google.profileEmail(anyString())).thenReturn("gmail@example.com");
        when(clients.create(any())).thenAnswer(call ->
                new Gmail.Builder(inbox, GsonFactory.getDefaultInstance(), null).setApplicationName("test").build());
    }

    @Test void firstSyncSavesNewest20AndRepeatingItAddsNothing() throws Exception {
        inbox.receive(1, 130);
        assertSync("NEWEST", 20, false, true);
        assertSaved(111, 130);
        assertEquals(1, inbox.batches);
        assertSync("NEWEST", 0, false, true);
        assertSaved(111, 130);
        assertEquals("Subject 130", jdbc.queryForObject("select subject from emails order by received_at desc limit 1", String.class));
    }

    @Test void olderSavesTheNext20UntilTheInboxEnds() throws Exception {
        inbox.receive(1, 50);
        assertSync("NEWEST", 20, false, true);
        assertSync("OLDER", 20, false, true);
        assertSaved(11, 50);
        assertSync("OLDER", 10, false, false);
        assertSaved(1, 50);
        assertSync("OLDER", 0, false, false);
    }

    @Test void exactly20EmailsHaveNothingOlder() throws Exception {
        inbox.receive(1, 20);
        assertSync("NEWEST", 20, false, false);
    }

    @Test void moreThan20NewEmailsLeaveNoHole() throws Exception {
        inbox.receive(1, 10);
        assertSync("NEWEST", 10, false, false);
        inbox.receive(11, 60);
        assertSync("NEWEST", 50, false, false);
        assertSaved(1, 60);
    }

    @Test void newEmailsAboveTheLimitContinueWithTheNextCall() throws Exception {
        inbox.receive(1, 10);
        assertSync("NEWEST", 10, false, false);
        inbox.receive(11, 160);
        assertSync("NEWEST", 100, true, false);
        assertSaved(1, 110);
        assertSync("NEWEST", 50, false, false);
        assertSaved(1, 160);
    }

    @Test void failureHalfwayKeepsSavedBatchesAndTheNextSyncFillsTheHole() throws Exception {
        inbox.receive(1, 10);
        assertSync("NEWEST", 10, false, false);
        inbox.receive(11, 60);
        inbox.failAfterBatches = 1;
        assertError("NEWEST", 502, "GOOGLE_MAIL_UNAVAILABLE");
        assertSaved(1, 30);
        inbox.failAfterBatches = Integer.MAX_VALUE;
        assertSync("NEWEST", 30, false, false);
        assertSaved(1, 60);
    }

    @Test void oneRateLimitedEmailFailsItsWholeBatch() throws Exception {
        inbox.receive(1, 5);
        inbox.errors.put("m3", 429);
        assertError("NEWEST", 502, "GOOGLE_MAIL_UNAVAILABLE");
        assertEquals(0, count());
        inbox.errors.put("m3", 404);
        assertSync("NEWEST", 4, false, false);
    }

    @Test void emailsReceivedInTheSameSecondAreNotLost() throws Exception {
        for (int i = 1; i <= 130; i++) inbox.times.put("m" + i, START);
        assertSync("NEWEST", 20, false, true);
        for (int i = 0; i < 5; i++) assertSync("OLDER", 20, false, true);
        assertSync("OLDER", 10, false, false);
        assertEquals(130, count());
    }

    @Test void parallelFirstSyncsDoNotConflict() throws Exception {
        inbox.receive(1, 20);
        inbox.firstBatchBarrier = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var calls = List.of(executor.submit(() -> sync("NEWEST")), executor.submit(() -> sync("NEWEST")));
            for (var call : calls) assertEquals(200, call.get(60, TimeUnit.SECONDS).status());
        }
        assertSaved(1, 20);
    }

    @Test void disconnectDuringSyncSavesNothing() throws Exception {
        inbox.receive(1, 5);
        inbox.beforeBatch = () -> jdbc.update("delete from google_accounts");
        assertError("NEWEST", 404, "GOOGLE_DISCONNECTED");
        assertEquals(0, count());
    }

    @Test void changedAddressDuringSyncSavesNothing() throws Exception {
        inbox.receive(1, 5);
        inbox.beforeBatch = () -> jdbc.update("update google_accounts set email = 'other@example.com'");
        assertError("NEWEST", 409, "GOOGLE_ACCOUNT_CHANGED");
        assertEquals(0, count());
    }

    @Test void directionDefaultsToNewestAndRejectsUnknownValues() throws Exception {
        inbox.receive(1, 1);
        assertError("SIDEWAYS", 400, "VALIDATION_FAILED");
        var result = mvc.perform(post("/integrations/google/emails/sync")
                .with(jwt().jwt(token -> token.subject("alice").expiresAt(Instant.now().plusSeconds(600))))).andReturn().getResponse();
        assertEquals(200, result.getStatus());
        assertEquals("no-store", result.getHeader("Cache-Control"));
        assertEquals(1, count());
        assertEquals(401, mvc.perform(post("/integrations/google/emails/sync")).andReturn().getResponse().getStatus());
    }

    @Test void listContinuesAfterTheLastEmailWithoutRepeatsOrGaps() throws Exception {
        for (int i = 1; i <= 5; i++) inbox.times.put("m" + i, START);
        assertSync("NEWEST", 5, false, false);
        List<String> expected = jdbc.queryForList("select id::text from emails order by received_at desc, id desc", String.class);

        var first = list(200, "size", "2");
        inbox.receive(6, 8);
        assertSync("NEWEST", 3, false, false);
        var second = list(200, "size", "2", "after", first.get("nextCursor").asString());
        var last = list(200, "size", "2", "after", second.get("nextCursor").asString());

        List<String> ids = new ArrayList<>();
        for (var part : List.of(first, second, last)) part.get("content").forEach(email -> ids.add(email.get("id").asString()));
        assertEquals(expected, ids);
        assertTrue(last.get("nextCursor").isNull());
        assertEquals(8, list(200, "size", "1000").get("content").size());
        assertEquals("INVALID_EMAIL_CURSOR", list(400, "after", java.util.UUID.randomUUID().toString()).get("error").asString());
        assertEquals("VALIDATION_FAILED", list(400, "size", "0").get("error").asString());
    }

    private tools.jackson.databind.JsonNode list(int status, String... params) throws Exception {
        var request = get("/integrations/google/emails");
        for (int i = 0; i < params.length; i += 2) request.param(params[i], params[i + 1]);
        var response = mvc.perform(request
                .with(jwt().jwt(token -> token.subject("alice").expiresAt(Instant.now().plusSeconds(600))))).andReturn().getResponse();
        assertEquals(status, response.getStatus(), response.getContentAsString());
        return new JsonMapper().readTree(response.getContentAsString());
    }

    private record Result(int status, String body) { }

    private Result sync(String direction) throws Exception {
        var response = mvc.perform(post("/integrations/google/emails/sync").param("direction", direction)
                .with(jwt().jwt(token -> token.subject("alice").expiresAt(Instant.now().plusSeconds(600))))).andReturn().getResponse();
        return new Result(response.getStatus(), response.getContentAsString());
    }

    private void assertSync(String direction, int savedCount, boolean hasNewer, boolean hasOlder) throws Exception {
        Result result = sync(direction);
        assertEquals(200, result.status(), result.body());
        var body = new JsonMapper().readTree(result.body());
        assertEquals(savedCount, body.get("savedCount").asInt());
        assertEquals(hasNewer, body.get("hasNewer").asBoolean());
        assertEquals(hasOlder, body.get("hasOlder").asBoolean());
    }

    private void assertError(String direction, int status, String code) throws Exception {
        Result result = sync(direction);
        assertEquals(status, result.status(), result.body());
        assertEquals(code, new JsonMapper().readTree(result.body()).get("error").asString());
    }

    private int count() {
        return jdbc.queryForObject("select count(*) from emails", Integer.class);
    }

    private void assertSaved(int first, int last) {
        assertEquals(java.util.stream.IntStream.rangeClosed(first, last).boxed().toList(),
                jdbc.queryForList("select google_message_id from emails", String.class).stream()
                        .map(id -> Integer.parseInt(id.substring(1))).sorted().toList());
    }

    private static class FakeGmail extends HttpTransport {
        final Map<String, Long> times = new ConcurrentHashMap<>();
        final Map<String, Integer> errors = new ConcurrentHashMap<>();
        volatile int batches;
        volatile int failAfterBatches = Integer.MAX_VALUE;
        volatile CyclicBarrier firstBatchBarrier;
        volatile Runnable beforeBatch = () -> { };

        void receive(int first, int last) {
            for (int i = first; i <= last; i++) times.put("m" + i, START + i * 60L);
            batches = 0;
        }

        @Override protected LowLevelHttpRequest buildRequest(String method, String url) {
            return new MockLowLevelHttpRequest(url) {
                @Override public LowLevelHttpResponse execute() throws IOException {
                    return url.contains("/batch") ? batch(getContentAsString()) : list(url);
                }
            };
        }

        private LowLevelHttpResponse list(String url) {
            Map<String, String> query = java.util.Arrays.stream(url.substring(url.indexOf('?') + 1).split("&"))
                    .map(pair -> pair.split("=", 2))
                    .collect(Collectors.toMap(pair -> pair[0], pair -> URLDecoder.decode(pair[1], StandardCharsets.UTF_8)));
            assertEquals("INBOX", query.get("labelIds"));
            String q = query.getOrDefault("q", "");
            List<String> ids = times.entrySet().stream()
                    .filter(email -> !q.startsWith("after:") || email.getValue() > Long.parseLong(q.substring(6)))
                    .filter(email -> !q.startsWith("before:") || email.getValue() < Long.parseLong(q.substring(7)))
                    .sorted(Map.Entry.<String, Long>comparingByValue().reversed()
                            .thenComparing(Map.Entry.comparingByKey(Comparator.reverseOrder())))
                    .map(Map.Entry::getKey).toList();
            int from = Integer.parseInt(query.getOrDefault("pageToken", "0"));
            int to = Math.min(ids.size(), from + Integer.parseInt(query.get("maxResults")));
            String messages = ids.subList(from, to).stream().map(id -> "{\"id\":\"" + id + "\"}")
                    .collect(Collectors.joining(","));
            String next = to < ids.size() ? ",\"nextPageToken\":\"" + to + "\"" : "";
            return new MockLowLevelHttpResponse().setContentType("application/json")
                    .setContent(ids.isEmpty() ? "{}" : "{\"messages\":[" + messages + "]" + next + "}");
        }

        private LowLevelHttpResponse batch(String request) throws IOException {
            beforeBatch.run();
            CyclicBarrier barrier = firstBatchBarrier;
            if (barrier != null) {
                try { barrier.await(30, TimeUnit.SECONDS); }
                catch (Exception ex) { throw new IOException(ex); }
                firstBatchBarrier = null;
            }
            if (batches >= failAfterBatches) return new MockLowLevelHttpResponse().setStatusCode(500);
            batches++;
            List<String> parts = new ArrayList<>();
            Matcher get = Pattern.compile("/messages/(m\\d+)\\?\\S*format=metadata").matcher(request);
            while (get.find()) {
                String id = get.group(1);
                Integer error = errors.get(id);
                String body = error != null ? "{\"error\":{\"code\":" + error + ",\"message\":\"error\"}}"
                        : "{\"id\":\"" + id + "\",\"threadId\":\"t" + id + "\",\"snippet\":\"Preview\",\"internalDate\":\""
                        + times.get(id) * 1000 + "\",\"payload\":{\"headers\":[{\"name\":\"Subject\",\"value\":\"Subject "
                        + id.substring(1) + "\"}]}}";
                parts.add("--b\r\nContent-Type: application/http\r\nContent-ID: response-" + (parts.size() + 1)
                        + "\r\n\r\nHTTP/1.1 " + (error == null ? "200 OK" : error + " Error")
                        + "\r\nContent-Type: application/json\r\nContent-Length: " + body.length()
                        + "\r\n\r\n" + body + "\r\n");
            }
            assertTrue(!parts.isEmpty() && parts.size() <= 20, "batch size " + parts.size());
            return new MockLowLevelHttpResponse().setContentType("multipart/mixed; boundary=b")
                    .setContent(String.join("", parts) + "--b--\r\n");
        }
    }
}
