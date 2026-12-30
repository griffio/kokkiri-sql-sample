-- name: BookSummaries :many
-- One page of the catalogue. Every filter is optional: NULL means "any", and is
-- bound as NULL rather than as a sentinel. `search` matches the title and
-- description, or an author's name. `sort` is title, rating or reviews; ties
-- fall back to the title, and then the id, so page boundaries are stable.
-- A NULL `limit` is no limit.
-- params: genreId?, authorId?, search?, sort, limit?, offset
-- key-param: genreId = book_genres.genre_id
-- key-param: authorId = book_authors.author_id
SELECT b.book_id, b.title, b.published_year,
       AVG(r.rating::FLOAT8) AS avg_rating,
       COUNT(r.review_id) AS review_count,
       ARRAY(SELECT a.name FROM authors a JOIN book_authors ba ON ba.author_id = a.author_id WHERE ba.book_id = b.book_id ORDER BY a.name) AS author_names,
       ARRAY(SELECT g.name FROM genres g JOIN book_genres bg ON bg.genre_id = g.genre_id WHERE bg.book_id = b.book_id ORDER BY g.name) AS genre_names
FROM books b
LEFT JOIN reviews r ON r.book_id = b.book_id
WHERE ($1::bigint IS NULL OR EXISTS (SELECT 1 FROM book_genres bgf WHERE bgf.book_id = b.book_id AND bgf.genre_id = $1::bigint))
  AND ($2::bigint IS NULL OR EXISTS (SELECT 1 FROM book_authors baf WHERE baf.book_id = b.book_id AND baf.author_id = $2::bigint))
  AND ($3::text IS NULL
       OR b.search @@ WEBSEARCH_TO_TSQUERY('english', $3::text)
       OR EXISTS (SELECT 1 FROM book_authors bas JOIN authors sa ON sa.author_id = bas.author_id
                  WHERE bas.book_id = b.book_id AND TO_TSVECTOR('simple', sa.name) @@ WEBSEARCH_TO_TSQUERY('simple', $3::text)))
GROUP BY b.book_id, b.title, b.published_year
ORDER BY CASE WHEN $4::text = 'rating' THEN AVG(r.rating::FLOAT8) END DESC NULLS LAST,
         CASE WHEN $4::text = 'reviews' THEN COUNT(r.review_id) END DESC,
         b.title ASC, b.book_id ASC
LIMIT $5::bigint OFFSET $6::bigint;

-- name: BookById :one
-- params: bookId
-- key-param: bookId = books.book_id
SELECT book_id, title, description, published_year, created_at
FROM books
WHERE book_id = $1::bigint;

-- name: BooksByIds :many
-- A collection binds as one array parameter, not as an expanded `IN (?,?,?)`.
-- Postgres rewrites `IN (list)` to `= ANY(array)` in the parser anyway, so this
-- is the normal form: one statement text whatever the list length, one cached
-- plan, no 65535-parameter ceiling, and an empty list is valid rather than the
-- syntax error `IN ()` would be.
-- params: bookIds
SELECT book_id, title, description, published_year, created_at
FROM books
WHERE book_id = ANY($1::bigint[])
ORDER BY title ASC;

-- name: BookRatingSummary :exactlyone
-- params: bookId
-- key-param: bookId = books.book_id
SELECT AVG(r.rating::FLOAT8) AS avg_rating, COUNT(r.review_id) AS review_count
FROM reviews r
WHERE r.book_id = $1::bigint;

-- name: AuthorsForBook :many
-- params: bookId
-- key-param: bookId = books.book_id
SELECT a.author_id, a.name
FROM authors a
JOIN book_authors ba ON ba.author_id = a.author_id
WHERE ba.book_id = $1::bigint
ORDER BY a.name ASC;

-- name: GenresForBook :many
-- params: bookId
-- key-param: bookId = books.book_id
SELECT g.genre_id, g.name
FROM genres g
JOIN book_genres bg ON bg.genre_id = g.genre_id
WHERE bg.book_id = $1::bigint
ORDER BY g.name ASC;

-- name: AllAuthors :many
SELECT author_id, name
FROM authors
ORDER BY name ASC;

-- name: AllGenres :many
SELECT genre_id, name
FROM genres
ORDER BY name ASC;

-- name: CountBooks :exactlyone
SELECT COUNT(*)
FROM books;

-- name: InsertBook :exactlyone
-- params: title, description?, publishedYear?
INSERT INTO books (title, description, published_year)
VALUES ($1::text, $2::text, $3::integer)
RETURNING book_id, title, description, published_year, created_at;

-- name: InsertAuthor :exactlyone
-- params: name
INSERT INTO authors (name)
VALUES ($1::text)
RETURNING author_id, name;

-- name: InsertGenre :exactlyone
-- params: name
INSERT INTO genres (name)
VALUES ($1::text)
RETURNING genre_id, name;

-- name: LinkAuthor :exec
-- batch
-- params: bookId, authorId
-- key-param: bookId = book_authors.book_id
-- key-param: authorId = book_authors.author_id
INSERT INTO book_authors (book_id, author_id)
VALUES ($1::bigint, $2::bigint);

-- name: LinkGenre :exec
-- batch
-- params: bookId, genreId
-- key-param: bookId = book_genres.book_id
-- key-param: genreId = book_genres.genre_id
INSERT INTO book_genres (book_id, genre_id)
VALUES ($1::bigint, $2::bigint);
