CREATE TABLE ari.comparison_result (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    target_snapshot_id bigint NOT NULL REFERENCES ari.dataset_snapshot(id) ON DELETE CASCADE,
    comparator_snapshot_id bigint NOT NULL REFERENCES ari.dataset_snapshot(id) ON DELETE CASCADE,
    report text NOT NULL CHECK (octet_length(report) BETWEEN 1 AND 10485760)
);

CREATE INDEX comparison_target_snapshot_idx ON ari.comparison_result(target_snapshot_id);
CREATE INDEX comparison_comparator_snapshot_idx ON ari.comparison_result(comparator_snapshot_id);
GRANT SELECT, INSERT ON ari.comparison_result TO ari_app;
GRANT USAGE ON SEQUENCE ari.comparison_result_id_seq TO ari_app;

DO $$ BEGIN
    IF EXISTS (SELECT 1 FROM pg_catalog.pg_roles WHERE rolname = 'ari_viewer') THEN
        GRANT SELECT ON ari.comparison_result TO ari_viewer;
    END IF;
END $$;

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
        WHERE company_id = OLD.company_id AND review_type = OLD.review_type AND language = OLD.language
          AND id IN (SELECT snapshot_id FROM ari.snapshot_review WHERE review_id = OLD.id);
    RETURN OLD;
END;
$$;

CREATE OR REPLACE VIEW ari.empty_synthetic_snapshot AS
    SELECT snapshot.id
    FROM ari.dataset_snapshot AS snapshot
    WHERE snapshot.eligible_count = 0 AND snapshot.company_id IN ('fictitious-target', 'fictitious-comparator')
      AND snapshot.review_type = 'merchant' AND snapshot.language = 'en'
      AND NOT EXISTS (SELECT 1 FROM ari.snapshot_review WHERE snapshot_id = snapshot.id);
