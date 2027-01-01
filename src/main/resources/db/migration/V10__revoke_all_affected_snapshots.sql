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
        WHERE id IN (SELECT snapshot_id FROM ari.snapshot_review WHERE review_id = OLD.id);
    RETURN OLD;
END;
$$;
