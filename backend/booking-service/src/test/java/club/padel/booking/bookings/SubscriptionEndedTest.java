package club.padel.booking.bookings;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import club.padel.booking.courts.CourtRepository;
import club.padel.booking.history.ChangeRepository;
import club.padel.booking.play.PadelService;
import club.padel.booking.schedule.BookingRepository;
import club.padel.booking.schedule.BookingRules;
import club.padel.booking.schedule.PlayerRepository;
import club.padel.booking.waitlist.WaitRepository;
import club.padel.booking.waitlist.WaitlistService;
import club.padel.common.clients.MemberClient;
import club.padel.common.clients.Models.*;
import club.padel.common.clients.SubscriptionClient;
import club.padel.common.events.OutboxRepository;
import club.padel.common.security.Actor;
import club.padel.common.security.Caller;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(properties = {"spring.cloud.config.enabled=false", "spring.config.import="})
@ActiveProfiles("test")
class SubscriptionEndedTest {
  static final UUID COURT = UUID.fromString("11111111-1111-1111-1111-111111111111"),
      OTHER = UUID.fromString("22222222-2222-2222-2222-222222222222");
  static final Instant NOW = Instant.parse("2026-10-01T06:00:00Z"),
      START = Instant.parse("2026-10-02T15:00:00Z");
  static final int DAY = 86400;
  final MemberView
      alice = new MemberView(UUID.randomUUID(), "alice", "Alice", "a@example.com", "123", true),
      bob = new MemberView(UUID.randomUUID(), "bob", "Bob", "b@example.com", "123", true),
      carol = new MemberView(UUID.randomUUID(), "carol", "Carol", "c@example.com", "123", true);
  @Autowired SubscriptionListener listener;
  @Autowired BookingService service;
  @Autowired PadelService games;
  @Autowired WaitlistService waiting;
  @Autowired BookingRepository bookings;
  @Autowired CourtRepository courts;
  @Autowired PlayerRepository players;
  @Autowired ChangeRepository changes;
  @Autowired WaitRepository waits;
  @Autowired OutboxRepository outbox;
  @Autowired JsonMapper mapper;
  @MockitoBean MemberClient members;
  @MockitoBean SubscriptionClient subscriptions;
  @MockitoBean Caller caller;
  @MockitoBean Clock clock;
  @MockitoBean JwtDecoder jwtDecoder;

  @BeforeEach
  void setup() {
    waits.deleteAll();
    bookings.deleteAll();
    outbox.deleteAll();
    for (var court : courts.findAll()) {
      court.enabled = true;
      courts.save(court);
    }
    when(clock.instant()).thenReturn(NOW);
    when(clock.getZone()).thenReturn(BookingRules.ZONE);
    for (var member : List.of(alice, bob, carol)) {
      when(members.get(member.id())).thenReturn(member);
      when(members.player(member.id()))
          .thenReturn(new PlayerView(member.id(), member.fullName(), true));
    }
    when(subscriptions.eligibility(any(), any()))
        .thenReturn(new Eligibility(true, "ACTIVE", LocalDate.of(2026, 12, 31)));
  }

  BookingView book(MemberView owner, UUID court, Instant start) {
    when(members.me()).thenReturn(owner);
    return service.create(court, null, start, 90, 4);
  }

  static DateRange period(String from, String to) {
    return new DateRange(LocalDate.parse(from), LocalDate.parse(to));
  }

  /** Delivers the event as RabbitMQ does: bytes, on a thread where nobody is signed in. */
  void cancelled(MemberView member, DateRange... uncovered) {
    var event =
        new ClubEvent(
            UUID.randomUUID(),
            "subscription.cancelled",
            member.id(),
            member.email(),
            "Subscription cancelled",
            "Reception has cancelled your subscription.",
            NOW,
            uncovered.length == 0
                ? null
                : new EndedSubscription(List.of(uncovered), new Actor("staff-1", "Reception")));
    clearInvocations(members, subscriptions, caller);
    listener.receive(new Message(mapper.writeValueAsBytes(event), new MessageProperties()));
    verifyNoInteractions(members, subscriptions, caller);
  }

  String status(BookingView booking) {
    return bookings.findById(booking.id()).orElseThrow().status;
  }

  List<ClubEvent> sent(String type) {
    return outbox.findAll().stream()
        .map(e -> mapper.readValue(e.payload, ClubEvent.class))
        .filter(e -> e.type().equals(type))
        .toList();
  }

  @Test
  void onlyTheMembersUpcomingBookingsInsideThePeriodAreCancelled() {
    var first = book(alice, COURT, START);
    var last = book(alice, COURT, START.plusSeconds(28 * DAY));
    var after = book(alice, COURT, START.plusSeconds(7 * DAY));
    var someoneElse = book(bob, OTHER, START);
    outbox.deleteAll();
    cancelled(alice, period("2026-10-01", "2026-10-08"), period("2026-10-30", "2026-10-30"));
    assertThat(status(first)).isEqualTo("CANCELLED");
    assertThat(status(last)).isEqualTo("CANCELLED");
    assertThat(status(after)).isEqualTo("CONFIRMED");
    assertThat(status(someoneElse)).isEqualTo("CONFIRMED");
    // One email for each game, to the address in the event.
    assertThat(sent("booking.cancelled"))
        .hasSize(2)
        .allMatch(e -> e.memberId().equals(alice.id()) && e.email().equals("a@example.com"));
    var change =
        changes.findAll().stream()
            .filter(c -> c.bookingId.equals(first.id()) && c.action.equals("BOOKING_CANCELLED"))
            .toList();
    assertThat(change)
        .singleElement()
        .satisfies(c -> assertThat(c.actorName).isEqualTo("Reception"));
    assertThat(change.getFirst().reason).isEqualTo("Ακύρωση συνδρομής");
  }

  @Test
  void invitedPlayersAndTheWaitlistHearAboutIt() {
    var game = book(alice, COURT, START);
    games.invite(game.id(), bob.id());
    when(members.me()).thenReturn(carol);
    waiting.join(COURT, START, 90);
    outbox.deleteAll();
    cancelled(alice, period("2026-10-01", "2026-10-31"));
    assertThat(sent("game.cancelled"))
        .singleElement()
        .satisfies(e -> assertThat(e.memberId()).isEqualTo(bob.id()));
    assertThat(sent("slot.available"))
        .singleElement()
        .satisfies(e -> assertThat(e.memberId()).isEqualTo(carol.id()));
    assertThat(players.findByBookingIdOrderByPlayerName(game.id()))
        .allMatch(p -> p.status.equals("CANCELLED"));
  }

  @Test
  void aPlaceInAnotherPlayersGameIsFreedAndTheGameStays() {
    var game = book(alice, COURT, START);
    var invitation = games.invite(game.id(), bob.id());
    when(members.me()).thenReturn(bob);
    games.respond(invitation, "ACCEPTED");
    outbox.deleteAll();
    cancelled(bob, period("2026-10-01", "2026-10-31"));
    assertThat(status(game)).isEqualTo("CONFIRMED");
    assertThat(players.findById(invitation).orElseThrow().status).isEqualTo("DECLINED");
    assertThat(sent("game.player_removed"))
        .extracting(ClubEvent::memberId)
        .containsExactlyInAnyOrder(alice.id(), bob.id());
  }

  @Test
  void keptBookingsAndStartedGamesAreNotTouched() {
    var game = book(alice, COURT, START);
    cancelled(alice);
    assertThat(status(game)).isEqualTo("CONFIRMED");
    when(clock.instant()).thenReturn(START.plusSeconds(60));
    cancelled(alice, period("2026-10-01", "2026-10-31"));
    assertThat(status(game)).isEqualTo("CONFIRMED");
  }

  @Test
  void aLateOrRepeatedEventLeavesGamesOfANewerSubscription() {
    var old = book(alice, COURT, START);
    // The message waited for an hour. Meanwhile a new subscription allowed another game.
    when(clock.instant()).thenReturn(NOW.plusSeconds(3600));
    var newer = book(alice, COURT, START.plusSeconds(DAY));
    outbox.deleteAll();
    cancelled(alice, period("2026-10-01", "2026-10-31"));
    cancelled(alice, period("2026-10-01", "2026-10-31"));
    assertThat(status(old)).isEqualTo("CANCELLED");
    assertThat(status(newer)).isEqualTo("CONFIRMED");
    assertThat(sent("booking.cancelled")).hasSize(1);
  }
}
