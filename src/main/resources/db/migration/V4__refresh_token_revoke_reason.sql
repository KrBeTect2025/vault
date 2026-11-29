-- Why a refresh token stopped working. Only a ROTATED token showing up again means
-- it was copied; a token revoked by LOGOUT can be presented innocently (a page that
-- reloads before the browser deleted the cookie) and must not raise the theft alarm.
ALTER TABLE refresh_tokens ADD COLUMN revoke_reason VARCHAR(20);
UPDATE refresh_tokens SET revoke_reason = 'ROTATED' WHERE revoked_at IS NOT NULL;
