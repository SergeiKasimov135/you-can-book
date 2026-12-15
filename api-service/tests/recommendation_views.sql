-- Run with psql -v ON_ERROR_STOP=1 against a migrated test database.
BEGIN;
INSERT INTO users (id, email, hashed_password)
VALUES (-101, 'view-test@example.org', 'unused'), (-102, 'view-other@example.org', 'unused');
INSERT INTO locations (id, name, address) VALUES (-101, 'Test hall', 'Test street');
INSERT INTO categories (id, name) VALUES (-101, 'View test A'), (-102, 'View test B');
INSERT INTO events (id, title, location_id, event_date, status) VALUES
    (-101, 'Past', -101, now() - interval '1 day', 'SCHEDULED'),
    (-102, 'Future', -101, now() + interval '1 day', 'SCHEDULED'),
    (-103, 'No categories', -101, now() + interval '1 day', 'SCHEDULED'),
    (-104, 'Cancelled', -101, now() + interval '1 day', 'CANCELLED');
INSERT INTO event_categories (event_id, category_id) VALUES
    (-101, -101), (-101, -102), (-102, -101);
INSERT INTO bookings (user_id, event_id, status) VALUES
    (-101, -101, 'ATTENDED'), (-101, -102, 'BOOKED'),
    (-102, -101, 'ATTENDED'), (-102, -102, 'CANCELLED');

DO $$
BEGIN
    IF (SELECT count(*) FROM recommendation_candidates WHERE event_id BETWEEN -104 AND -101) <> 2
       OR NOT EXISTS (SELECT FROM recommendation_candidates
                      WHERE event_id = -102 AND category_ids = ARRAY[-101]::bigint[])
       OR NOT EXISTS (SELECT FROM recommendation_candidates
                      WHERE event_id = -103 AND cardinality(category_ids) = 0) THEN
        RAISE EXCEPTION 'Unexpected event candidates';
    END IF;
    IF (SELECT count(*) FROM recommendation_user_stats
        WHERE user_id IN (-101, -102) AND category_id IN (-101, -102) AND visit_count = 1) <> 4 THEN
        RAISE EXCEPTION 'Unexpected visit counts';
    END IF;
END $$;
ROLLBACK;
