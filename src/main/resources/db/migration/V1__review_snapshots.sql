CREATE TABLE ari.review (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    source_id text NOT NULL,
    source_review_id text NOT NULL,
    company_id text NOT NULL,
    review_type text NOT NULL,
    language text NOT NULL,
    published_on date NOT NULL,
    review_text text NOT NULL,
    rating integer CHECK (rating BETWEEN 1 AND 5),
    source_url text,
    UNIQUE (source_id, source_review_id)
);

CREATE TABLE ari.dataset_snapshot (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    snapshot_key text NOT NULL UNIQUE,
    profile_version integer NOT NULL CHECK (profile_version > 0),
    company_id text NOT NULL,
    review_type text NOT NULL,
    language text NOT NULL,
    raw_count integer NOT NULL CHECK (raw_count >= 0),
    eligible_count integer NOT NULL CHECK (eligible_count BETWEEN 0 AND raw_count)
);

CREATE TABLE ari.import_outcome (
    snapshot_id bigint NOT NULL REFERENCES ari.dataset_snapshot(id),
    reason text NOT NULL,
    record_count integer NOT NULL CHECK (record_count > 0),
    PRIMARY KEY (snapshot_id, reason)
);

CREATE TABLE ari.snapshot_review (
    snapshot_id bigint NOT NULL REFERENCES ari.dataset_snapshot(id),
    review_id bigint NOT NULL REFERENCES ari.review(id),
    PRIMARY KEY (snapshot_id, review_id)
);

GRANT SELECT, INSERT ON ari.review, ari.dataset_snapshot, ari.import_outcome, ari.snapshot_review TO ari_app;
GRANT USAGE ON ALL SEQUENCES IN SCHEMA ari TO ari_app;
GRANT SELECT ON ari.flyway_schema_history TO ari_app;
