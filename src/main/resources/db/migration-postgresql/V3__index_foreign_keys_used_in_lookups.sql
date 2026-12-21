-- Phase 10 index review. MySQL/MariaDB create an index for every foreign key by themselves; PostgreSQL does not.
-- These two foreign keys are searched by on their own, so PostgreSQL needs them indexed explicitly:
--   complaints.parent_id        merged complaints follow their main complaint (ComplaintRepository.findMergedInto)
--   complaint_followers.user_id "complaints I follow" (the primary key starts with complaint_id, so it can't help)
CREATE INDEX ix_complaints_parent ON complaints (parent_id);
CREATE INDEX ix_followers_user ON complaint_followers (user_id, created_at);
