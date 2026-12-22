package club.padel.assistant.availability;

import static org.assertj.core.api.Assertions.*;

import java.time.*;
import org.junit.jupiter.api.Test;

class RequestedDateTest {
  Clock clock = Clock.fixed(Instant.parse("2026-10-02T22:30:00Z"), ZoneOffset.UTC);

  @Test
  void relativeDatesUseAthensCalendarNotUtcDate() {
    assertThat(RequestedDate.resolve("Αύριο στις 18:00", clock))
        .contains(LocalDate.of(2026, 10, 4));
    assertThat(RequestedDate.resolve("Today at 18:00", clock)).contains(LocalDate.of(2026, 10, 3));
    assertThat(RequestedDate.resolve("Μεθαύριο", clock)).contains(LocalDate.of(2026, 10, 5));
  }

  @Test
  void missingOrContradictoryDatesRequireClarification() {
    assertThat(RequestedDate.resolve("Θέλω γήπεδο στις 18:00", clock)).isEmpty();
    assertThat(RequestedDate.resolve("2026-10-04 ή 2026-10-05", clock)).isEmpty();
    assertThat(RequestedDate.resolve("αύριο 2026-10-04", clock))
        .contains(LocalDate.of(2026, 10, 4));
  }

  @Test
  void invalidCalendarDatesAreRejected() {
    assertThatThrownBy(() -> RequestedDate.resolve("2026-02-30", clock))
        .isInstanceOf(DateTimeException.class);
  }

  @Test
  void tomorrowAndDayAfterAreDistinctConflictingRequests() {
    assertThat(RequestedDate.resolve("Αύριο ή μεθαύριο στις 18:00", clock)).isEmpty();
    assertThat(RequestedDate.resolve("Tomorrow or day after tomorrow", clock)).isEmpty();
    assertThat(RequestedDate.resolve("Day   after tomorrow", clock))
        .contains(LocalDate.of(2026, 10, 5));
    assertThat(RequestedDate.resolve("Μεθαύριο 2026-10-05", clock))
        .contains(LocalDate.of(2026, 10, 5));
  }

  @Test
  void weekdaysUseTheUpcomingAthensDateAndNextMeansStrictlyLater() {
    // The Athens date is Saturday, 3 October; UTC is still Friday.
    assertThat(RequestedDate.resolve("This Saturday", clock)).contains(LocalDate.of(2026, 10, 3));
    assertThat(RequestedDate.resolve("Next Saturday", clock)).contains(LocalDate.of(2026, 10, 10));
    assertThat(RequestedDate.resolve("την Παρασκευή", clock)).contains(LocalDate.of(2026, 10, 9));
    assertThat(RequestedDate.resolve("την επόμενη Δευτέρα", clock))
        .contains(LocalDate.of(2026, 10, 5));
    assertThat(RequestedDate.resolve("Monday or Tuesday", clock)).isEmpty();
    assertThat(RequestedDate.resolve("ΑΥΡΙΟ\u00a0στις 18:00", clock))
        .contains(LocalDate.of(2026, 10, 4));
  }

  @Test
  void recurringRequestsCannotSilentlyBecomeOneUpcomingOccurrence() {
    for (String q :
        new String[] {
          "Κάθε Τρίτη στις 18:00",
          "Every Friday starting tomorrow",
          "Weekly on Saturday",
          "Επαναλαμβανόμενη κράτηση αύριο"
        }) assertThat(RequestedDate.resolve(q, clock)).as(q).isEmpty();
    assertThat(RequestedDate.resolve("Tomorrow search each indoor court", clock))
        .contains(LocalDate.of(2026, 10, 4));
  }

  @Test
  void writtenCalendarDatesAreUsedInsteadOfTheNearestWeekday() {
    for (String q :
        new String[] {
          "Τρίτη 20 Οκτωβρίου στις 18:00",
          "Την Τρίτη, 20 Οκτωβρίου 2026",
          "στις 20 Οκτωβρίου",
          "Tuesday October 20",
          "Tuesday, the 20th of October",
          "Oct 20th, 2026 at 6 pm",
          "Τρίτη 2026-10-20"
        }) assertThat(RequestedDate.resolve(q, clock)).as(q).contains(LocalDate.of(2026, 10, 20));
    assertThat(RequestedDate.resolve("Αύριο 4 Οκτωβρίου", clock))
        .contains(LocalDate.of(2026, 10, 4));
    assertThat(RequestedDate.resolve("5 Ιανουαρίου", clock)).contains(LocalDate.of(2027, 1, 5));
    assertThat(RequestedDate.resolve("May I book a court tomorrow?", clock))
        .contains(LocalDate.of(2026, 10, 4));
  }

  @Test
  void contradictoryOrIncompleteWrittenDatesRequireClarification() {
    for (String q :
        new String[] {
          "Δευτέρα 20 Οκτωβρίου",
          "Αύριο 20 Οκτωβρίου",
          "Τρίτη 20 Οκτωβρίου ή Πέμπτη",
          "5 ή 6 Οκτωβρίου",
          "October 5 or 6",
          "October 5-6",
          "Τρίτη τον Οκτώβριο",
          "Τρίτη 20",
          "Tuesday the 20th"
        }) assertThat(RequestedDate.resolve(q, clock)).as(q).isEmpty();
    assertThatThrownBy(() -> RequestedDate.resolve("31 Νοεμβρίου", clock))
        .isInstanceOf(DateTimeException.class);
  }

  @Test
  void numericDatesMayConfirmButNeverContradictTheResolvedDate() {
    for (String q : new String[] {"Τρίτη 20/10", "Tuesday 10/20/2026", "Τρίτη 20.10", "20/10"})
      assertThat(RequestedDate.resolve(q, clock)).as(q).isEmpty();
    for (String q : new String[] {"Αύριο 4/10", "Tomorrow 10/4/2026", "Κυριακή 4.10.2026"})
      assertThat(RequestedDate.resolve(q, clock)).as(q).contains(LocalDate.of(2026, 10, 4));
  }

  @Test
  void weekdaysInAnotherWeekAreNeverMovedToTheNearestOne() {
    for (String q :
        new String[] {
          "Παρασκευή της επόμενης εβδομάδας",
          "Την επόμενη εβδομάδα, Παρασκευή",
          "Παρασκευή σε δύο εβδομάδες",
          "Την άλλη Παρασκευή",
          "Τη μεθεπόμενη Παρασκευή",
          "Την προηγούμενη Παρασκευή",
          "Friday next week",
          "Friday in two weeks",
          "Friday after next",
          "Last Friday"
        }) assertThat(RequestedDate.resolve(q, clock)).as(q).isEmpty();
    for (String q :
        new String[] {
          "Friday this week",
          "Παρασκευή αυτής της εβδομάδας",
          "Παρασκευή 6 μμ",
          "Παρασκευή 18:00",
          "Friday 4 players",
          "Friday 1.5 hours",
          "Υπάρχει άλλη ώρα την Παρασκευή;"
        }) assertThat(RequestedDate.resolve(q, clock)).as(q).contains(LocalDate.of(2026, 10, 9));
  }
}
