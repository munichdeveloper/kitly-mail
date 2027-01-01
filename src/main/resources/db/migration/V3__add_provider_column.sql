-- Which provider sent the email (or failed last). Needed since a fallback provider can take over.
ALTER TABLE emails ADD COLUMN provider VARCHAR(50);
