-- Correct the documented local seed credential without overwriting changed passwords.
UPDATE users
SET password_hash = '$2b$10$wk0Xir4GANr8XYCruVkUYOVvolRCZcsCIbdAJhlj5ZTizjpgTfMkO'
WHERE id = '00000000-0000-0000-0000-000000000001'
  AND email = 'demo@erudit.local'
  AND password_hash = '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy';
