-- Confidence weights become per form.
-- agent_action_weights held ONE row per action type for the whole system, so a
-- rejection by one form owner lowered what every other owner's forms surfaced.
-- Those global values were learned from mixed, unrelated feedback, so they are not
-- carried over: every form starts again from the default weight.
CREATE TABLE agent_form_action_weights (
    form_id     BIGINT           NOT NULL REFERENCES forms(id) ON DELETE CASCADE,
    action_type VARCHAR(30)      NOT NULL,
    weight      DOUBLE PRECISION NOT NULL,
    updated_at  TIMESTAMP        NOT NULL DEFAULT now(),
    PRIMARY KEY (form_id, action_type)
);

DROP TABLE agent_action_weights;
