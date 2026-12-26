package club.padel.booking.schedule;

import club.padel.common.errors.ApiException;
import java.time.*;
import org.springframework.stereotype.Component;

@Component
public class BookingRules {
  public static final ZoneId ZONE = ZoneId.of("Europe/Athens");
  private final Clock clock;
  private final ClubHoursRepository hours;

  public BookingRules(Clock clock, ClubHoursRepository hours) {
    this.clock = clock;
    this.hours = hours;
  }

  public Instant end(Instant start, int minutes) {
    return end(start, minutes, hours.current());
  }

  /** For callers that check many starting times against hours they have already read. */
  public Instant end(Instant start, int minutes, ClubHours open) {
    if (start == null) throw ApiException.bad("Choose a start time.");
    if (minutes != 60 && minutes != 90 && minutes != 120)
      throw ApiException.bad("Choose 60, 90 or 120 minutes.");
    if (!start.isAfter(clock.instant()))
      throw ApiException.bad("A booking must start in the future.");
    if (start.isAfter(clock.instant().plus(Duration.ofDays(30))))
      throw ApiException.bad("Bookings open 30 days in advance.");
    var local = start.atZone(ZONE);
    var end = start.plusSeconds(minutes * 60L);
    if (local.getSecond() != 0 || local.getNano() != 0 || local.getMinute() % 30 != 0)
      throw ApiException.bad("Bookings start on the hour or half hour.");
    if (!open.contain(start, end))
      throw ApiException.bad(
          "Club opening hours are " + open.opens() + "–" + open.closes() + " Europe/Athens.");
    return end;
  }
}
