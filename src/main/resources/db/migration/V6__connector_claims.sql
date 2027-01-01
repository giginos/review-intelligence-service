CREATE TABLE ari.analysis_connector_claim (
    snapshot_id bigint PRIMARY KEY REFERENCES ari.dataset_snapshot(id) ON DELETE CASCADE
);

GRANT SELECT, INSERT, DELETE ON ari.analysis_connector_claim TO ari_app;
