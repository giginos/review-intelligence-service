CREATE TABLE ari.inference_authorization (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    dataset_hash text NOT NULL CHECK (dataset_hash ~ '^[0-9a-f]{64}$'),
    reference_hash text NOT NULL CHECK (reference_hash ~ '^[0-9a-f]{64}$'),
    price_version text NOT NULL,
    cap_nanodollars bigint NOT NULL CHECK (cap_nanodollars BETWEEN 1 AND 1000000000),
    preflight_nanodollars bigint NOT NULL CHECK (preflight_nanodollars BETWEEN 0 AND 1000000000),
    expires_at timestamptz NOT NULL
);

CREATE TABLE ari.inference_reservation (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    authorization_id bigint NOT NULL REFERENCES ari.inference_authorization(id),
    method text NOT NULL CHECK (method IN ('STRUCTURED', 'BASELINE')),
    reserved_nanodollars bigint NOT NULL CHECK (reserved_nanodollars > 0),
    preflight_nanodollars bigint NOT NULL CHECK (preflight_nanodollars BETWEEN 0 AND reserved_nanodollars),
    input_limit integer NOT NULL CHECK (input_limit > 0),
    output_limit integer NOT NULL CHECK (output_limit BETWEEN 1 AND 768)
);

CREATE INDEX inference_reservation_authorization_idx ON ari.inference_reservation(authorization_id);

CREATE TABLE ari.inference_charge (
    reservation_id bigint PRIMARY KEY REFERENCES ari.inference_reservation(id),
    charged_nanodollars bigint NOT NULL CHECK (charged_nanodollars >= 0),
    input_tokens integer NOT NULL CHECK (input_tokens >= 0),
    output_tokens integer NOT NULL CHECK (output_tokens >= 0)
);

GRANT SELECT ON ari.inference_authorization TO ari_app;
GRANT SELECT, INSERT ON ari.inference_reservation, ari.inference_charge TO ari_app;
GRANT USAGE ON SEQUENCE ari.inference_reservation_id_seq TO ari_app;
