ALTER TABLE ari.analysis_result
    ADD COLUMN reuse_key text UNIQUE,
    ADD CHECK (reuse_key IS NULL OR state = 'COMPLETED');

ALTER TABLE ari.import_outcome
    DROP CONSTRAINT import_outcome_snapshot_id_fkey,
    ADD FOREIGN KEY (snapshot_id) REFERENCES ari.dataset_snapshot(id) ON DELETE CASCADE;

ALTER TABLE ari.snapshot_review
    DROP CONSTRAINT snapshot_review_snapshot_id_fkey,
    ADD FOREIGN KEY (snapshot_id) REFERENCES ari.dataset_snapshot(id) ON DELETE CASCADE;

ALTER TABLE ari.precheck_run
    DROP CONSTRAINT precheck_run_snapshot_id_fkey,
    ADD FOREIGN KEY (snapshot_id) REFERENCES ari.dataset_snapshot(id) ON DELETE CASCADE;

ALTER TABLE ari.analysis_result
    DROP CONSTRAINT analysis_result_precheck_run_id_snapshot_id_minimum_as_of__fkey,
    ADD FOREIGN KEY (precheck_run_id, snapshot_id, minimum, as_of_date)
        REFERENCES ari.precheck_run(id, snapshot_id, minimum, as_of_date) ON DELETE CASCADE;

ALTER TABLE ari.analysis_group
    DROP CONSTRAINT analysis_group_result_id_fkey,
    ADD FOREIGN KEY (result_id) REFERENCES ari.analysis_result(id) ON DELETE CASCADE;

ALTER TABLE ari.analysis_evidence
    DROP CONSTRAINT analysis_evidence_result_id_snapshot_id_fkey,
    ADD FOREIGN KEY (result_id, snapshot_id) REFERENCES ari.analysis_result(id, snapshot_id) ON DELETE CASCADE,
    DROP CONSTRAINT analysis_evidence_snapshot_id_review_id_fkey,
    ADD FOREIGN KEY (snapshot_id, review_id) REFERENCES ari.snapshot_review(snapshot_id, review_id) ON DELETE CASCADE;

CREATE INDEX snapshot_review_review_id_idx ON ari.snapshot_review(review_id);
CREATE INDEX precheck_run_snapshot_id_idx ON ari.precheck_run(snapshot_id);
CREATE INDEX analysis_evidence_snapshot_review_idx ON ari.analysis_evidence(snapshot_id, review_id);

CREATE TABLE ari.revoked_review (
    id text PRIMARY KEY CHECK (id ~ '^[0-9a-f]{64}$')
);

CREATE FUNCTION ari.revoke_synthetic_review() RETURNS trigger
    LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, pg_temp AS $$
BEGIN
    IF OLD.source_id <> 'synthetic-store' OR OLD.company_id <> 'fictitious-target'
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

CREATE TRIGGER revoke_synthetic_review
    BEFORE DELETE ON ari.review
    FOR EACH ROW EXECUTE FUNCTION ari.revoke_synthetic_review();

REVOKE ALL ON FUNCTION ari.revoke_synthetic_review() FROM PUBLIC;

CREATE VIEW ari.empty_synthetic_snapshot AS
    SELECT snapshot.id
    FROM ari.dataset_snapshot AS snapshot
    WHERE snapshot.eligible_count = 0 AND snapshot.company_id = 'fictitious-target'
      AND snapshot.review_type = 'merchant' AND snapshot.language = 'en'
      AND NOT EXISTS (SELECT 1 FROM ari.snapshot_review WHERE snapshot_id = snapshot.id);

GRANT SELECT ON ari.revoked_review TO ari_app;
GRANT DELETE ON ari.review TO ari_app;
GRANT SELECT, DELETE ON ari.empty_synthetic_snapshot TO ari_app;
