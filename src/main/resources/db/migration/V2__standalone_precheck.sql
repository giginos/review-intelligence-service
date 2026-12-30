CREATE TABLE ari.precheck_run (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    snapshot_id bigint NOT NULL REFERENCES ari.dataset_snapshot(id),
    minimum integer NOT NULL CHECK (minimum > 0),
    as_of_date date NOT NULL
);

GRANT SELECT, INSERT ON ari.precheck_run TO ari_app;
GRANT USAGE ON SEQUENCE ari.precheck_run_id_seq TO ari_app;
