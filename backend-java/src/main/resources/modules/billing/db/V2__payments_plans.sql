-- Online payments and plan limits, trials and coupons, credit notes, GST, and automatic payment.

-- A page at a payment provider on which an invoice can be paid, and the money that came of it.
CREATE TABLE checkouts (
    id                  uuid PRIMARY KEY,
    invoice_id          uuid        NOT NULL,
    team_id             uuid        NOT NULL,
    provider            text        NOT NULL,
    -- creating, open: waiting to be paid. paid: the money is on the invoice. expired, cancelled, failed: nothing came.
    -- unapplied: money came that the invoice cannot take; returning, returned: it is being or has been given back.
    status              text        NOT NULL CHECK (status IN
        ('creating', 'open', 'paid', 'expired', 'cancelled', 'failed', 'unapplied', 'returning', 'returned')),
    amount_minor        bigint      NOT NULL CHECK (amount_minor > 0),
    currency            text        NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    link_id             text,
    url                 text        NOT NULL DEFAULT '',
    expires_at          timestamptz NOT NULL,
    -- The money received, once the provider says so.
    provider_payment_id text,
    received_minor      bigint CHECK (received_minor > 0),
    received_currency   text,
    received_at         timestamptz,
    -- Why money received is not on the invoice, or could not be given back.
    note                text        NOT NULL DEFAULT '',
    payment_id          uuid REFERENCES payments (id),
    started_by          uuid REFERENCES users (id),
    -- The provider is still to be told that this can no longer be paid.
    cancel_wanted       boolean     NOT NULL DEFAULT false,
    -- When the provider was last asked about it, and when it is to be looked at next.
    checked_at          timestamptz,
    check_at            timestamptz NOT NULL DEFAULT now(),
    created_at          timestamptz NOT NULL DEFAULT now(),
    updated_at          timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT checkouts_invoice FOREIGN KEY (invoice_id, team_id) REFERENCES invoices (id, team_id),
    CONSTRAINT checkouts_link_key UNIQUE (provider, link_id),
    -- Money the provider received is counted once.
    CONSTRAINT checkouts_money_key UNIQUE (provider, provider_payment_id),
    CONSTRAINT checkouts_received CHECK ((provider_payment_id IS NULL) = (received_minor IS NULL))
);
-- One page at a time for an invoice, so that it cannot be paid twice over by mistake.
CREATE UNIQUE INDEX checkouts_one_open_key ON checkouts (invoice_id) WHERE status IN ('creating', 'open');
CREATE INDEX checkouts_invoice_idx ON checkouts (invoice_id, created_at DESC);
CREATE INDEX checkouts_due_idx ON checkouts (check_at) WHERE status IN ('creating', 'open', 'returning') OR cancel_wanted;
CREATE INDEX checkouts_unapplied_idx ON checkouts (received_at) WHERE status IN ('unapplied', 'returning');
CREATE TRIGGER checkouts_updated_at BEFORE UPDATE ON checkouts FOR EACH ROW EXECUTE FUNCTION set_updated_at();
CREATE TRIGGER checkouts_kept BEFORE DELETE ON checkouts FOR EACH ROW EXECUTE FUNCTION keep_financial_records();
CREATE TRIGGER checkouts_no_truncate BEFORE TRUNCATE ON checkouts FOR EACH STATEMENT EXECUTE FUNCTION keep_financial_records();

-- When a refund the provider is making is to be asked about again.
ALTER TABLE payments ADD COLUMN check_at timestamptz;
CREATE INDEX payments_awaited_idx ON payments (check_at) WHERE status = 'pending' AND check_at IS NOT NULL;
CREATE INDEX payments_reference_idx ON payments (provider, reference) WHERE reference <> '';

-- How many members, keys and the like a team on a plan may have. What is not named is not limited.
ALTER TABLE plans ADD COLUMN limits jsonb NOT NULL DEFAULT '{}' CHECK (jsonb_typeof(limits) = 'object');
INSERT INTO system_settings (key, value) VALUES ('billing_free_limits', '{}');

INSERT INTO permissions (scope, module, resource, action, label) VALUES
    ('team', 'billing', 'payment', 'create', 'Pay invoices online');
INSERT INTO role_permissions (role_id, role_scope, permission_id, permission_scope)
SELECT r.id, 'team', p.id, p.scope
FROM roles r, permissions p
WHERE p.scope = 'team' AND p.module = 'billing' AND p.resource = 'payment' AND p.action = 'create'
  AND r.key IN ('team_owner', 'team_admin');

-- A free trial before the first period of a plan that is paid for again and again.
ALTER TABLE plans ADD COLUMN trial_days integer NOT NULL DEFAULT 0 CHECK (trial_days BETWEEN 0 AND 365);
ALTER TABLE plans ADD CONSTRAINT plans_trial CHECK (trial_days = 0 OR (price_minor > 0 AND interval <> 'once'));

-- A discount an administrator gives when putting a team on a plan.
CREATE TABLE coupons (
    id           uuid PRIMARY KEY,
    code         text        NOT NULL CHECK (code ~ '^[A-Z0-9][A-Z0-9-]{1,29}$'),
    description  text        NOT NULL DEFAULT '' CHECK (char_length(description) <= 200),
    -- One of the two: a share of the price in hundredths of a percent, or an amount of a currency.
    percent_bps  integer CHECK (percent_bps BETWEEN 1 AND 10000),
    amount_minor bigint CHECK (amount_minor > 0),
    currency     text CHECK (currency ~ '^[A-Z]{3}$'),
    -- How many invoices of a subscription it takes something off; empty for every one.
    periods      integer CHECK (periods BETWEEN 1 AND 120),
    -- How many subscriptions may use it; empty for no limit.
    max_uses     integer CHECK (max_uses BETWEEN 1 AND 100000),
    valid_until  date,
    is_active    boolean     NOT NULL DEFAULT true,
    created_at   timestamptz NOT NULL DEFAULT now(),
    updated_at   timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT coupons_code_key UNIQUE (code),
    CONSTRAINT coupons_discount CHECK ((percent_bps IS NULL) <> (amount_minor IS NULL)),
    CONSTRAINT coupons_amount CHECK ((amount_minor IS NULL) = (currency IS NULL))
);
CREATE TRIGGER coupons_updated_at BEFORE UPDATE ON coupons FOR EACH ROW EXECUTE FUNCTION set_updated_at();

ALTER TABLE subscriptions
    -- The day the free trial ends and the first period that is paid for begins.
    ADD COLUMN trial_ends_on   date,
    ADD COLUMN trial_told_at   timestamptz,
    -- The discount as it was agreed: changing the coupon changes nothing here.
    ADD COLUMN coupon_id       uuid REFERENCES coupons (id),
    ADD COLUMN coupon_code     text    NOT NULL DEFAULT '',
    ADD COLUMN discount_bps    integer CHECK (discount_bps BETWEEN 1 AND 10000),
    ADD COLUMN discount_minor  bigint CHECK (discount_minor > 0),
    -- How many invoices it still takes something off; empty for every one.
    ADD COLUMN discount_left   integer CHECK (discount_left >= 0);
-- A team has one trial, ever.
CREATE UNIQUE INDEX subscriptions_one_trial_key ON subscriptions (team_id) WHERE trial_ends_on IS NOT NULL;
CREATE INDEX subscriptions_coupon_idx ON subscriptions (coupon_id) WHERE coupon_id IS NOT NULL;
CREATE INDEX subscriptions_trial_idx ON subscriptions (trial_ends_on) WHERE status = 'active' AND trial_told_at IS NULL;

ALTER TABLE invoices
    ADD COLUMN discount_minor bigint NOT NULL DEFAULT 0,
    ADD COLUMN discount_label text   NOT NULL DEFAULT '';
ALTER TABLE invoices DROP CONSTRAINT invoices_total;
ALTER TABLE invoices ADD CONSTRAINT invoices_total
    CHECK (discount_minor >= 0 AND discount_minor <= subtotal_minor AND total_minor = subtotal_minor - discount_minor + tax_minor);

CREATE OR REPLACE FUNCTION keep_issued_invoice() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.status = 'cancelled' AND
       (NEW.status, NEW.paid_minor, NEW.refunded_minor) IS DISTINCT FROM (OLD.status, OLD.paid_minor, OLD.refunded_minor) THEN
        RAISE EXCEPTION 'a cancelled invoice stays as it is'
            USING ERRCODE = 'check_violation', CONSTRAINT = 'cancelled_invoices_are_closed';
    END IF;
    IF OLD.issued_at IS NOT NULL AND
       (NEW.number, NEW.team_id, NEW.currency, NEW.subtotal_minor, NEW.tax_label, NEW.tax_rate_bps, NEW.tax_minor,
        NEW.total_minor, NEW.issued_at, NEW.due_on, NEW.billed_to, NEW.billed_from, NEW.notes, NEW.discount_minor,
        NEW.discount_label)
       IS DISTINCT FROM
       (OLD.number, OLD.team_id, OLD.currency, OLD.subtotal_minor, OLD.tax_label, OLD.tax_rate_bps, OLD.tax_minor,
        OLD.total_minor, OLD.issued_at, OLD.due_on, OLD.billed_to, OLD.billed_from, OLD.notes, OLD.discount_minor,
        OLD.discount_label) THEN
        RAISE EXCEPTION 'an issued invoice cannot be changed'
            USING ERRCODE = 'check_violation', CONSTRAINT = 'issued_invoices_are_fixed';
    END IF;
    RETURN NEW;
END
$$;

-- Numbers of credit notes, taken as invoice numbers are, so that there are no gaps.
CREATE TABLE credit_note_sequences (
    year        integer PRIMARY KEY,
    last_number integer NOT NULL CHECK (last_number > 0)
);

-- A document that takes back part of what an issued invoice asked. What of it the team still owed is no longer owed
-- (forgiven); what they had paid becomes credit against their later invoices (balance).
CREATE TABLE credit_notes (
    id             uuid PRIMARY KEY,
    number         text        NOT NULL,
    team_id        uuid        NOT NULL,
    invoice_id     uuid        NOT NULL,
    currency       text        NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    subtotal_minor bigint      NOT NULL CHECK (subtotal_minor >= 0),
    tax_label      text        NOT NULL DEFAULT '',
    tax_rate_bps   integer     NOT NULL DEFAULT 0,
    tax_minor      bigint      NOT NULL CHECK (tax_minor >= 0),
    total_minor    bigint      NOT NULL CHECK (total_minor > 0),
    forgiven_minor bigint      NOT NULL CHECK (forgiven_minor >= 0),
    balance_minor  bigint      NOT NULL CHECK (balance_minor >= 0),
    reason         text        NOT NULL,
    issued_at      timestamptz NOT NULL,
    billed_to      jsonb       NOT NULL,
    billed_from    jsonb       NOT NULL,
    created_by     uuid REFERENCES users (id),
    created_at     timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT credit_notes_number_key UNIQUE (number),
    CONSTRAINT credit_notes_id_team_key UNIQUE (id, team_id),
    CONSTRAINT credit_notes_invoice FOREIGN KEY (invoice_id, team_id) REFERENCES invoices (id, team_id),
    CONSTRAINT credit_notes_total CHECK (total_minor = subtotal_minor + tax_minor AND total_minor = forgiven_minor + balance_minor)
);
CREATE INDEX credit_notes_invoice_idx ON credit_notes (invoice_id);
CREATE INDEX credit_notes_team_idx ON credit_notes (team_id, created_at);

-- A credit note's balance used against an invoice. One released, as the invoice was cancelled, counts no more.
CREATE TABLE credit_applications (
    id             uuid PRIMARY KEY,
    credit_note_id uuid        NOT NULL,
    invoice_id     uuid        NOT NULL,
    team_id        uuid        NOT NULL,
    amount_minor   bigint      NOT NULL CHECK (amount_minor > 0),
    created_at     timestamptz NOT NULL DEFAULT now(),
    released_at    timestamptz,
    CONSTRAINT credit_applications_note FOREIGN KEY (credit_note_id, team_id) REFERENCES credit_notes (id, team_id),
    CONSTRAINT credit_applications_invoice FOREIGN KEY (invoice_id, team_id) REFERENCES invoices (id, team_id)
);
CREATE INDEX credit_applications_note_idx ON credit_applications (credit_note_id) WHERE released_at IS NULL;
CREATE INDEX credit_applications_invoice_idx ON credit_applications (invoice_id);

CREATE TRIGGER credit_notes_kept BEFORE DELETE ON credit_notes FOR EACH ROW EXECUTE FUNCTION keep_financial_records();
CREATE TRIGGER credit_notes_no_truncate BEFORE TRUNCATE ON credit_notes FOR EACH STATEMENT EXECUTE FUNCTION keep_financial_records();
CREATE TRIGGER credit_applications_kept BEFORE DELETE ON credit_applications FOR EACH ROW EXECUTE FUNCTION keep_financial_records();
CREATE TRIGGER credit_applications_no_truncate BEFORE TRUNCATE ON credit_applications FOR EACH STATEMENT EXECUTE FUNCTION keep_financial_records();

CREATE FUNCTION keep_credit_note() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'a credit note cannot be changed'
        USING ERRCODE = 'check_violation', CONSTRAINT = 'credit_notes_are_fixed';
END
$$;
CREATE TRIGGER credit_notes_fixed BEFORE UPDATE ON credit_notes FOR EACH ROW EXECUTE FUNCTION keep_credit_note();

-- credited: what credit notes took off, of its own and brought from others. converted: money paid on it that has
-- become credit, and so cannot also be refunded.
ALTER TABLE invoices
    ADD COLUMN credited_minor  bigint NOT NULL DEFAULT 0,
    ADD COLUMN converted_minor bigint NOT NULL DEFAULT 0;
ALTER TABLE invoices DROP CONSTRAINT invoices_money;
ALTER TABLE invoices ADD CONSTRAINT invoices_money CHECK (
    refunded_minor >= 0 AND converted_minor >= 0 AND credited_minor >= 0
    AND refunded_minor + converted_minor <= paid_minor AND paid_minor + credited_minor <= total_minor);

-- Who a team is billed as: what its invoices say, and where it is, which decides how GST is split.
CREATE TABLE team_billing_details (
    team_id    uuid PRIMARY KEY REFERENCES teams (id),
    legal_name text        NOT NULL DEFAULT '' CHECK (char_length(legal_name) <= 100),
    address    text        NOT NULL DEFAULT '' CHECK (char_length(address) <= 300),
    country    text        NOT NULL DEFAULT '' CHECK (country ~ '^([A-Z]{2})?$'),
    -- The two digits India's GST names a state by.
    state_code text        NOT NULL DEFAULT '' CHECK (state_code ~ '^([0-9]{2})?$'),
    tax_id     text        NOT NULL DEFAULT '' CHECK (char_length(tax_id) <= 30),
    updated_by uuid REFERENCES users (id),
    updated_at timestamptz NOT NULL DEFAULT now()
);

-- The parts a tax is made of, such as CGST and SGST; where the supply is placed; and what the tax law has said on the
-- document.
ALTER TABLE invoices
    ADD COLUMN tax_lines       jsonb NOT NULL DEFAULT '[]' CHECK (jsonb_typeof(tax_lines) = 'array'),
    ADD COLUMN place_of_supply text  NOT NULL DEFAULT '',
    ADD COLUMN tax_code        text  NOT NULL DEFAULT '',
    ADD COLUMN tax_note        text  NOT NULL DEFAULT '';
ALTER TABLE credit_notes
    ADD COLUMN tax_lines       jsonb NOT NULL DEFAULT '[]' CHECK (jsonb_typeof(tax_lines) = 'array'),
    ADD COLUMN place_of_supply text  NOT NULL DEFAULT '',
    ADD COLUMN tax_code        text  NOT NULL DEFAULT '';

CREATE OR REPLACE FUNCTION keep_issued_invoice() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.status = 'cancelled' AND
       (NEW.status, NEW.paid_minor, NEW.refunded_minor, NEW.credited_minor, NEW.converted_minor)
       IS DISTINCT FROM
       (OLD.status, OLD.paid_minor, OLD.refunded_minor, OLD.credited_minor, OLD.converted_minor) THEN
        RAISE EXCEPTION 'a cancelled invoice stays as it is'
            USING ERRCODE = 'check_violation', CONSTRAINT = 'cancelled_invoices_are_closed';
    END IF;
    IF OLD.issued_at IS NOT NULL AND
       (NEW.number, NEW.team_id, NEW.currency, NEW.subtotal_minor, NEW.tax_label, NEW.tax_rate_bps, NEW.tax_minor,
        NEW.total_minor, NEW.issued_at, NEW.due_on, NEW.billed_to, NEW.billed_from, NEW.notes, NEW.discount_minor,
        NEW.discount_label, NEW.tax_lines, NEW.place_of_supply, NEW.tax_code, NEW.tax_note)
       IS DISTINCT FROM
       (OLD.number, OLD.team_id, OLD.currency, OLD.subtotal_minor, OLD.tax_label, OLD.tax_rate_bps, OLD.tax_minor,
        OLD.total_minor, OLD.issued_at, OLD.due_on, OLD.billed_to, OLD.billed_from, OLD.notes, OLD.discount_minor,
        OLD.discount_label, OLD.tax_lines, OLD.place_of_supply, OLD.tax_code, OLD.tax_note) THEN
        RAISE EXCEPTION 'an issued invoice cannot be changed'
            USING ERRCODE = 'check_violation', CONSTRAINT = 'issued_invoices_are_fixed';
    END IF;
    RETURN NEW;
END
$$;

INSERT INTO permissions (scope, module, resource, action, label) VALUES
    ('team', 'billing', 'details', 'update', 'Change billing details and automatic payment');
INSERT INTO role_permissions (role_id, role_scope, permission_id, permission_scope)
SELECT r.id, 'team', p.id, p.scope
FROM roles r, permissions p
WHERE p.scope = 'team' AND p.module = 'billing' AND p.resource = 'details' AND p.action = 'update'
  AND r.key IN ('team_owner', 'team_admin');

-- Requests a team's API keys have made in each month, for a plan that limits them.
CREATE TABLE team_api_requests (
    team_id  uuid    NOT NULL REFERENCES teams (id) ON DELETE CASCADE,
    month    date    NOT NULL,
    requests bigint  NOT NULL CHECK (requests >= 0),
    PRIMARY KEY (team_id, month)
);

-- A flag that is on for some teams only: those named, those on a plan named, and a share of all of them.

-- A way of paying that a team has agreed may be charged without them: a card saved at the payment provider. The
-- application holds the provider's names for it, never the card.
CREATE TABLE payment_methods (
    id               uuid PRIMARY KEY,
    team_id          uuid        NOT NULL REFERENCES teams (id),
    provider         text        NOT NULL,
    -- creating, pending: the team has yet to agree on the provider's page. active: it can be charged. removing: the
    -- provider is still to be told to forget it. failed, removed: nothing more happens.
    status           text        NOT NULL CHECK (status IN ('creating', 'pending', 'active', 'removing', 'failed', 'removed')),
    link_id          text,
    url              text        NOT NULL DEFAULT '',
    customer_id      text        NOT NULL DEFAULT '',
    token_id         text        NOT NULL DEFAULT '',
    label            text        NOT NULL DEFAULT '',
    -- The most that may be taken at once.
    max_amount_minor bigint      NOT NULL CHECK (max_amount_minor > 0),
    currency         text        NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    payer_name       text        NOT NULL,
    payer_email      text        NOT NULL,
    contact          text        NOT NULL,
    -- The small sum taken to prove the card, which is given back.
    proof_payment_id text        NOT NULL DEFAULT '',
    proof_returned   boolean     NOT NULL DEFAULT false,
    note             text        NOT NULL DEFAULT '',
    expires_at       timestamptz NOT NULL,
    started_by       uuid REFERENCES users (id),
    checked_at       timestamptz,
    -- When it is to be looked at next; empty when there is nothing to do.
    check_at         timestamptz,
    created_at       timestamptz NOT NULL DEFAULT now(),
    updated_at       timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT payment_methods_link_key UNIQUE (provider, link_id)
);
CREATE UNIQUE INDEX payment_methods_one_active_key ON payment_methods (team_id) WHERE status = 'active';
CREATE UNIQUE INDEX payment_methods_one_pending_key ON payment_methods (team_id) WHERE status IN ('creating', 'pending');
CREATE INDEX payment_methods_due_idx ON payment_methods (check_at) WHERE check_at IS NOT NULL;
CREATE INDEX payment_methods_token_idx ON payment_methods (provider, token_id) WHERE token_id <> '';
CREATE TRIGGER payment_methods_updated_at BEFORE UPDATE ON payment_methods FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- An attempt to take money is either a page the team pays on, or a charge to a saved method. Both are kept with the
-- checkouts, so that an invoice has one under way at a time, and money counts once. For a charge, link_id is the
-- provider's order.
ALTER TABLE checkouts
    ADD COLUMN kind       text    NOT NULL DEFAULT 'link' CHECK (kind IN ('link', 'charge')),
    ADD COLUMN method_id  uuid REFERENCES payment_methods (id),
    ADD COLUMN attempt    integer NOT NULL DEFAULT 0,
    -- The payment asked of the provider, before any money is known to have moved.
    ADD COLUMN asked_payment_id text NOT NULL DEFAULT '';

-- The application is not given the right to delete these rows: granting its rights reads this comment.
COMMENT ON TABLE checkouts IS 'kept: the application may not delete these rows';
COMMENT ON TABLE credit_notes IS 'kept: the application may not delete these rows';
COMMENT ON TABLE credit_applications IS 'kept: the application may not delete these rows';
