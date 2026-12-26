package club.padel.booking.availability;

import club.padel.booking.schedule.BookingRepository;
import club.padel.booking.schedule.ClubHours;
import club.padel.booking.schedule.ClubHoursRepository;
import club.padel.common.errors.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/courts/hours")
public class HoursController {
  private final ClubHoursRepository hours;
  private final BookingRepository bookings;
  private final Clock clock;

  public HoursController(ClubHoursRepository hours, BookingRepository bookings, Clock clock) {
    this.hours = hours;
    this.bookings = bookings;
    this.clock = clock;
  }

  public record View(String opens, String closes) {
    static View of(ClubHours hours) {
      return new View(hours.opens().toString(), hours.closes().toString());
    }
  }

  public record Change(@NotNull LocalTime opens, @NotNull LocalTime closes) {}

  /** bookingsOutside counts upcoming bookings the new hours leave out. They stay as they are. */
  public record Changed(String opens, String closes, long bookingsOutside) {}

  @GetMapping
  public View get() {
    return View.of(hours.current());
  }

  @PutMapping
  @PreAuthorize("hasAnyRole('ADMIN','STAFF')")
  @Transactional
  public Changed change(@Valid @RequestBody Change request) {
    int opens = minute(request.opens()), closes = minute(request.closes());
    if (closes - opens < 60)
      throw ApiException.bad("The club must close at least one hour after it opens.");
    var row = hours.current();
    row.opensMinute = opens;
    row.closesMinute = closes;
    var now = clock.instant();
    // Bookings open 30 days ahead; one more day covers the change to and from summer time.
    long outside =
        bookings.range(now, now.plus(Duration.ofDays(31))).stream()
            .filter(b -> b.status.equals("CONFIRMED") && b.startsAt.isAfter(now))
            .filter(b -> !row.contain(b.startsAt, b.endsAt))
            .count();
    return new Changed(row.opens().toString(), row.closes().toString(), outside);
  }

  private static int minute(LocalTime time) {
    if (time.getMinute() % 30 != 0 || time.getSecond() != 0 || time.getNano() != 0)
      throw ApiException.bad("Opening hours start and end on the hour or half hour.");
    return time.getHour() * 60 + time.getMinute();
  }
}
