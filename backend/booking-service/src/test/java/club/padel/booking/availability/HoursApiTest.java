package club.padel.booking.availability;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import club.padel.booking.bookings.BookingService;
import club.padel.booking.schedule.BookingRepository;
import club.padel.booking.schedule.BookingRules;
import club.padel.common.clients.MemberClient;
import club.padel.common.clients.Models.*;
import club.padel.common.clients.SubscriptionClient;
import club.padel.common.security.Caller;
import java.time.*;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.*;

@SpringBootTest(properties = {"spring.cloud.config.enabled=false", "spring.config.import="})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class HoursApiTest {
  static final UUID COURT = UUID.fromString("11111111-1111-1111-1111-111111111111");
  // 18:00 in Athens.
  static final Instant NOW = Instant.parse("2026-10-01T06:00:00Z"),
      START = Instant.parse("2026-10-02T15:00:00Z");
  final MemberView alice =
      new MemberView(UUID.randomUUID(), "alice", "Alice", "a@example.com", "123", true);
  @Autowired MockMvc mvc;
  @Autowired BookingService service;
  @Autowired BookingRepository bookings;
  @MockitoBean MemberClient members;
  @MockitoBean SubscriptionClient subscriptions;
  @MockitoBean Caller caller;
  @MockitoBean Clock clock;
  @MockitoBean JwtDecoder jwtDecoder;

  @BeforeEach
  void setup() throws Exception {
    bookings.deleteAll();
    when(clock.instant()).thenReturn(NOW);
    when(clock.getZone()).thenReturn(BookingRules.ZONE);
    when(members.me()).thenReturn(alice);
    when(subscriptions.eligibility(any(), any()))
        .thenReturn(new Eligibility(true, "ACTIVE", LocalDate.of(2026, 12, 31)));
  }

  @AfterEach
  void usualHours() throws Exception {
    change("ROLE_ADMIN", "08:00", "23:00").andExpect(status().isOk());
  }

  ResultActions change(String role, String opens, String closes) throws Exception {
    return mvc.perform(
        put("/api/courts/hours")
            .with(jwt().authorities(new SimpleGrantedAuthority(role)))
            .contentType("application/json")
            .content("{\"opens\":\"" + opens + "\",\"closes\":\"" + closes + "\"}"));
  }

  ResultActions slots() throws Exception {
    return mvc.perform(
        get("/api/courts/" + COURT + "/availability?date=2026-10-03&durationMinutes=90")
            .with(jwt()));
  }

  @Test
  void theClubStartsWithItsUsualHoursAndMembersCannotChangeThem() throws Exception {
    change("ROLE_MEMBER", "10:00", "12:00").andExpect(status().isForbidden());
    mvc.perform(get("/api/courts/hours").with(jwt()))
        .andExpect(jsonPath("$.opens").value("08:00"))
        .andExpect(jsonPath("$.closes").value("23:00"));
    slots().andExpect(jsonPath("$.length()").value(28));
  }

  @Test
  void newHoursDecideTheSlotsAndTheBookings() throws Exception {
    change("ROLE_STAFF", "07:30", "21:30")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.bookingsOutside").value(0));
    slots()
        .andExpect(jsonPath("$[0].startsAt").value("2026-10-03T04:30:00Z"))
        .andExpect(jsonPath("$[0].available").value(true))
        .andExpect(jsonPath("$[-1].endsAt").value("2026-10-03T18:30:00Z"));
    service.create(COURT, null, Instant.parse("2026-10-03T04:30:00Z"), 60, 4);
    service.create(COURT, null, Instant.parse("2026-10-03T17:00:00Z"), 90, 4);
    for (var start : new String[] {"2026-10-04T04:00:00Z", "2026-10-04T18:00:00Z"})
      assertThatThrownBy(() -> service.create(COURT, null, Instant.parse(start), 60, 4))
          .hasMessage("Club opening hours are 07:30–21:30 Europe/Athens.");
  }

  @Test
  void existingBookingsOutsideTheNewHoursAreCountedAndKept() throws Exception {
    var evening = service.create(COURT, null, START, 90, 4);
    service.create(COURT, null, START.minusSeconds(4 * 3600), 90, 4);
    change("ROLE_ADMIN", "09:00", "19:00").andExpect(jsonPath("$.bookingsOutside").value(1));
    assertThat(bookings.findById(evening.id()).orElseThrow().status).isEqualTo("CONFIRMED");
  }

  @Test
  void hoursThatMakeNoSenseAreRefused() throws Exception {
    for (var pair :
        new String[][] {{"08:15", "23:00"}, {"08:00", "08:30"}, {"22:00", "08:00"}, {"8", "x"}})
      change("ROLE_ADMIN", pair[0], pair[1]).andExpect(status().isBadRequest());
    mvc.perform(
            put("/api/courts/hours")
                .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
                .contentType("application/json")
                .content("{\"opens\":\"08:00\"}"))
        .andExpect(status().isBadRequest());
    mvc.perform(get("/api/courts/hours").with(jwt()))
        .andExpect(jsonPath("$.opens").value("08:00"));
  }
}
