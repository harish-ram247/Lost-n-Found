-- Demo data: a campus that looks a few days into using LostnFound.
-- Load:    .\scripts\demo-data.ps1          (or: docker compose exec -T db psql -U lostnfound -d lostnfound < scripts/demo-data.sql)
-- Remove:  .\scripts\demo-data.ps1 -Remove
--
-- Safe to run again: it first removes the previous demo data. Demo users have firebase_uid
-- 'demo-…', so they can't sign in and real accounts are never touched. Times are relative to
-- now(), so the data always looks recent. The embedding and match-alert jobs pick the items up
-- by themselves a few seconds after loading.
--
-- Places: drafts until the real campus list replaces them (edit the names below).

BEGIN;

-- 1. Remove earlier demo data. Deleting the items removes their claims, vectors and alerts.
DELETE FROM items WHERE reporter_id IN (SELECT id FROM users WHERE firebase_uid LIKE 'demo-%');
DELETE FROM users WHERE firebase_uid LIKE 'demo-%';

-- 2. Campus places (kept on removal: real items may point at them)
INSERT INTO places (name, building) VALUES
  ('Main library', 'central'),
  ('Library reading hall, 1st floor', 'central'),
  ('Main canteen', 'food-court'),
  ('Tea shop near the canteen', 'food-court'),
  ('Xerox and stationery shop', 'food-court'),
  ('A block classrooms', 'a-block'),
  ('B block classrooms', 'b-block'),
  ('CSE lab, B block 2nd floor', 'b-block'),
  ('Chemistry lab, C block', 'c-block'),
  ('Mechanical workshop, C block', 'c-block'),
  ('Admin block and office', 'admin'),
  ('Main auditorium', 'admin'),
  ('Boys hostel', 'hostels'),
  ('Girls hostel', 'hostels'),
  ('Hostel mess', 'hostels'),
  ('Sports ground', 'sports'),
  ('Gym and indoor courts', 'sports'),
  ('College bus bay', 'gate'),
  ('Main gate and security desk', 'gate'),
  ('Two-wheeler parking', 'gate')
ON CONFLICT (name) DO NOTHING;

-- 3. Demo users: seven students and the security desk
INSERT INTO users (id, firebase_uid, email, display_name, role) VALUES
  ('d0000000-0000-0000-0000-000000000001', 'demo-arun',    'demo.arun@citchennai.net',    'Arun K',        'MEMBER'),
  ('d0000000-0000-0000-0000-000000000002', 'demo-priya',   'demo.priya@citchennai.net',   'Priya S',       'MEMBER'),
  ('d0000000-0000-0000-0000-000000000003', 'demo-karthik', 'demo.karthik@citchennai.net', 'Karthik R',     'MEMBER'),
  ('d0000000-0000-0000-0000-000000000004', 'demo-divya',   'demo.divya@citchennai.net',   'Divya M',       'MEMBER'),
  ('d0000000-0000-0000-0000-000000000005', 'demo-rahul',   'demo.rahul@citchennai.net',   'Rahul V',       'MEMBER'),
  ('d0000000-0000-0000-0000-000000000006', 'demo-sneha',   'demo.sneha@citchennai.net',   'Sneha P',       'MEMBER'),
  ('d0000000-0000-0000-0000-000000000007', 'demo-vignesh', 'demo.vignesh@citchennai.net', 'Vignesh T',     'MEMBER'),
  ('d0000000-0000-0000-0000-000000000008', 'demo-desk',    'demo.desk@citchennai.net',    'Security desk', 'STAFF');

INSERT INTO role_changes (user_id, old_role, new_role, changed_by, reason)
VALUES ('d0000000-0000-0000-0000-000000000008', 'MEMBER', 'STAFF', 'demo-data', 'Demo: main gate security desk');

-- 4. Items. Columns: id, type, reporter (user number), title, description, category, place,
--    when it was lost or found (hours ago), when it was posted (hours ago), custody, claim question.
--    Four lost reports have a matching found item, so the alert job finds them by itself.
INSERT INTO items (id, type, reporter_id, title, description, category, place_id, event_time,
                   custody, created_at, expires_at, claim_question)
SELECT v.id::uuid, v.type, ('d0000000-0000-0000-0000-00000000000' || v.reporter)::uuid,
       v.title, v.description, v.category, p.id,
       now() - make_interval(hours => v.lost_h), v.custody,
       now() - make_interval(hours => v.posted_h),
       now() - make_interval(hours => v.posted_h) + interval '30 days',
       v.question
FROM (VALUES
  -- Found items
  ('d1000000-0000-0000-0000-000000000001', 'FOUND', 8, 'Black boAt earphones',
   'Black boAt Airdopes in their charging case, left on a table in the library. Handed in at the security desk.',
   'ELECTRONICS', 'Main library', 20, 19, 'AT_DESK', 'What is stuck on the charging case?'),
  ('d1000000-0000-0000-0000-000000000002', 'FOUND', 1, 'Blue Milton water bottle',
   'Blue steel Milton bottle, 1 litre, found near the systems at the back of the CSE lab after the afternoon session.',
   'BOTTLE', 'CSE lab, B block 2nd floor', 6, 5, 'WITH_FINDER', 'Any sticker or name on the bottle?'),
  ('d1000000-0000-0000-0000-000000000003', 'FOUND', 8, 'College ID card, 2nd year ECE',
   'College ID card with lanyard, found at the bus bay in the morning. Kept at the security desk.',
   'ID_CARD', 'College bus bay', 30, 29, 'AT_DESK', 'What is the name and register number on the card?'),
  ('d1000000-0000-0000-0000-000000000004', 'FOUND', 3, 'Casio fx-991ES calculator',
   'Casio scientific calculator left on the bench after the chemistry practical.',
   'OTHER', 'Chemistry lab, C block', 50, 48, 'WITH_FINDER', 'What is written or scratched on the back?'),
  ('d1000000-0000-0000-0000-000000000005', 'FOUND', 5, 'Grey hoodie with college logo',
   'Grey hoodie with the college logo, found on the steps near the football ground after practice.',
   'CLOTHING', 'Sports ground', 40, 38, 'WITH_FINDER', 'What size is it, and is anything in the pockets?'),
  ('d1000000-0000-0000-0000-000000000006', 'FOUND', 8, 'Bike keys with a Spider-Man keychain',
   'Two keys (bike key and a small lock key) on a red Spider-Man keychain, found in the two-wheeler parking.',
   'KEYS', 'Two-wheeler parking', 9, 8, 'AT_DESK', 'Which bike are the keys for?'),
  ('d1000000-0000-0000-0000-000000000007', 'FOUND', 8, 'Brown leather wallet',
   'Brown leather wallet found under a table in the canteen at lunch. Has cards and some cash.',
   'WALLET', 'Main canteen', 26, 25, 'AT_DESK', 'Which cards are inside? Don''t give the numbers.'),
  ('d1000000-0000-0000-0000-000000000008', 'FOUND', 6, 'Data Structures textbook (Karumanchi)',
   'Data Structures and Algorithms Made Easy, with a few pages highlighted. Left on the reading hall table.',
   'BOOKS', 'Library reading hall, 1st floor', 70, 68, 'WITH_FINDER', 'Whose name is written inside the cover?'),
  ('d1000000-0000-0000-0000-000000000009', 'FOUND', 8, 'Silver chain with a small pendant',
   'Thin silver chain with a small pendant, found in the girls hostel common room.',
   'JEWELLERY', 'Girls hostel', 55, 54, 'AT_DESK', 'Describe the pendant.'),
  ('d1000000-0000-0000-0000-000000000010', 'FOUND', 7, 'Black umbrella',
   'Black foldable umbrella left on a seat in the auditorium after the seminar.',
   'OTHER', 'Main auditorium', 80, 78, 'WITH_FINDER', 'What colour is the handle?'),
  ('d1000000-0000-0000-0000-000000000011', 'FOUND', 2, 'Type-C phone charger',
   'White Type-C charger with the cable, still plugged in at the xerox shop.',
   'ELECTRONICS', 'Xerox and stationery shop', 14, 13, 'WITH_FINDER', 'Which brand is the adapter?'),
  ('d1000000-0000-0000-0000-000000000012', 'FOUND', 4, 'Spectacles in a blue case',
   'Spectacles with a black frame in a blue hard case, found in A block room 203.',
   'OTHER', 'A block classrooms', 35, 34, 'WITH_FINDER', 'What is written on the case?'),

  -- Lost reports (13 to 16 match found items 2, 6, 1 and 3)
  ('d1000000-0000-0000-0000-000000000013', 'LOST', 2, 'Lost my blue water bottle',
   'Blue Milton steel bottle, I think I left it in the CSE lab during the afternoon lab session. Has a small sticker on it.',
   'BOTTLE', 'CSE lab, B block 2nd floor', 7, 4, NULL, NULL),
  ('d1000000-0000-0000-0000-000000000014', 'LOST', 4, 'Bike keys lost in parking',
   'Lost my bike keys with a Spider-Man keychain somewhere in the two-wheeler parking, morning time.',
   'KEYS', 'Two-wheeler parking', 10, 7, NULL, NULL),
  ('d1000000-0000-0000-0000-000000000015', 'LOST', 6, 'Black boAt Airdopes',
   'Black boAt earbuds with the case, probably left in the library while studying.',
   'ELECTRONICS', 'Main library', 22, 18, NULL, NULL),
  ('d1000000-0000-0000-0000-000000000016', 'LOST', 7, 'ID card lost near the bus',
   'Lost my college ID card with the lanyard, maybe while getting down from the bus. 2nd year ECE.',
   'ID_CARD', 'College bus bay', 31, 28, NULL, NULL),

  -- Lost reports nobody has found yet
  ('d1000000-0000-0000-0000-000000000017', 'LOST', 3, 'Fastrack watch, black strap',
   'Black Fastrack watch, took it off while playing in the indoor courts and forgot it.',
   'OTHER', 'Gym and indoor courts', 45, 44, NULL, NULL),
  ('d1000000-0000-0000-0000-000000000018', 'LOST', 5, 'Physics lab record notebook',
   'Physics lab record with a brown cover, name written on the first page. Needed for the record submission!',
   'BOOKS', 'A block classrooms', 60, 58, NULL, NULL),
  ('d1000000-0000-0000-0000-000000000019', 'LOST', 1, 'White AirPods case',
   'Only the white AirPods charging case, lost somewhere around the canteen.',
   'ELECTRONICS', 'Main canteen', 16, 15, NULL, NULL),
  ('d1000000-0000-0000-0000-000000000020', 'LOST', 5, 'Hostel room key with a green tag',
   'Single room key on a green plastic tag with the room number. Lost between the mess and the hostel.',
   'KEYS', 'Hostel mess', 12, 11, NULL, NULL),
  ('d1000000-0000-0000-0000-000000000021', 'LOST', 2, 'Black Wildcraft backpack',
   'Black Wildcraft backpack with a laptop sleeve, left near the mess entrance at dinner.',
   'BAG', 'Hostel mess', 48, 46, NULL, NULL),
  ('d1000000-0000-0000-0000-000000000022', 'LOST', 6, 'Blue pencil box with a geometry set',
   'Blue plastic pencil box with a compass, scale and pens. Lost in B block.',
   'OTHER', 'B block classrooms', 26, 24, NULL, NULL)
) AS v(id, type, reporter, title, description, category, place, lost_h, posted_h, custody, question)
JOIN places p ON p.name = v.place;

-- 5. Claims, one of each state
-- Approved: the ID card went back to its owner through the security desk
INSERT INTO claims (item_id, claimant_id, question, answer, status, created_at, decided_at, decided_by, decision_note) VALUES
  ('d1000000-0000-0000-0000-000000000003', 'd0000000-0000-0000-0000-000000000007',
   'What is the name and register number on the card?', 'Vignesh T, 2nd year ECE, register number ends in 047',
   'APPROVED', now() - interval '27 hours', now() - interval '25 hours', 'd0000000-0000-0000-0000-000000000008',
   'Checked against the card. Collected at the desk.');
UPDATE items SET status = 'CLAIMED' WHERE id = 'd1000000-0000-0000-0000-000000000003';

-- Pending: someone says the wallet is theirs; the desk hasn't decided yet
INSERT INTO claims (item_id, claimant_id, question, answer, created_at) VALUES
  ('d1000000-0000-0000-0000-000000000007', 'd0000000-0000-0000-0000-000000000005',
   'Which cards are inside? Don''t give the numbers.', 'An SBI debit card, my college bus pass and a library card',
   now() - interval '3 hours');

-- Rejected: the answer didn't match the hoodie
INSERT INTO claims (item_id, claimant_id, question, answer, status, created_at, decided_at, decided_by, decision_note) VALUES
  ('d1000000-0000-0000-0000-000000000005', 'd0000000-0000-0000-0000-000000000003',
   'What size is it, and is anything in the pockets?', 'Medium, nothing in the pockets',
   'REJECTED', now() - interval '30 hours', now() - interval '29 hours', 'd0000000-0000-0000-0000-000000000005',
   'It''s a large, and there was a bus ticket in the pocket.');

COMMIT;

-- What was loaded
SELECT type, status, count(*) FROM items
WHERE reporter_id IN (SELECT id FROM users WHERE firebase_uid LIKE 'demo-%')
GROUP BY type, status ORDER BY type, status;
