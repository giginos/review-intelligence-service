ALTER TABLE ari.precheck_run
    ADD UNIQUE (id, snapshot_id, minimum, as_of_date);

CREATE TABLE ari.analysis_result (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    precheck_run_id bigint NOT NULL UNIQUE,
    snapshot_id bigint NOT NULL,
    minimum integer NOT NULL,
    as_of_date date NOT NULL,
    eligible_count integer NOT NULL CHECK (eligible_count >= 0),
    matched_count bigint NOT NULL CHECK (matched_count BETWEEN 0 AND eligible_count),
    shortfall integer NOT NULL CHECK (shortfall = GREATEST(0, minimum - eligible_count)),
    source_id text NOT NULL,
    company_id text NOT NULL,
    review_type text NOT NULL,
    language text NOT NULL,
    adapter text NOT NULL,
    schema_version integer NOT NULL CHECK (schema_version > 0),
    processing_version integer NOT NULL CHECK (processing_version > 0),
    grouping_version integer NOT NULL CHECK (grouping_version > 0),
    limitations text NOT NULL,
    uncertainty text NOT NULL,
    state text NOT NULL CHECK (state IN ('COMPLETED', 'BLOCKED', 'FAILED')),
    failure_reason text,
    CHECK ((state = 'BLOCKED') = (shortfall > 0)),
    CHECK ((state = 'FAILED') = (failure_reason IS NOT NULL)),
    CHECK (state = 'COMPLETED' OR matched_count = 0),
    UNIQUE (id, snapshot_id),
    FOREIGN KEY (precheck_run_id, snapshot_id, minimum, as_of_date)
        REFERENCES ari.precheck_run(id, snapshot_id, minimum, as_of_date)
);

CREATE TABLE ari.analysis_group (
    result_id bigint NOT NULL REFERENCES ari.analysis_result(id),
    theme text NOT NULL CHECK (theme ~ '^[a-z][a-z-]{0,39}$'),
    hypothesis text,
    kpi text,
    validation_action text,
    CHECK ((hypothesis IS NULL AND kpi IS NULL AND validation_action IS NULL)
        OR (hypothesis IS NOT NULL AND kpi IS NOT NULL AND validation_action IS NOT NULL)),
    PRIMARY KEY (result_id, theme)
);

CREATE TABLE ari.analysis_evidence (
    result_id bigint NOT NULL,
    snapshot_id bigint NOT NULL,
    review_id bigint NOT NULL,
    theme text NOT NULL,
    excerpt text NOT NULL CHECK (char_length(excerpt) BETWEEN 1 AND 160),
    request_excerpt text CHECK (char_length(request_excerpt) BETWEEN 1 AND 160),
    PRIMARY KEY (result_id, theme, review_id),
    FOREIGN KEY (result_id, theme) REFERENCES ari.analysis_group(result_id, theme) DEFERRABLE INITIALLY DEFERRED,
    FOREIGN KEY (result_id, snapshot_id) REFERENCES ari.analysis_result(id, snapshot_id),
    FOREIGN KEY (snapshot_id, review_id) REFERENCES ari.snapshot_review(snapshot_id, review_id)
);

GRANT SELECT, INSERT ON ari.analysis_result, ari.analysis_group, ari.analysis_evidence TO ari_app;
GRANT USAGE ON SEQUENCE ari.analysis_result_id_seq TO ari_app;
