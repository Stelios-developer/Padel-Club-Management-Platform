package club.padel.booking.bookings;

import club.padel.booking.schedule.BookingRepository;
import club.padel.common.errors.ApiException;
import java.time.Clock;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.*;

/** Limits how many upcoming bookings a member may hold, so that courts stay open to everyone. */
@Component
public class UpcomingLimit {
  private final JdbcTemplate jdbc;
  private final BookingRepository bookings;
  private final Clock clock;
  private final int maximum;

  public UpcomingLimit(
      JdbcTemplate jdbc,
      BookingRepository bookings,
      Clock clock,
      @Value("${padel.bookings.max-upcoming:8}") int maximum) {
    if (maximum < 1) throw new IllegalArgumentException("padel.bookings.max-upcoming must be 1+.");
    this.jdbc = jdbc;
    this.bookings = bookings;
    this.clock = clock;
    this.maximum = maximum;
  }

  /** Holds the member's lock until commit. Call it before locking a court. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void check(UUID memberId) {
    jdbc.update(
        "INSERT INTO booking_members (member_id) VALUES (?) ON CONFLICT DO NOTHING", memberId);
    jdbc.queryForObject(
        "SELECT member_id FROM booking_members WHERE member_id=? FOR UPDATE", UUID.class, memberId);
    if (bookings.countByMemberIdAndStatusAndStartsAtAfter(memberId, "CONFIRMED", clock.instant())
        >= maximum)
      throw ApiException.conflict(
          "You can have up to "
              + maximum
              + " upcoming bookings. Play or cancel one before booking again.");
  }
}
