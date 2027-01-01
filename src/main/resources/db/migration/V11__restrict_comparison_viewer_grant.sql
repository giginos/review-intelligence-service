DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_catalog.pg_roles WHERE rolname = 'ari_viewer') THEN
        IF NOT (
            pg_catalog.has_schema_privilege('ari_viewer', 'ari', 'USAGE')
            AND pg_catalog.has_table_privilege('ari_viewer', 'ari.flyway_schema_history', 'SELECT')
            AND pg_catalog.has_table_privilege('ari_viewer', 'ari.analysis_result', 'SELECT')
            AND pg_catalog.has_table_privilege('ari_viewer', 'ari.analysis_group', 'SELECT')
            AND pg_catalog.has_table_privilege('ari_viewer', 'ari.analysis_evidence', 'SELECT')
        ) THEN
            REVOKE SELECT ON ari.comparison_result FROM ari_viewer;
        END IF;
    END IF;
END;
$$;
