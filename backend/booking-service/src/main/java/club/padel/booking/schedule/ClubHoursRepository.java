package club.padel.booking.schedule;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ClubHoursRepository extends JpaRepository<ClubHours, Integer> {
  default ClubHours current() {
    return findById(ClubHours.ID).orElseThrow();
  }
}
