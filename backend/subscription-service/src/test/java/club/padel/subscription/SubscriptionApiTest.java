package club.padel.subscription;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import club.padel.common.clients.MemberClient;
import club.padel.common.clients.Models.*;
import club.padel.common.events.OutboxRepository;
import club.padel.common.idempotency.Idempotency;
import club.padel.common.security.Actor;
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
  @Autowired PlanRepository plans;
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

  ClubEvent cancel(UUID subscription, String query) throws Exception {
    outbox.deleteAll();
    mvc.perform(
            delete("/api/subscriptions/" + subscription + query)
                .with(
                    jwt()
                        .jwt(j -> j.subject("staff-1").claim("name", "Maria Desk"))
                        .authorities(new SimpleGrantedAuthority("ROLE_STAFF"))))
        .andExpect(status().isOk());
    assertThat(outbox.count()).isEqualTo(1);
    return mapper.readValue(outbox.findAll().getFirst().payload, ClubEvent.class);
  }

  UUID stored(String from, String to) {
    return repository.save(
            new Subscription(id, "MONTHLY", LocalDate.parse(from), LocalDate.parse(to), 4900))
        .id;
  }

  @Test
  void cancellingTellsTheBookingServiceWhichDatesLostTheirCoverAndWhoCancelled() throws Exception {
    var event = cancel(stored("2026-10-01", "2026-10-31"), "");
    assertThat(event.type()).isEqualTo("subscription.cancelled");
    assertThat(event.ended().actor()).isEqualTo(new Actor("staff-1", "Maria Desk"));
    assertThat(event.ended().uncovered())
        .containsExactly(new DateRange(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31)));
    // To change the plan, reception keeps the bookings.
    assertThat(cancel(stored("2026-10-01", "2026-10-31"), "?keepBookings=true").ended()).isNull();
  }

  @Test
  void datesThatAnotherSubscriptionCoversStayCovered() throws Exception {
    // Possible only for subscriptions from before the overlap rule.
    stored("2026-09-20", "2026-10-05");
    stored("2026-10-10", "2026-10-12");
    var event = cancel(stored("2026-10-01", "2026-10-31"), "");
    assertThat(event.ended().uncovered())
        .containsExactly(
            new DateRange(LocalDate.of(2026, 10, 6), LocalDate.of(2026, 10, 9)),
            new DateRange(LocalDate.of(2026, 10, 13), LocalDate.of(2026, 10, 31)));
    stored("2026-10-01", "2026-12-31");
    assertThat(cancel(stored("2026-10-06", "2026-10-09"), "").ended().uncovered()).isEmpty();
  }

  org.springframework.test.web.servlet.ResultActions price(String role, String plan, String cents)
      throws Exception {
    return mvc.perform(
        patch("/api/subscriptions/plans/" + plan)
            .with(jwt().authorities(new SimpleGrantedAuthority(role)))
            .contentType("application/json")
            .content("{\"priceCents\":" + cents + "}"));
  }

  @Test
  void aNewPriceAppliesToNewSubscriptionsOnly() throws Exception {
    assertThat(activate(id, "MONTHLY", "2026-10-01")).isEqualTo(200);
    price("ROLE_MEMBER", "MONTHLY", "5500").andExpect(status().isForbidden());
    price("ROLE_STAFF", "WEEKLY", "5500").andExpect(status().isNotFound());
    for (var wrong : List.of("0", "-1", "1000001", "null"))
      price("ROLE_STAFF", "MONTHLY", wrong).andExpect(status().isBadRequest());
    try {
      price("ROLE_STAFF", "MONTHLY", "5500")
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.priceCents").value(5500));
      mvc.perform(get("/api/subscriptions/plans").with(jwt()))
          .andExpect(jsonPath("$.length()").value(3))
          .andExpect(jsonPath("$[2].code").value("ANNUAL"))
          .andExpect(jsonPath("$[0].priceCents").value(5500))
          .andExpect(jsonPath("$[0].name").value("Club Monthly"));
      // Reception still looks at the old price: nothing is recorded.
      mvc.perform(
              post("/api/subscriptions")
                  .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_STAFF")))
                  .header("Idempotency-Key", UUID.randomUUID().toString())
                  .contentType("application/json")
                  .content(
                      "{\"memberId\":\""
                          + id
                          + "\",\"plan\":\"MONTHLY\",\"startsOn\":\"2026-11-01\",\"priceCents\":4900}"))
          .andExpect(status().isConflict());
      assertThat(activate(id, "MONTHLY", "2026-11-01")).isEqualTo(200);
      assertThat(repository.findByMemberIdOrderByEndsOnDesc(id))
          .extracting(s -> s.paidCents)
          .containsExactly(5500, 4900);
    } finally {
      price("ROLE_STAFF", "MONTHLY", "4900");
    }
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
