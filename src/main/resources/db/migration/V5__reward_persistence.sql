CREATE TABLE reward_daily_accrual
(
    id               UUID           NOT NULL PRIMARY KEY,
    user_id          UUID           NOT NULL REFERENCES user_accounts(id),
    local_date       DATE           NOT NULL,
    eligible_minutes INTEGER        NOT NULL,
    earned_cents     INTEGER        NOT NULL,
    updated_at       TIMESTAMPTZ(6) NOT NULL,
    version          BIGINT         NOT NULL,
    CONSTRAINT uq_reward_daily_accrual_user_date UNIQUE (user_id, local_date),
    CONSTRAINT ck_reward_daily_eligible_minutes CHECK (eligible_minutes >= 0),
    CONSTRAINT ck_reward_daily_earned_cents CHECK (earned_cents BETWEEN 0 AND 500)
);

CREATE TABLE reward_transaction
(
    id           UUID           NOT NULL PRIMARY KEY,
    user_id      UUID           NOT NULL REFERENCES user_accounts(id),
    type         VARCHAR(255)   NOT NULL,
    amount_cents INTEGER        NOT NULL,
    local_date   DATE,
    description  VARCHAR(240),
    created_at   TIMESTAMPTZ(6) NOT NULL,
    CONSTRAINT ck_reward_transaction_type CHECK (type IN ('FOCUS_EARNING_ADJUSTMENT', 'SPEND')),
    CONSTRAINT ck_reward_transaction_amount CHECK (amount_cents <> 0),
    CONSTRAINT ck_reward_transaction_fields CHECK (
        (type = 'FOCUS_EARNING_ADJUSTMENT' AND local_date IS NOT NULL)
        OR (type = 'SPEND' AND amount_cents < 0 AND description IS NOT NULL
            AND description ~ '[^[:space:]]')
    )
);

CREATE INDEX idx_reward_transaction_user_created
    ON reward_transaction(user_id, created_at DESC, id DESC);
