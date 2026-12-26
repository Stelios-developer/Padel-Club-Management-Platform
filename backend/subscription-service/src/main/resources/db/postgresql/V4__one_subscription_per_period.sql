-- PostgreSQL-only: H2 business-rule tests cover the same rule in the application.
-- A trigger instead of an exclusion constraint: overlaps recorded before this version stay as they
-- are until reception cancels them, and must not stop the service from starting.
CREATE FUNCTION reject_overlapping_subscription() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN
 -- One activation at a time for each member; the next one then sees the committed row.
 PERFORM pg_advisory_xact_lock(hashtextextended(NEW.member_id::text,0));
 IF EXISTS (SELECT 1 FROM subscriptions s
  WHERE s.member_id=NEW.member_id AND s.id<>NEW.id AND s.status='ACTIVE'
  AND s.starts_on<=NEW.ends_on AND s.ends_on>=NEW.starts_on) THEN
  RAISE EXCEPTION 'The member already has an active subscription for these dates.'
   USING ERRCODE='23P01',CONSTRAINT='subscriptions_no_active_overlap';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER subscriptions_no_active_overlap
 BEFORE INSERT OR UPDATE OF member_id,starts_on,ends_on,status ON subscriptions
 FOR EACH ROW WHEN (NEW.status='ACTIVE') EXECUTE FUNCTION reject_overlapping_subscription();
