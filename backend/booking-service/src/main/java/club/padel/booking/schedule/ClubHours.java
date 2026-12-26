package club.padel.booking.schedule;

import jakarta.persistence.*;
import java.time.*;

/** The club's opening hours, the same for every day. */
@Entity
@Table(name = "club_hours")
public class ClubHours {
  public static final int ID = 1;

  @Id public int id;

  @Column(nullable = false)
  public int opensMinute;

  @Column(nullable = false)
  public int closesMinute;

  protected ClubHours() {}

  public boolean contain(Instant start, Instant end) {
    var from = start.atZone(BookingRules.ZONE);
    var to = end.atZone(BookingRules.ZONE);
    return from.toLocalDate().equals(to.toLocalDate())
        && !from.toLocalTime().isBefore(opens())
        && !to.toLocalTime().isAfter(closes());
  }

  /** Written as HH:mm, for example 08:00. */
  public LocalTime opens() {
    return LocalTime.of(opensMinute / 60, opensMinute % 60);
  }

  public LocalTime closes() {
    return LocalTime.of(closesMinute / 60, closesMinute % 60);
  }
}
