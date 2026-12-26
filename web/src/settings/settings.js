import { money, escape as e } from "../shared/utils.js";
import { icon, dialogHead } from "../shared/components.js";

export function settingsPage({ state, heading, sectionResource }) {
  return (
    heading(
      "Ρυθμίσεις",
      "Το ωράριο της λέσχης και οι τιμές των συνδρομών. Οι αλλαγές ισχύουν αμέσως.",
    ) +
    `<section class="panel"><div class="section-title"><h2>Ωράριο λειτουργίας</h2></div>${sectionResource("hours", () => `<div class="settings-row"><div><strong>${e(state.hours.opens)} – ${e(state.hours.closes)}</strong><small>Κάθε μέρα, σε όλα τα γήπεδα</small></div><button class="button small outline" data-action="hours-settings">Αλλαγή ωραρίου</button></div>`)}</section>` +
    `<section class="panel section"><div class="section-title"><h2>Τιμές συνδρομών</h2></div>${sectionResource("plans", () => state.plans.map((p) => `<div class="settings-row"><div><strong>${e(p.name)} · ${money(p.priceCents)}</strong><small>${p.months} ${p.months === 1 ? "μήνας" : "μήνες"}</small></div><button class="button small outline" data-action="plan-price" data-id="${e(p.code)}" aria-label="Αλλαγή τιμής · ${e(p.name)}">Αλλαγή τιμής</button></div>`).join(""))}</section>`
  );
}
export function hoursForm(hours) {
  return (
    dialogHead("Ωράριο λειτουργίας", "CLUB SETTINGS") +
    `<form id="hours-form"><div class="form-row"><label>Ώρα ανοίγματος<input name="opens" type="time" required step="1800" value="${e(hours.opens)}"></label><label>Ώρα κλεισίματος<input name="closes" type="time" required step="1800" value="${e(hours.closes)}"></label></div><p class="fine-print">Ανά μισή ώρα, έως 23:30. Ισχύει για κάθε νέα κράτηση και μεταφορά. Οι κρατήσεις που έχουν ήδη γίνει δεν αλλάζουν.</p><button class="button primary" type="submit">Αποθήκευση ${icon("check")}</button></form>`
  );
}
export function planPriceForm(plan) {
  return (
    dialogHead(e(plan.name), "CLUB SETTINGS") +
    `<form id="plan-price-form"><input name="code" type="hidden" value="${e(plan.code)}"><label>Τιμή συνδρομής (€)<input name="price" type="number" required min="1" max="10000" step="0.01" value="${plan.priceCents / 100}"></label><p class="fine-print">Ισχύει για νέες συνδρομές. Όσες έχουν ήδη πληρωθεί κρατούν το ποσό τους.</p><button class="button primary" type="submit">Αποθήκευση ${icon("check")}</button></form>`
  );
}
export function cancelSubscriptionForm({ id, memberId, bookings }) {
  const count = bookings === 1 ? "1 κράτηση" : `${bookings} κρατήσεις`;
  return (
    dialogHead("Ακύρωση συνδρομής") +
    `<p class="dialog-copy">Η συνδρομή θα πάψει να δίνει δικαίωμα κράτησης και εισόδου. Μαζί ακυρώνονται οι επερχόμενες κρατήσεις του μέλους σε αυτές τις ημερομηνίες και οι παίκτες ειδοποιούνται.${bookings ? ` <strong>Τώρα έχει ${count}.</strong>` : ""}</p><form id="cancel-sub-form"><input name="id" type="hidden" value="${e(id)}"><input name="memberId" type="hidden" value="${e(memberId)}"><label class="check-label"><input name="keepBookings" type="checkbox" value="true"> Να μείνουν οι κρατήσεις, π.χ. για αλλαγή προγράμματος</label><button class="button destructive" type="submit">Επιβεβαίωση ακύρωσης</button></form>`
  );
}
export const bookingsOutside = (count) =>
  count === 1
    ? "1 κράτηση είναι έξω από το νέο ωράριο και παραμένει. Μετέφερε ή ακύρωσέ την από την Υποδοχή."
    : `${count} κρατήσεις είναι έξω από το νέο ωράριο και παραμένουν. Μετέφερε ή ακύρωσέ τες από την Υποδοχή.`;
