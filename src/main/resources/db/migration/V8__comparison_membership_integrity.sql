CREATE FUNCTION ari.require_synthetic_snapshot_membership() RETURNS trigger
    LANGUAGE plpgsql SET search_path = pg_catalog, pg_temp AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM ari.dataset_snapshot AS snapshot
        JOIN ari.review AS review ON review.id = NEW.review_id
        WHERE snapshot.id = NEW.snapshot_id
          AND review.company_id = snapshot.company_id
          AND review.review_type = snapshot.review_type
          AND review.language = snapshot.language
          AND review.source_id = 'synthetic-store'
          AND review.company_id IN ('fictitious-target', 'fictitious-comparator')
          AND review.review_type = 'merchant' AND review.language = 'en'
    ) THEN
        RAISE check_violation USING MESSAGE = 'Snapshot membership must match the synthetic cohort';
    END IF;
    RETURN NEW;
END;
$$;

REVOKE ALL ON FUNCTION ari.require_synthetic_snapshot_membership() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION ari.require_synthetic_snapshot_membership() TO ari_app;

CREATE TRIGGER require_synthetic_snapshot_membership
    BEFORE INSERT OR UPDATE ON ari.snapshot_review
    FOR EACH ROW EXECUTE FUNCTION ari.require_synthetic_snapshot_membership();

CREATE OR REPLACE FUNCTION ari.revoke_synthetic_review() RETURNS trigger
    LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, pg_temp AS $$
BEGIN
    IF OLD.source_id <> 'synthetic-store' OR OLD.company_id NOT IN ('fictitious-target', 'fictitious-comparator')
        OR OLD.review_type <> 'merchant' OR OLD.language <> 'en' THEN
        RAISE EXCEPTION 'Only synthetic reviews may be revoked';
    END IF;
    INSERT INTO ari.revoked_review(id)
        VALUES (encode(sha256(convert_to(OLD.source_review_id, 'UTF8')), 'hex'));
    DELETE FROM ari.dataset_snapshot
        WHERE company_id IN ('fictitious-target', 'fictitious-comparator')
          AND review_type = 'merchant' AND language = 'en'
          AND id IN (SELECT snapshot_id FROM ari.snapshot_review WHERE review_id = OLD.id);
    RETURN OLD;
END;
$$;
