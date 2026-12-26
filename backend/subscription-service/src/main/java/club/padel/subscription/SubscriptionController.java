package club.padel.subscription;

import club.padel.common.clients.MemberClient;
import club.padel.common.clients.Models.*;
import club.padel.common.errors.ApiException;
import club.padel.common.events.Events;
import club.padel.common.idempotency.Idempotency;
import club.padel.common.security.Actor;
import club.padel.common.security.Caller;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/subscriptions")
public class SubscriptionController {
  /** priceCents is the price reception was shown; a price that changed since then is refused. */
  public record Activate(
      @NotNull UUID memberId,
      @NotBlank String plan,
      @NotNull LocalDate startsOn,
      Integer priceCents) {}

  public record PlanPrice(@NotNull @Min(100) @Max(1000000) Integer priceCents) {}

  private final SubscriptionRepository repository;
  private final PlanRepository plans;
  private final Caller caller;
  private final MemberClient members;
  private final Events events;
  private final Idempotency idempotency;

  public SubscriptionController(
      SubscriptionRepository repository,
      PlanRepository plans,
      Caller caller,
      MemberClient members,
      Events events,
      Idempotency idempotency) {
    this.repository = repository;
    this.plans = plans;
    this.caller = caller;
    this.members = members;
    this.events = events;
    this.idempotency = idempotency;
  }

  @GetMapping("/plans")
  public List<Plan> plans() {
    return plans.findAllByOrderByMonthsAsc();
  }

  /** Applies to new subscriptions; the paid ones keep their amount. */
  @PatchMapping("/plans/{code}")
  @PreAuthorize("hasAnyRole('ADMIN','STAFF')")
  @Transactional
  public Plan price(@PathVariable String code, @Valid @RequestBody PlanPrice request) {
    var plan =
        plans
            .findById(code)
            .orElseThrow(() -> ApiException.missing("Subscription plan not found."));
    plan.priceCents = request.priceCents();
    return plan;
  }

  @GetMapping
  public List<Subscription> list(@RequestParam(required = false) UUID memberId) {
    var member = memberId == null ? members.me() : members.get(memberId);
    return repository.findByMemberIdOrderByEndsOnDesc(member.id());
  }

  @GetMapping("/eligibility/{memberId}")
  public Eligibility eligible(
      @PathVariable UUID memberId,
      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
    var member = members.get(memberId);
    if (!member.enabled()) return new Eligibility(false, "MEMBER_DISABLED", null);
    var active = repository.eligible(memberId, date);
    return active.isEmpty()
        ? new Eligibility(false, "NO_ACTIVE_SUBSCRIPTION", null)
        : new Eligibility(true, "ACTIVE", active.getFirst().endsOn);
  }

  @PostMapping
  @PreAuthorize("hasAnyRole('ADMIN','STAFF')")
  @Transactional
  public Subscription.View activate(
      @Valid @RequestBody Activate request,
      @RequestHeader(value = "Idempotency-Key", required = false) String key) {
    return idempotency.execute(
        key,
        "subscription.activate",
        request,
        Subscription.View.class,
        () -> activateOnce(request).view());
  }

  private Subscription activateOnce(Activate request) {
    var member = members.get(request.memberId());
    if (!member.enabled())
      throw ApiException.conflict("Enable this member before activating a subscription.");
    var plan =
        plans
            .findById(request.plan())
            .orElseThrow(() -> ApiException.bad("Unknown subscription plan."));
    if (request.priceCents() != null && request.priceCents() != plan.priceCents)
      throw ApiException.conflict("The price of this plan has changed. Check it and try again.");
    var subscription =
        new Subscription(
            member.id(),
            plan.code,
            request.startsOn(),
            request.startsOn().plusMonths(plan.months).minusDays(1),
            plan.priceCents);
    var existing = repository.overlapping(member.id(), subscription.startsOn, subscription.endsOn);
    if (!existing.isEmpty())
      throw ApiException.conflict(
          "This member already has a subscription from "
              + existing.getFirst().startsOn
              + " to "
              + existing.getFirst().endsOn
              + ". Choose dates outside it.");
    // The database repeats the check, so that two receptionists cannot both pass it.
    try {
      repository.saveAndFlush(subscription);
    } catch (DataIntegrityViolationException failure) {
      throw translate(failure);
    }
    events.emit(
        "subscription.activated",
        member,
        "Subscription activated",
        plan.name + " valid through " + subscription.endsOn + ". Payment recorded at reception.");
    return subscription;
  }

  private static RuntimeException translate(DataIntegrityViolationException failure) {
    for (Throwable cause = failure; cause != null; cause = cause.getCause())
      if (cause instanceof SQLException sql && "23P01".equals(sql.getSQLState()))
        return ApiException.conflict("This member already has a subscription for these dates.");
    return failure;
  }

  @DeleteMapping("/{id}")
  @PreAuthorize("hasAnyRole('ADMIN','STAFF')")
  @Transactional
  public void cancel(
      @PathVariable UUID id, @RequestParam(defaultValue = "false") boolean keepBookings) {
    var subscription =
        repository.findById(id).orElseThrow(() -> ApiException.missing("Subscription not found."));
    if (!subscription.status.equals("ACTIVE")) return;
    subscription.status = "CANCELLED";
    events.emit(
        "subscription.cancelled",
        members.get(subscription.memberId),
        "Subscription cancelled",
        "Reception has cancelled your subscription.",
        keepBookings ? null : new EndedSubscription(uncovered(subscription), Actor.of(caller)));
  }

  /** Subscriptions from before the overlap rule may still cover part of the cancelled dates. */
  private List<DateRange> uncovered(Subscription cancelled) {
    var periods = new ArrayList<DateRange>();
    var from = cancelled.startsOn;
    for (var other :
        repository.overlapping(cancelled.memberId, cancelled.startsOn, cancelled.endsOn)) {
      if (other.startsOn.isAfter(from))
        periods.add(new DateRange(from, other.startsOn.minusDays(1)));
      if (!other.endsOn.isBefore(from)) from = other.endsOn.plusDays(1);
    }
    if (!from.isAfter(cancelled.endsOn)) periods.add(new DateRange(from, cancelled.endsOn));
    return periods;
  }
}
