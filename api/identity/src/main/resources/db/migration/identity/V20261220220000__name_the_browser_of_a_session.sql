-- Such as "Chrome on Android", so that somebody recognises their own phone in the list of devices. Empty
-- when the browser does not say. We keep nothing more about it, and no internet address.
ALTER TABLE identity.user_sessions ADD COLUMN browser text;
