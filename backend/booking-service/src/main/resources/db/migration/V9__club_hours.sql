-- One row: the opening hours of the club, in minutes from midnight Europe/Athens.
CREATE TABLE club_hours (
 id INTEGER PRIMARY KEY CHECK (id = 1), opens_minute INTEGER NOT NULL, closes_minute INTEGER NOT NULL,
 CONSTRAINT valid_club_hours CHECK (opens_minute >= 0 AND closes_minute < 1440 AND closes_minute - opens_minute >= 60)
);
INSERT INTO club_hours(id,opens_minute,closes_minute) VALUES (1,480,1380);
