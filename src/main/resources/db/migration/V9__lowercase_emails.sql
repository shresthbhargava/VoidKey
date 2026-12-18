-- V9__lowercase_emails.sql
-- Emails are now stored trimmed and lowercased (see Emails.normalize), so login and
-- Google sign-in match them whatever capitals the person typed. This brings existing
-- rows in line. A row is only changed when no OTHER account already has the same
-- address in lowercase; such clashing pairs are left as they are rather than merged
-- or broken, and the lowercase one is the one that can sign in from now on.
UPDATE users u
SET email = lower(trim(u.email))
WHERE u.email <> lower(trim(u.email))
  AND NOT EXISTS (
        SELECT 1 FROM users o
        WHERE o.id <> u.id
          AND lower(trim(o.email)) = lower(trim(u.email))
  );
