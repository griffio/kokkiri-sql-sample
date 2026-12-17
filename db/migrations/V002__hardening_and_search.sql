-- Usernames are unique whatever their case, as emails already were, so "Alice"
-- cannot register beside "alice". The case-sensitive constraint this replaces
-- is implied by the new index.
ALTER TABLE users DROP CONSTRAINT users_username_key;

CREATE UNIQUE INDEX users_username_lower ON users (LOWER(username));

-- The index behind UNIQUE (book_id, user_id) already leads with book_id.
DROP INDEX reviews_book;

-- A year fits an integer and there is no year 0. NULL is "unknown", now that
-- the insert can bind one directly instead of a 0 sentinel.
ALTER TABLE books
    ALTER COLUMN published_year TYPE INTEGER,
    ADD CONSTRAINT books_published_year_check
        CHECK (published_year BETWEEN -3000 AND 9999 AND published_year <> 0);

-- Full-text search over title and description, kept current by Postgres.
ALTER TABLE books
    ADD COLUMN search TSVECTOR
        GENERATED ALWAYS AS (TO_TSVECTOR('english', title || ' ' || COALESCE(description, ''))) STORED;

CREATE INDEX books_search ON books USING GIN (search);
