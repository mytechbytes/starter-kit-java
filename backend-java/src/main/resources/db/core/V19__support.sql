-- Support: seeing the application as someone else and bringing back deleted teams.

-- A support view is a session of the account looked at that names who is looking, and from which of their sessions.
ALTER TABLE user_sessions
    ADD COLUMN impersonator_id uuid REFERENCES users (id) ON DELETE CASCADE,
    ADD COLUMN impersonator_session_id uuid REFERENCES user_sessions (id) ON DELETE CASCADE;
ALTER TABLE user_sessions DROP CONSTRAINT user_sessions_auth_method_check;
ALTER TABLE user_sessions ADD CONSTRAINT user_sessions_auth_method_check
    CHECK (auth_method IN ('password', 'otp', 'google', 'microsoft', 'apple', 'passkey', 'support'));
ALTER TABLE user_sessions ADD CONSTRAINT user_sessions_support_check CHECK (
    (auth_method = 'support') = (impersonator_id IS NOT NULL) AND
    (impersonator_id IS NULL) = (impersonator_session_id IS NULL));
CREATE INDEX user_sessions_impersonator_idx ON user_sessions (impersonator_id) WHERE impersonator_id IS NOT NULL;
CREATE INDEX user_sessions_impersonator_session_idx ON user_sessions (impersonator_session_id) WHERE impersonator_session_id IS NOT NULL;

INSERT INTO permissions (scope, module, resource, action, label) VALUES
    ('platform', 'teams', 'team', 'restore', 'Bring back deleted teams'),
    ('platform', 'users', 'user', 'impersonate', 'See the application as another person');

-- Seeing as someone else shows what is theirs, so by default only the Super Administrator may.
INSERT INTO role_permissions (role_id, role_scope, permission_id, permission_scope)
SELECT r.id, 'platform', p.id, p.scope
FROM roles r, permissions p
WHERE p.scope = 'platform'
  AND (p.module, p.resource, p.action) IN (
      ('teams', 'team', 'restore'), ('users', 'user', 'impersonate'))
  AND (r.key = 'super_admin' OR (r.key = 'administrator' AND p.action <> 'impersonate'));
