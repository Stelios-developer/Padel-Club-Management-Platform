import { createProfileDialogs } from "../profile/dialog.js";
import { createBookingDialogs } from "../bookings/dialog.js";
import { createMembershipDialogs } from "../memberships/dialog.js";
import { createGameDialogs } from "../games/dialog.js";
import { createReceptionDialogs } from "../reception/dialog.js";

export function createDialogs(context) {
  return {
    ...createProfileDialogs(context),
    ...createBookingDialogs(context),
    ...createMembershipDialogs(context),
    ...createGameDialogs(context),
    ...createReceptionDialogs(context),
  };
}
