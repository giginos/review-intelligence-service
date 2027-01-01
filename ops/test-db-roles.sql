\getenv migrator_credential ARI_TEST_MIGRATOR_PASS
\getenv app_credential ARI_TEST_APP_PASS
\getenv viewer_credential ARI_TEST_VIEWER_PASS
CREATE ROLE ari_migrator LOGIN PASSWORD :'migrator_credential';
CREATE ROLE ari_app LOGIN PASSWORD :'app_credential';
CREATE ROLE ari_viewer LOGIN PASSWORD :'viewer_credential';
CREATE SCHEMA ari AUTHORIZATION ari_migrator;
GRANT USAGE ON SCHEMA ari TO ari_app, ari_viewer;
