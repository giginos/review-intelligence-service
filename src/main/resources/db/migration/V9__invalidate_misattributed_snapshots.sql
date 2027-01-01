CREATE VIEW ari.misattributed_synthetic_snapshot AS
    SELECT snapshot.id
    FROM ari.dataset_snapshot AS snapshot
    WHERE snapshot.company_id IN ('fictitious-target', 'fictitious-comparator')
      AND snapshot.review_type = 'merchant' AND snapshot.language = 'en'
      AND snapshot.profile_version IN (1, 2)
      AND EXISTS (
          SELECT 1
          FROM ari.snapshot_review AS membership
          JOIN ari.review AS review ON review.id = membership.review_id
          WHERE membership.snapshot_id = snapshot.id
            AND (review.company_id <> snapshot.company_id OR review.source_id <> 'synthetic-store'
                 OR review.review_type <> snapshot.review_type OR review.language <> snapshot.language)
      );

GRANT SELECT, DELETE ON ari.misattributed_synthetic_snapshot TO ari_app;
