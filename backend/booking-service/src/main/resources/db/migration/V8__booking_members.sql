-- One row for each member who books. Locking it makes the count of upcoming bookings and the new
-- booking a single step, also when the same member books two courts at once.
CREATE TABLE booking_members (member_id UUID PRIMARY KEY);
