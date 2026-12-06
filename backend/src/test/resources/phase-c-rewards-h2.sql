CREATE TABLE IF NOT EXISTS donor_reward_events (
    id UUID PRIMARY KEY,
    donor_profile_id UUID NOT NULL REFERENCES donor_profiles(id),
    contact_id UUID NOT NULL REFERENCES donor_contact_requests(id),
    actor_user_id UUID NOT NULL REFERENCES users(id),
    kind VARCHAR(16) NOT NULL,
    reward_key VARCHAR(40) NOT NULL,
    points INTEGER NOT NULL CHECK (points >= 0),
    donation_date DATE NOT NULL,
    issued_at TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE,
    certificate_name VARCHAR(200),
    certificate_issuer VARCHAR(200),
    UNIQUE (contact_id, kind, reward_key)
);
