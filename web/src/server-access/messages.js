import { niceDate } from "../shared/utils.js";
export const upcomingLimit = (maximum) =>
  `Μπορείς να έχεις έως ${maximum} επερχόμενες κρατήσεις. Παίξε ή ακύρωσε μία για να κλείσεις νέα.`;
export const upcomingOnCourt = (count) =>
  Number(count) === 1
    ? "Το γήπεδο έχει 1 επερχόμενη κράτηση. Αν κλείσει, η κράτηση ακυρώνεται και οι παίκτες ειδοποιούνται."
    : `Το γήπεδο έχει ${count} επερχόμενες κρατήσεις. Αν κλείσει, οι κρατήσεις ακυρώνονται και οι παίκτες ειδοποιούνται.`;
export const existingSubscription = (from, to) =>
  `Το μέλος έχει ήδη συνδρομή ${niceDate(from, true)} – ${niceDate(to, true)}. Διάλεξε άλλες ημερομηνίες.`;
const known = [
  [
    /^An active subscription is required on the booking date\.$/,
    () =>
      "Χρειάζεται ενεργή συνδρομή την ημέρα του παιχνιδιού. Δες τα προγράμματα στις Συνδρομές και ενεργοποίησέ τη στην υποδοχή.",
  ],
  [/^You can have up to (\d+) upcoming bookings\./, upcomingLimit],
  [/^This court has (\d+) upcoming bookings\./, upcomingOnCourt],
  [
    /^This member already has a subscription from (\d{4}-\d{2}-\d{2}) to (\d{4}-\d{2}-\d{2})\./,
    existingSubscription,
  ],
  [
    /^The price of this plan has changed\./,
    () => "Η τιμή του προγράμματος άλλαξε. Έλεγξέ την και δοκίμασε ξανά.",
  ],
  [
    /^This member already has a subscription for these dates\.$/,
    () => "Το μέλος έχει ήδη συνδρομή για αυτές τις ημερομηνίες.",
  ],
];
/** Greek text for the conflicts a member or the reception can resolve; other details stay as sent. */
export function conflictMessage(detail = "") {
  for (const [pattern, message] of known) {
    const match = detail.match(pattern);
    if (match) return message(...match.slice(1));
  }
  return detail;
}
