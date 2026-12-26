const { test, before } = require("node:test");
const assert = require("node:assert/strict");
let utils, demo;
before(async () => {
  const storage = new Map();
  global.localStorage = {
    getItem: (k) => storage.get(k) || null,
    setItem: (k, v) => storage.set(k, v),
  };
  utils = await import("../../src/shared/utils.js");
  demo = await import("../../src/demo/demo.js");
});
test("Athens summer and winter slots keep the requested local hour", () => {
  assert.equal(
    utils.athensInstant("2026-10-01", "18:00"),
    "2026-10-01T15:00:00.000Z",
  );
  assert.equal(
    utils.athensInstant("2026-12-01", "18:00"),
    "2026-12-01T16:00:00.000Z",
  );
  assert.equal(utils.time(utils.athensInstant("2026-10-25", "18:00")), "18:00");
});
test("DST transition days retain the requested calendar date", () => {
  for (const date of ["2026-03-29", "2026-10-25"]) {
    const instant = utils.athensInstant(date, "08:00");
    assert.equal(utils.localDate(instant), date);
    assert.equal(utils.time(instant), "08:00");
  }
});
test("HTML escaping protects user profile rendering", () =>
  assert.equal(
    utils.escape("<script>\"x\" & 'y'</script>"),
    "&lt;script&gt;&quot;x&quot; &amp; &#39;y&#39;&lt;/script&gt;",
  ));
test("demo booking, conflict, cancellation and ownership follow the UI flow", async () => {
  demo.resetDemo();
  demo.demoRole(false);
  const courts = await demo.demoRequest("/api/courts"),
    date = utils.addDays(utils.today(), 1),
    start = utils.athensInstant(date, "20:00");
  const body = {
    courtId: courts[0].id,
    startsAt: start,
    durationMinutes: 90,
    players: 4,
  };
  const booking = await demo.demoRequest("/api/bookings", {
    method: "POST",
    body,
  });
  assert.equal(booking.priceCents, 3600);
  await assert.rejects(
    demo.demoRequest("/api/bookings", { method: "POST", body }),
    /ήδη κρατηθεί/,
  );
  let slots = await demo.demoRequest(
    `/api/courts/${courts[0].id}/availability?date=${date}&durationMinutes=90`,
  );
  assert.equal(slots.find((s) => s.startsAt === start).available, false);
  await demo.demoRequest("/api/bookings/" + booking.id, { method: "DELETE" });
  slots = await demo.demoRequest(
    `/api/courts/${courts[0].id}/availability?date=${date}&durationMinutes=90`,
  );
  assert.equal(slots.find((s) => s.startsAt === start).available, true);
  await assert.rejects(
    demo.demoRequest("/api/bookings", {
      method: "POST",
      body: { ...body, memberId: "demo-other" },
    }),
    /άλλο μέλος/,
  );
});
test("staff can grant subscriptions and cancelled subscriptions deny booking", async () => {
  demo.resetDemo();
  demo.demoRole(true);
  const sub = await demo.demoRequest("/api/subscriptions", {
    method: "POST",
    body: { memberId: "demo-other", plan: "MONTHLY", startsOn: utils.today() },
  });
  assert.equal(sub.paidCents, 4900);
  await demo.demoRequest("/api/subscriptions/" + sub.id, { method: "DELETE" });
  const court = (await demo.demoRequest("/api/courts"))[1];
  await assert.rejects(
    demo.demoRequest("/api/bookings", {
      method: "POST",
      body: {
        courtId: court.id,
        memberId: "demo-other",
        startsAt: utils.athensInstant(utils.addDays(utils.today(), 1), "18:00"),
        durationMinutes: 90,
        players: 4,
      },
    }),
    /ενεργή συνδρομή/,
  );
});
test("a member cannot have two subscriptions for the same dates", async () => {
  demo.resetDemo();
  demo.demoRole(true);
  const activate = (startsOn, plan = "MONTHLY") =>
    demo.demoRequest("/api/subscriptions", {
      method: "POST",
      body: { memberId: "demo-other", plan, startsOn },
    });
  const first = await activate("2026-10-01");
  assert.equal(first.endsOn, "2026-10-31");
  for (const startsOn of ["2026-10-01", "2026-09-15", "2026-10-31"])
    await assert.rejects(activate(startsOn), /έχει ήδη συνδρομή/);
  await assert.rejects(activate("2026-09-01", "ANNUAL"), /έχει ήδη συνδρομή/);
  assert.equal((await activate("2026-11-01")).startsOn, "2026-11-01");
  await demo.demoRequest("/api/subscriptions/" + first.id, {
    method: "DELETE",
  });
  assert.equal((await activate("2026-10-01")).status, "ACTIVE");
});
test("a member may hold eight upcoming bookings and reception may go beyond", async () => {
  demo.resetDemo();
  demo.demoRole(false);
  const court = (await demo.demoRequest("/api/courts"))[1];
  const book = (day) =>
    demo.demoRequest("/api/bookings", {
      method: "POST",
      body: {
        courtId: court.id,
        startsAt: utils.athensInstant(
          utils.addDays(utils.today(), day),
          "08:00",
        ),
        durationMinutes: 60,
        players: 4,
      },
    });
  // The demo already starts with one booking.
  const made = [];
  for (let day = 2; day <= 8; day++) made.push(await book(day));
  await assert.rejects(book(9), /έως 8 επερχόμενες/);
  await demo.demoRequest("/api/bookings/" + made[0].id, { method: "DELETE" });
  await book(9);
  await assert.rejects(book(10), /έως 8 επερχόμενες/);
  demo.demoRole(true);
  await book(10);
});
test("closing a court with upcoming bookings asks first, then cancels them", async () => {
  demo.resetDemo();
  demo.demoRole(true);
  const booking = await demo.demoRequest("/api/bookings/demo-booking");
  const close = (extra = {}) =>
    demo.demoRequest("/api/courts/" + booking.courtId, {
      method: "PATCH",
      body: { enabled: false, hourlyPriceCents: 2400, ...extra },
    });
  const court = async () =>
    (await demo.demoRequest("/api/courts")).find(
      (c) => c.id === booking.courtId,
    );
  await assert.rejects(
    close(),
    (error) =>
      error.status === 409 && /1 επερχόμενη κράτηση/.test(error.message),
  );
  assert.equal((await court()).enabled, true);
  const before = (await demo.demoRequest("/api/notifications")).length;
  await close({ cancelBookings: true });
  assert.equal((await court()).enabled, false);
  assert.equal("cancelBookings" in (await court()), false);
  assert.equal(
    (await demo.demoRequest("/api/bookings/demo-booking")).status,
    "CANCELLED",
  );
  assert.equal(
    (await demo.demoRequest("/api/notifications")).length,
    before + 1,
  );
  await close();
});
const ask = (path, method, body) => demo.demoRequest(path, { method, body });
const marias = (booking) => booking.memberId === "demo-other";
async function mariaBooks(day, hour = "18:00") {
  const [, court] = await ask("/api/courts");
  return ask("/api/bookings", "POST", {
    courtId: court.id,
    memberId: "demo-other",
    startsAt: utils.athensInstant(utils.addDays(utils.today(), day), hour),
    durationMinutes: 90,
    players: 4,
  });
}
test("cancelling a subscription cancels its bookings unless reception keeps them", async () => {
  demo.resetDemo();
  demo.demoRole(true);
  const activate = () =>
    ask("/api/subscriptions", "POST", {
      memberId: "demo-other",
      plan: "MONTHLY",
      startsOn: utils.today(),
    });
  const kept = await activate();
  const game = await mariaBooks(3);
  await ask(`/api/subscriptions/${kept.id}?keepBookings=true`, "DELETE");
  assert.equal((await ask("/api/bookings/" + game.id)).status, "CONFIRMED");
  const ended = await activate();
  await ask("/api/subscriptions/" + ended.id, "DELETE");
  assert.equal((await ask("/api/bookings/" + game.id)).status, "CANCELLED");
  const all = await ask("/api/bookings");
  assert.ok(
    all.some((b) => b.memberId === "demo-member" && b.status === "CONFIRMED"),
  );
  assert.ok(
    (await ask("/api/notifications")).some(
      (n) => marias(n) && n.title === "Ακύρωση κράτησης",
    ),
  );
});
test("the opening hours decide slots and bookings, and older bookings stay", async () => {
  demo.resetDemo();
  demo.demoRole(true);
  await ask("/api/subscriptions", "POST", {
    memberId: "demo-other",
    plan: "MONTHLY",
    startsOn: utils.today(),
  });
  const game = await mariaBooks(3, "21:00");
  const change = (opens, closes) =>
    ask("/api/courts/hours", "PUT", { opens, closes });
  for (const [opens, closes] of [
    ["08:15", "23:00"],
    ["22:00", "08:00"],
    ["08:00", "24:00"],
    ["08:00", "08:30"],
  ])
    await assert.rejects(change(opens, closes), /ανά μισάωρο/);
  assert.deepEqual(await change("07:30", "22:00"), {
    opens: "07:30",
    closes: "22:00",
    bookingsOutside: 1,
  });
  assert.equal((await ask("/api/bookings/" + game.id)).status, "CONFIRMED");
  const [court] = await ask("/api/courts"),
    slots = await ask(
      `/api/courts/${court.id}/availability?date=${utils.addDays(utils.today(), 4)}&durationMinutes=60`,
    );
  assert.equal(utils.time(slots[0].startsAt), "07:30");
  assert.equal(utils.time(slots.at(-1).endsAt), "22:00");
  await mariaBooks(4, "07:30");
  await assert.rejects(mariaBooks(5, "21:00"), /07:30–22:00/);
  demo.demoRole(false);
  await assert.rejects(change("08:00", "23:00"), /διαχειριστής/);
});
test("a new plan price applies to new subscriptions only", async () => {
  demo.resetDemo();
  demo.demoRole(true);
  await ask("/api/subscriptions/plans/QUARTERLY", "PATCH", {
    priceCents: 13950,
  });
  const sub = await ask("/api/subscriptions", "POST", {
    memberId: "demo-other",
    plan: "QUARTERLY",
    startsOn: utils.today(),
  });
  assert.equal(sub.paidCents, 13950);
  const [older] = await ask("/api/subscriptions?memberId=demo-member");
  assert.equal(older.paidCents, 12900);
  await assert.rejects(
    ask("/api/subscriptions/plans/QUARTERLY", "PATCH", { priceCents: 0 }),
    /τιμή/,
  );
  demo.resetDemo();
  const [, quarterly] = await ask("/api/subscriptions/plans");
  assert.equal(quarterly.priceCents, 12900);
});
test("disabled members and courts cannot be booked", async () => {
  demo.resetDemo();
  demo.demoRole(true);
  const court = (await demo.demoRequest("/api/courts"))[0],
    body = {
      courtId: court.id,
      startsAt: utils.athensInstant(utils.addDays(utils.today(), 1), "20:00"),
      durationMinutes: 90,
      players: 4,
    };
  await demo.demoRequest("/api/courts/" + court.id, {
    method: "PATCH",
    body: { enabled: false, hourlyPriceCents: 2400, cancelBookings: true },
  });
  await assert.rejects(
    demo.demoRequest("/api/bookings", { method: "POST", body }),
    /διαθέσιμο/,
  );
  demo.resetDemo();
  demo.demoRole(true);
  await demo.demoRequest("/api/members/demo-member/enabled", {
    method: "PATCH",
    body: { enabled: false },
  });
  await assert.rejects(
    demo.demoRequest("/api/bookings", { method: "POST", body }),
    /ενεργή συνδρομή/,
  );
});
