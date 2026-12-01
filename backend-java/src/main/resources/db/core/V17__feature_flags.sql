-- Features an administrator switches on and off. A feature built into the program needs a row only once someone has
-- switched it: until then it is as the program says. A flag an administrator added is all here.

CREATE TABLE feature_flags (
    key         text PRIMARY KEY CHECK (key ~ '^[a-z][a-z0-9_.-]{1,59}$'),
    -- Empty for a built-in feature: the program names it.
    name        text        NOT NULL DEFAULT '' CHECK (length(name) <= 80),
    description text        NOT NULL DEFAULT '' CHECK (length(description) <= 300),
    enabled     boolean     NOT NULL,
    updated_by  uuid REFERENCES users (id) ON DELETE SET NULL,
    created_at  timestamptz NOT NULL DEFAULT now(),
    updated_at  timestamptz NOT NULL DEFAULT now()
);
CREATE TRIGGER feature_flags_updated_at BEFORE UPDATE ON feature_flags FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- A flag that was added can be on for some teams only: those named, those on a plan named, and a share of all of
-- them.
ALTER TABLE feature_flags
    ADD COLUMN targeted boolean  NOT NULL DEFAULT false,
    ADD COLUMN plan_ids uuid[]   NOT NULL DEFAULT '{}' CHECK (cardinality(plan_ids) <= 100),
    ADD COLUMN team_ids uuid[]   NOT NULL DEFAULT '{}' CHECK (cardinality(team_ids) <= 100),
    ADD COLUMN percent  smallint NOT NULL DEFAULT 0 CHECK (percent BETWEEN 0 AND 100);

INSERT INTO permissions (scope, module, resource, action, label) VALUES
    ('platform', 'features', 'flag', 'read', 'View feature flags'),
    ('platform', 'features', 'flag', 'update', 'Switch features on and off');

-- Switching a feature off takes it from everyone, so by default only the Super Administrator may.
INSERT INTO role_permissions (role_id, role_scope, permission_id, permission_scope)
SELECT r.id, 'platform', p.id, p.scope
FROM roles r, permissions p
WHERE p.scope = 'platform' AND p.module = 'features'
  AND (r.key = 'super_admin' OR (r.key = 'administrator' AND p.action = 'read'));
