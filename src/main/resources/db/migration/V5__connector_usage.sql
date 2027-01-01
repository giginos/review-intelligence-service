ALTER TABLE ari.analysis_result
    ADD COLUMN inference_requests integer CHECK (inference_requests BETWEEN 0 AND 80),
    ADD COLUMN inference_input_tokens bigint CHECK (inference_input_tokens >= 0),
    ADD COLUMN inference_output_tokens bigint CHECK (inference_output_tokens >= 0),
    ADD CHECK ((inference_input_tokens IS NULL) = (inference_output_tokens IS NULL)),
    ADD CHECK (inference_requests IS NOT NULL OR inference_input_tokens IS NULL);
