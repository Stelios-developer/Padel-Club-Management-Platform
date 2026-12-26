package club.padel.common.security;

import java.util.Objects;

/** Who made a change, for the history. It also travels inside events, where no token exists. */
public record Actor(String subject, String name) {
  public static Actor of(Caller caller) {
    var subject = Objects.requireNonNullElse(caller.subject(), "unknown");
    var jwt = caller.jwt();
    String name = jwt == null ? null : jwt.getClaimAsString("name");
    if (name == null || name.isBlank())
      name = jwt == null ? null : jwt.getClaimAsString("preferred_username");
    return new Actor(
        subject,
        name == null || name.isBlank() ? subject : name.substring(0, Math.min(name.length(), 160)));
  }
}
