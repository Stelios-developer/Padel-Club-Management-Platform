package club.padel.subscription;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import club.padel.common.clients.MemberClient;
import club.padel.common.clients.Models.MemberView;
import club.padel.common.events.OutboxRepository;
import club.padel.common.idempotency.Idempotency;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {"spring.cloud.config.enabled=false", "spring.config.import="})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SubscriptionApiTest {
  final UUID id = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
  @Autowired MockMvc mvc;
  @Autowired SubscriptionRepository repository;
  @Autowired OutboxRepository outbox;
  @Autowired tools.jackson.databind.json.JsonMapper mapper;
  @MockitoBean MemberClient members;
  @MockitoBean JwtDecoder jwtDecoder;
  // These H2 tests cover subscription rules; PostgreSQL idempotency is exercised by
  // scripts/e2e/e2e.mjs.
  @MockitoBean Idempotency idempotency;

  @BeforeEach
  void setup() {
    repository.deleteAll();
    outbox.deleteAll();
    when(members.get(id))
        .thenReturn(new MemberView(id, "alice", "Alice", "alice@example.com", "123", true));
    when(idempotency.execute(any(), anyString(), any(), eq(Subscription.View.class), any()))
        .thenAnswer(
            invocation -> ((java.util.function.Supplier<?>) invocation.getArgument(4)).get());
  }

  @Test
  void memberCannotRecordPayment() throws Exception {
    mvc.perform(
            post("/api/subscriptions")
                .with(jwt())
                .contentType("application/json")
                .content(
                    "{\"memberId\":\""
                        + id
                        + "\",\"plan\":\"MONTHLY\",\"startsOn\":\"2026-10-01\"}"))
        .andExpect(status().isForbidden());
    assertThat(repository.count()).isZero();
  }

  @Test
  void staffActivationCalculatesDatesAndRecordsEvent() throws Exception {
    mvc.perform(
            post("/api/subscriptions")
                .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType("application/json")
                .content(
                    "{\"memberId\":\""
                        + id
                        + "\",\"plan\":\"MONTHLY\",\"startsOn\":\"2026-10-01\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.endsOn").value("2026-10-31"))
        .andExpect(jsonPath("$.paidCents").value(4900));
    assertThat(outbox.count()).isEqualTo(1);
  }

  int activate(UUID member, String plan, String startsOn) throws Exception {
    return mvc.perform(
            post("/api/subscriptions")
                .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_STAFF")))
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType("application/json")
                .content(
                    "{\"memberId\":\""
                        + member
                        + "\",\"plan\":\""
                        + plan
                        + "\",\"startsOn\":\""
                        + startsOn
                        + "\"}"))
        .andReturn()
        .getResponse()
        .getStatus();
  }

  @Test
  void secondSubscriptionForTheSameDatesIsRefusedWithoutPaymentOrEvent() throws Exception {
    assertThat(activate(id, "MONTHLY", "2026-10-01")).isEqualTo(200);
    // Same dates, partly inside, last covered day, and around the existing one.
    assertThat(activate(id, "MONTHLY", "2026-10-01")).isEqualTo(409);
    assertThat(activate(id, "MONTHLY", "2026-09-15")).isEqualTo(409);
    assertThat(activate(id, "MONTHLY", "2026-10-31")).isEqualTo(409);
    assertThat(activate(id, "QUARTERLY", "2026-09-01")).isEqualTo(409);
    assertThat(repository.count()).isEqualTo(1);
    assertThat(outbox.count()).isEqualTo(1);
    mvc.perform(
            post("/api/subscriptions")
                .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType("application/json")
                .content(
                    "{\"memberId\":\""
                        + id
                        + "\",\"plan\":\"ANNUAL\",\"startsOn\":\"2026-10-10\"}"))
        .andExpect(
            jsonPath("$.detail")
                .value(
                    "This member already has a subscription from 2026-10-01 to 2026-10-31. Choose"
                        + " dates outside it."));
  }

  @Test
  void renewalAnotherMemberAndReplacementOfACancelledSubscriptionAreAllowed() throws Exception {
    var other = UUID.randomUUID();
    when(members.get(other))
        .thenReturn(new MemberView(other, "bob", "Bob", "bob@example.com", "456", true));
    assertThat(activate(id, "MONTHLY", "2026-10-01")).isEqualTo(200);
    assertThat(activate(id, "MONTHLY", "2026-11-01")).isEqualTo(200);
    assertThat(activate(id, "MONTHLY", "2026-09-01")).isEqualTo(200);
    assertThat(activate(other, "MONTHLY", "2026-10-01")).isEqualTo(200);
    var october = repository.overlapping(id, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31));
    assertThat(october).hasSize(1);
    mvc.perform(
            delete("/api/subscriptions/" + october.getFirst().id)
                .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_STAFF"))))
        .andExpect(status().isOk());
    assertThat(activate(id, "MONTHLY", "2026-10-01")).isEqualTo(200);
    assertThat(repository.count()).isEqualTo(5);
  }

  @Test
  void eligibilityHonorsStartAndEndAndCancellation() throws Exception {
    var subscription =
        repository.save(
            new Subscription(
                id, "MONTHLY", LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31), 4900));
    for (String date : List.of("2026-10-01", "2026-10-31"))
      mvc.perform(get("/api/subscriptions/eligibility/" + id + "?date=" + date).with(jwt()))
          .andExpect(jsonPath("$.eligible").value(true));
    for (String date : List.of("2026-09-30", "2026-11-01"))
      mvc.perform(get("/api/subscriptions/eligibility/" + id + "?date=" + date).with(jwt()))
          .andExpect(jsonPath("$.eligible").value(false));
    subscription.status = "CANCELLED";
    repository.save(subscription);
    mvc.perform(get("/api/subscriptions/eligibility/" + id + "?date=2026-10-15").with(jwt()))
        .andExpect(jsonPath("$.eligible").value(false));
  }

  @Test
  void disabledMemberIsNeverEligible() throws Exception {
    when(members.get(id))
        .thenReturn(new MemberView(id, "alice", "Alice", "alice@example.com", "123", false));
    mvc.perform(get("/api/subscriptions/eligibility/" + id + "?date=2026-10-15").with(jwt()))
        .andExpect(jsonPath("$.reason").value("MEMBER_DISABLED"));
  }

  @Test
  void responseSnapshotKeepsOriginalIdDatesAndPaymentOnReplay() {
    var subscription =
        new Subscription(
            id, "MONTHLY", LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31), 4900);
    var original = subscription.view();
    var restored = mapper.readValue(mapper.writeValueAsString(original), Subscription.View.class);
    assertThat(restored).isEqualTo(original);
    subscription.status = "CANCELLED";
    assertThat(restored.status()).isEqualTo("ACTIVE");
    assertThat(restored.id()).isEqualTo(subscription.id);
  }
}
