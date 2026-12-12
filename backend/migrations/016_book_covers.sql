-- Phase 24: a cover photo per title (JPEG on disk under COVER_DIR, like attendance photos). NULL = generated cover.
ALTER TABLE books ADD COLUMN IF NOT EXISTS cover_id uuid;
