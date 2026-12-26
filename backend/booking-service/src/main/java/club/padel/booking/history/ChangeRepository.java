package club.padel.booking.history;

import java.time.Instant;
import java.util.*;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChangeRepository extends JpaRepository<BookingChange, UUID> {
  List<BookingChange> findByBookingIdOrderByChangedAtDescIdDesc(UUID bookingId, Pageable page);

  boolean existsByBookingIdAndActionInAndChangedAtAfter(
      UUID bookingId, Collection<String> actions, Instant time);
}
