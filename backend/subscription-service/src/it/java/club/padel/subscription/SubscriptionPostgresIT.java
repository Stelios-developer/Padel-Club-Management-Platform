package club.padel.subscription;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import club.padel.common.clients.MemberClient;
import club.padel.common.clients.Models.MemberView;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Testcontainers
@SpringBootTest(properties = {"spring.cloud.config.enabled=false", "spring.config.import="})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class SubscriptionPostgresIT {
  static final UUID MEMBER = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
  static final String BODY =
      "{\"memberId\":\"" + MEMBER + "\",\"plan\":\"MONTHLY\",\"startsOn\":\"2026-10-01\"}";
  static final String KEY = UUID.randomUUID().toString();
  static String original;
  static ApplicationContext firstContext;

  @Container
  static final PostgreSQLContainer postgres =
      new PostgreSQLContainer("postgres:17-alpine")
          .withDatabaseName("subscription_it")
          .withUsername("it_user")
          .withPassword("isolated-it-only")
          .withCreateContainerCmdModifier(
              cmd -> cmd.getHostConfig().withMemory(192L * 1024 * 1024));

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry properties) {
    properties.add("spring.datasource.url", postgres::getJdbcUrl);
    properties.add("spring.datasource.username", postgres::getUsername);
    properties.add("spring.datasource.password", postgres::getPassword);
    properties.add(
        "spring.flyway.locations", () -> "classpath:db/migration,classpath:db/postgresql");
  }

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired ApplicationContext context;
  @MockitoBean MemberClient members;
  @MockitoBean JwtDecoder decoder;

  @BeforeEach
  void downstream() {
    when(members.get(MEMBER))
        .thenReturn(new MemberView(MEMBER, "alice", "Alice", "alice@example.invalid", "123", true));
  }

  org.springframework.test.web.servlet.MvcResult activate(String key, String body, String actor)
      throws Exception {
    return mvc.perform(
            post("/api/subscriptions")
                .with(
                    jwt()
                        .jwt(j -> j.subject(actor))
                        .authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
                .header("Idempotency-Key", key)
                .contentType("application/json")
                .content(body))
        .andReturn();
  }

  @Test
  @Order(1)
  @DirtiesContext(methodMode = DirtiesContext.MethodMode.AFTER_METHOD)
  void responseDomainWriteAndOutboxAreCommittedTogetherBeforeRestart() throws Exception {
    var result = activate(KEY, BODY, "admin-one");
    assertThat(result.getResponse().getStatus()).isEqualTo(200);
    original = result.getResponse().getContentAsString();
    firstContext = context;
    assertThat(jdbc.queryForObject("SELECT count(*) FROM subscriptions", Integer.class)).isOne();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events", Integer.class)).isOne();
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM idempotency_requests WHERE response IS NOT NULL",
                Integer.class))
        .isOne();
    // Domain changes after the first response must not change its replay snapshot.
    jdbc.update("UPDATE subscriptions SET status='CANCELLED'");
  }

  @Test
  @Order(2)
  void freshApplicationContextReplaysSnapshotWithoutASecondSubscriptionOrEvent() throws Exception {
    assertThat(context).isNotSameAs(firstContext);
    var result = activate(KEY, BODY, "admin-one");
    assertThat(result.getResponse().getStatus()).isEqualTo(200);
    assertThat(result.getResponse().getContentAsString()).isEqualTo(original);
    assertThat(jdbc.queryForObject("SELECT status FROM subscriptions", String.class))
        .isEqualTo("CANCELLED");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM subscriptions", Integer.class)).isOne();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events", Integer.class)).isOne();
  }

  @Test
  @Order(3)
  void sameKeyIsScopedToActorAndDifferentPayloadIsRejected() throws Exception {
    var conflict = activate(KEY, BODY.replace("MONTHLY", "ANNUAL"), "admin-one");
    assertThat(conflict.getResponse().getStatus()).isEqualTo(409);
    assertThat(activate(KEY, BODY, "admin-two").getResponse().getStatus()).isEqualTo(200);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM subscriptions", Integer.class))
        .isEqualTo(2);
  }

  @Test
  @Order(4)
  void failedActivationRollsBackClaimAndRetryWithSameKeyCanSucceed() throws Exception {
    String key = UUID.randomUUID().toString();
    String body = BODY.replace("2026-10-01", "2026-11-01");
    when(members.get(MEMBER))
        .thenReturn(
            new MemberView(MEMBER, "alice", "Alice", "alice@example.invalid", "123", false));
    assertThat(activate(key, body, "admin-one").getResponse().getStatus()).isEqualTo(409);
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM idempotency_requests WHERE request_key=?",
                Integer.class,
                UUID.fromString(key)))
        .isZero();
    downstream();
    assertThat(activate(key, body, "admin-one").getResponse().getStatus()).isEqualTo(200);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM subscriptions", Integer.class))
        .isEqualTo(3);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events", Integer.class))
        .isEqualTo(3);
  }

  @Test
  @Order(5)
  void simultaneousActivationsForTheSameDatesRecordOnePayment() throws Exception {
    var body = BODY.replace("2026-10-01", "2027-01-01");
    var gate = new CountDownLatch(1);
    var pool = Executors.newFixedThreadPool(4);
    try {
      var requests = new ArrayList<Future<Integer>>();
      for (int i = 0; i < 4; i++) {
        String actor = "admin-" + i;
        requests.add(
            pool.submit(
                () -> {
                  gate.await();
                  return activate(UUID.randomUUID().toString(), body, actor)
                      .getResponse()
                      .getStatus();
                }));
      }
      gate.countDown();
      var statuses = new ArrayList<Integer>();
      for (var request : requests) statuses.add(request.get(30, TimeUnit.SECONDS));
      assertThat(statuses).containsExactlyInAnyOrder(200, 409, 409, 409);
    } finally {
      gate.countDown();
      pool.shutdownNow();
    }
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM subscriptions WHERE starts_on='2027-01-01'", Integer.class))
        .isOne();
  }

  void insert(String startsOn, String endsOn) {
    jdbc.update(
        "INSERT INTO subscriptions (id,member_id,plan,starts_on,ends_on,paid_cents,status) VALUES"
            + " (?,?,'MONTHLY',?::date,?::date,4900,'ACTIVE')",
        UUID.randomUUID(),
        MEMBER,
        startsOn,
        endsOn);
  }

  @Test
  @Order(6)
  void sqlWritersCannotOverlapButOlderOverlapsCanStillBeCancelled() throws Exception {
    insert("2028-01-01", "2028-01-31");
    insert("2028-02-01", "2028-02-29");
    assertThatThrownBy(() -> insert("2028-01-31", "2028-02-27"))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("already has an active subscription");
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "UPDATE subscriptions SET ends_on='2028-02-01' WHERE starts_on='2028-01-01'"))
        .isInstanceOf(DataIntegrityViolationException.class);
    // A duplicate recorded before this rule existed.
    jdbc.execute("ALTER TABLE subscriptions DISABLE TRIGGER subscriptions_no_active_overlap");
    insert("2028-01-02", "2028-01-30");
    jdbc.execute("ALTER TABLE subscriptions ENABLE TRIGGER subscriptions_no_active_overlap");
    var duplicate =
        jdbc.queryForObject(
            "SELECT id FROM subscriptions WHERE starts_on='2028-01-02'", UUID.class);
    assertThat(
            mvc.perform(
                    delete("/api/subscriptions/" + duplicate)
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_STAFF"))))
                .andReturn()
                .getResponse()
                .getStatus())
        .isEqualTo(200);
    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM subscriptions WHERE id=?", String.class, duplicate))
        .isEqualTo("CANCELLED");
  }
}
