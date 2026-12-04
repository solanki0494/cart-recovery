-- Default from the case study: abandoned after 30 min idle; reminders at 30 min, 1 h, 24 h.
INSERT INTO policy (version, inactivity_window, reminder_offsets, created_at)
VALUES (1, 'PT30M', 'PT30M,PT1H,PT24H', now())
ON CONFLICT (version) DO NOTHING;
