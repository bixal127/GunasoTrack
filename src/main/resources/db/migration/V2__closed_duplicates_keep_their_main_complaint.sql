-- Phase 4. A merged complaint is closed when its main complaint closes (design D8), and it keeps the link so its
-- page can still say which complaint it was merged into. V1 allowed a parent only while the status was MERGED,
-- which made that close fail. Now: a MERGED complaint must have a parent; others may keep one.
ALTER TABLE complaints DROP CONSTRAINT ck_complaints_merged;
ALTER TABLE complaints ADD CONSTRAINT ck_complaints_merged CHECK (status <> 'MERGED' OR parent_id IS NOT NULL);
