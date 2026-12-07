-- Additive inventory batches for verified blood banks. Does not modify existing data.
CREATE TABLE IF NOT EXISTS blood_bank_inventory (
    id UUID PRIMARY KEY,
    blood_bank_profile_id UUID NOT NULL REFERENCES blood_bank_profiles(id) ON DELETE RESTRICT,
    blood_group VARCHAR(20) NOT NULL CHECK (blood_group IN (
        'O_NEGATIVE', 'O_POSITIVE', 'A_NEGATIVE', 'A_POSITIVE',
        'B_NEGATIVE', 'B_POSITIVE', 'AB_NEGATIVE', 'AB_POSITIVE'
    )),
    component VARCHAR(20) NOT NULL CHECK (component IN ('RBC', 'PLASMA', 'PLATELETS')),
    available_units INTEGER NOT NULL CHECK (available_units >= 0),
    expiry_date DATE NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    version BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS ix_blood_bank_inventory_match
    ON blood_bank_inventory (component, blood_group, expiry_date)
    WHERE available_units > 0;
CREATE INDEX IF NOT EXISTS ix_blood_bank_inventory_bank_expiry
    ON blood_bank_inventory (blood_bank_profile_id, expiry_date);
