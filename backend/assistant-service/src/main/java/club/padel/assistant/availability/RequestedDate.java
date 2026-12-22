package club.padel.assistant.availability;

import club.padel.assistant.knowledge.PolicyScope;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The model cannot invent a missing date or override the caller's calendar date. */
public final class RequestedDate {
  private static final Map<String, DayOfWeek> WEEKDAYS =
      Map.ofEntries(
          Map.entry("monday", DayOfWeek.MONDAY), Map.entry("δευτερα", DayOfWeek.MONDAY),
          Map.entry("tuesday", DayOfWeek.TUESDAY), Map.entry("τριτη", DayOfWeek.TUESDAY),
          Map.entry("wednesday", DayOfWeek.WEDNESDAY), Map.entry("τεταρτη", DayOfWeek.WEDNESDAY),
          Map.entry("thursday", DayOfWeek.THURSDAY), Map.entry("πεμπτη", DayOfWeek.THURSDAY),
          Map.entry("friday", DayOfWeek.FRIDAY), Map.entry("παρασκευη", DayOfWeek.FRIDAY),
          Map.entry("saturday", DayOfWeek.SATURDAY), Map.entry("σαββατο", DayOfWeek.SATURDAY),
          Map.entry("sunday", DayOfWeek.SUNDAY), Map.entry("κυριακη", DayOfWeek.SUNDAY));
  private static final List<Pattern> MONTHS =
      List.of(
          Pattern.compile("jan(?:uary)?|ιαν(?:ουαρι\\p{L}*)?|γεναρη\\p{L}*"),
          Pattern.compile("feb(?:ruary)?|φεβ(?:ρουαρι\\p{L}*)?|φλεβαρη\\p{L}*"),
          Pattern.compile("mar(?:ch)?|μαρ(?:τ\\p{L}*)?"),
          Pattern.compile("apr(?:il)?|απρ(?:ιλ\\p{L}*)?"),
          Pattern.compile("may|μαι(?:ου|ο|ος)|μαη"),
          Pattern.compile("june?|ιουν\\p{L}*"),
          Pattern.compile("july?|ιουλ\\p{L}*"),
          Pattern.compile("aug(?:ust)?|αυγ(?:ουστ\\p{L}*)?"),
          Pattern.compile("sept?(?:ember)?|σεπτ?(?:εμβρ\\p{L}*)?"),
          Pattern.compile("oct(?:ober)?|οκτ(?:ωβρ\\p{L}*)?"),
          Pattern.compile("nov(?:ember)?|νοε(?:μβρ\\p{L}*)?"),
          Pattern.compile("dec(?:ember)?|δεκ(?:εμβρ\\p{L}*)?"));
  private static final String WEEKDAY = "(?:" + String.join("|", WEEKDAYS.keySet()) + ")";
  private static final String MONTH =
      "(?:" + String.join("|", MONTHS.stream().map(Pattern::pattern).toList()) + ")(?!\\p{L})";
  private static final String DAY = "\\d{1,2}(?:st|nd|rd|th|η)?(?![\\p{L}\\d:])";
  private static final String QUANTITY =
      "\\s*(?:hours?|hrs?|ωρ|min|λεπτ|player|people|person|παικτ|παιχτ|ατομ)";
  // A leading weekday describes the calendar date; it is not a second request.
  private static final Pattern WRITTEN =
      Pattern.compile(
          "(?:(?<!\\p{L})(?<weekday>"
              + WEEKDAY
              + "),?\\s+)?(?:(?<!\\p{L})(?:on|at|the|στις)\\s+)*(?:(?<!\\d)(?<iso>\\d{4}-\\d{2}-\\d{2})(?!\\d)"
              + "|(?<![\\d:./-])(?<day>"
              + DAY
              + ")\\s+(?:of\\s+|του\\s+)?(?<month>"
              + MONTH
              + ")(?:,?\\s+(?<year>\\d{4})(?!\\d))?|(?<!\\p{L})(?<month2>"
              + MONTH
              + ")\\s+(?:the\\s+)?(?<day2>"
              + DAY
              + ")(?:,?\\s+(?<year2>\\d{4})(?!\\d))?)");
  private static final Pattern DAY_CHOICE =
      Pattern.compile(
          "(?<![\\d:./])"
              + DAY
              + "\\s*(?:,|-|–|or|and|to|η|και|με)\\s*"
              + DAY
              + "\\s+(?:of\\s+|του\\s+)?"
              + MONTH
              + "|(?<!\\p{L})"
              + MONTH
              + "\\s+"
              + DAY
              + "\\s*(?:-|–|or|and|to|η|και|με)\\s*"
              + DAY
              + "(?!"
              + QUANTITY
              + ")");
  // "may" and "march" are also ordinary words when no day number follows them.
  private static final Pattern INCOMPLETE_MONTH =
      Pattern.compile("(?<!\\p{L})(?!(?:may|mar|march)(?!\\p{L}))" + MONTH);
  private static final Pattern NUMERIC =
      Pattern.compile(
          "(?<![\\d/.-])(?<first>\\d{1,2})(?:/(?<second>\\d{1,2})(?:/(?<year>\\d{4}|\\d{2}))?"
              + "|(?<separator>[.-])(?<second2>\\d{1,2})\\k<separator>(?<year2>\\d{4}|\\d{2})"
              + "|(?<=(?<!\\p{L})"
              + WEEKDAY
              + ",?\\s\\d{1,2})[.-](?<second3>0?[1-9]|1[0-2])(?!"
              + QUANTITY
              + "))(?![\\d/:])");
  private static final Pattern THIS_WEEK =
      Pattern.compile(
          "(?<!\\p{L})(?:this week|αυτη(?:ν)? την εβδομαδα|αυτης της εβδομαδας)(?!\\p{L})");
  private static final Pattern OTHER_WEEK =
      Pattern.compile(
          "(?<!\\p{L})(?:weeks?|fortnight|εβδομαδ\\p{L}*|μεθεπομεν\\p{L}*|after next"
              + "|(?:last|previous|following|other|αλλη|προηγουμενη|περασμενη)\\s+(?:την\\s+)?"
              + WEEKDAY
              + "|"
              + WEEKDAY
              + "\\s+(?:the\\s+)?"
              + DAY
              + "(?!\\s*(?:am|pm|π\\.?\\s*μ|μ\\.?\\s*μ|το\\s|[.,/-]\\d)|"
              + QUANTITY
              + "))(?!\\p{L})");

  public static Optional<LocalDate> resolve(String question, Clock clock) {
    String text = PolicyScope.normalize(question);
    if (recurring(text) || DAY_CHOICE.matcher(text).find()) return Optional.empty();
    var dates = new HashSet<LocalDate>();
    LocalDate today = LocalDate.now(clock.withZone(AvailabilityService.ZONE));
    var written = WRITTEN.matcher(text);
    while (written.find()) {
      LocalDate date = written(written, today);
      String weekday = written.group("weekday");
      if (weekday != null && WEEKDAYS.get(weekday) != date.getDayOfWeek()) return Optional.empty();
      dates.add(date);
    }
    text = withoutWritten(text);
    if (INCOMPLETE_MONTH.matcher(text).find()
        || OTHER_WEEK.matcher(THIS_WEEK.matcher(text).replaceAll(" ")).find())
      return Optional.empty();
    if (word(text, "μεθαυριο") || text.contains("day after tomorrow")) dates.add(today.plusDays(2));
    // Remove the English compound only for the tomorrow check; other occurrences remain conflicting
    // dates.
    if (word(text, "αυριο") || word(text.replace("day after tomorrow", ""), "tomorrow"))
      dates.add(today.plusDays(1));
    if (word(text, "σημερα") || word(text, "today")) dates.add(today);
    for (var day : WEEKDAYS.entrySet()) {
      var match =
          Pattern.compile(
                  "(?<!\\p{L})(?:(next|επομενη|ερχομενη)\\s+)?" + day.getKey() + "(?!\\p{L})")
              .matcher(text);
      while (match.find())
        dates.add(
            today.with(
                match.group(1) == null
                    ? TemporalAdjusters.nextOrSame(day.getValue())
                    : TemporalAdjusters.next(day.getValue())));
    }
    if (dates.size() != 1) return Optional.empty();
    LocalDate date = dates.iterator().next();
    return numericDatesAgree(text, date) ? Optional.of(date) : Optional.empty();
  }

  /** Remove complete calendar dates so their numbers cannot be read as a clock. */
  static String withoutWritten(String text) {
    return WRITTEN.matcher(text).replaceAll(" , ");
  }

  private static LocalDate written(Matcher match, LocalDate today) {
    if (match.group("iso") != null) return LocalDate.parse(match.group("iso"));
    boolean dayFirst = match.group("day") != null;
    String name = match.group(dayFirst ? "month" : "month2");
    String year = match.group(dayFirst ? "year" : "year2");
    int day = Integer.parseInt(match.group(dayFirst ? "day" : "day2").replaceAll("\\D", ""));
    int month = 1;
    while (!MONTHS.get(month - 1).matcher(name).matches()) month++;
    if (year != null) return LocalDate.of(Integer.parseInt(year), month, day);
    LocalDate date = LocalDate.of(today.getYear(), month, day);
    return date.isBefore(today) ? LocalDate.of(today.getYear() + 1, month, day) : date;
  }

  /** The order of day and month is ambiguous, so 4/5 can only confirm another expression. */
  private static boolean numericDatesAgree(String text, LocalDate date) {
    var match = NUMERIC.matcher(text);
    while (match.find()) {
      int first = Integer.parseInt(match.group("first"));
      int second = Integer.parseInt(firstPresent(match, "second", "second2", "second3"));
      String year = firstPresent(match, "year", "year2");
      int day = date.getDayOfMonth();
      int month = date.getMonthValue();
      if (!(first == day && second == month || first == month && second == day)
          || year != null && Integer.parseInt(year) % 100 != date.getYear() % 100) return false;
    }
    return true;
  }

  private static String firstPresent(Matcher match, String... groups) {
    return Arrays.stream(groups)
        .map(match::group)
        .filter(Objects::nonNull)
        .findFirst()
        .orElse(null);
  }

  public static boolean recurring(String question) {
    String text = PolicyScope.normalize(question);
    return Pattern.compile(
            "(?<!\\p{L})(?:weekly|recurring|επαναλαμβανομ\\p{L}*|εβδομαδιαι\\p{L}*|(?:every|each|καθε)\\s+(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday|day|week|month|δευτερα|τριτη|τεταρτη|πεμπτη|παρασκευη|σαββατο|κυριακη|ημερα|εβδομαδα|μηνα))(?!\\p{L})")
        .matcher(text)
        .find();
  }

  private static boolean word(String text, String word) {
    return Pattern.compile("(?<![\\p{L}])" + Pattern.quote(word) + "(?![\\p{L}])")
        .matcher(text)
        .find();
  }
}
