-- name: RecommendForUser :many
-- Books the reader has not reviewed, scored by what they share with the books
-- the reader rated 4 or more: one point per genre, two per author. Within a
-- score the better-rated book comes first, and a book nobody has rated comes
-- after every rated one rather than before (DESC alone sorts NULL first).
-- params: userId, limit
-- key-param: userId = reviews.user_id
WITH liked AS (
    SELECT book_id FROM reviews WHERE user_id = $1::bigint AND rating >= 4.0
), liked_genres AS (
    SELECT DISTINCT genre_id FROM book_genres WHERE book_id IN (SELECT book_id FROM liked)
), liked_authors AS (
    SELECT DISTINCT author_id FROM book_authors WHERE book_id IN (SELECT book_id FROM liked)
), candidates AS (
    SELECT b.book_id,
           (SELECT COUNT(*) FROM book_genres bg WHERE bg.book_id = b.book_id AND bg.genre_id IN (SELECT genre_id FROM liked_genres)) AS shared_genres,
           (SELECT COUNT(*) FROM book_authors ba WHERE ba.book_id = b.book_id AND ba.author_id IN (SELECT author_id FROM liked_authors)) AS shared_authors
    FROM books b
    WHERE NOT EXISTS (SELECT 1 FROM reviews r WHERE r.book_id = b.book_id AND r.user_id = $1::bigint)
)
SELECT c.book_id, b.title,
       c.shared_genres, c.shared_authors,
       (c.shared_genres + c.shared_authors * 2) AS score,
       AVG(r.rating::FLOAT8) AS avg_rating,
       ARRAY(SELECT a.name FROM authors a JOIN book_authors ba2 ON ba2.author_id = a.author_id WHERE ba2.book_id = c.book_id ORDER BY a.name) AS author_names,
       ARRAY(SELECT g.name FROM genres g JOIN book_genres bg2 ON bg2.genre_id = g.genre_id WHERE bg2.book_id = c.book_id ORDER BY g.name) AS genre_names
FROM candidates c
JOIN books b ON b.book_id = c.book_id
LEFT JOIN reviews r ON r.book_id = c.book_id
WHERE (c.shared_genres + c.shared_authors * 2) > 0
GROUP BY c.book_id, b.title, c.shared_genres, c.shared_authors
ORDER BY (c.shared_genres + c.shared_authors * 2) DESC, AVG(r.rating::FLOAT8) DESC NULLS LAST, b.title ASC
LIMIT $2::bigint;

-- name: TopRatedBooks :many
-- The best-rated books the reader has not reviewed yet, for readers with no
-- likes to recommend from. Ties go to the more-reviewed book, then the title,
-- so the cut made by LIMIT is the same on every run.
-- params: userId, limit
-- key-param: userId = reviews.user_id
SELECT b.book_id, b.title,
       AVG(r.rating::FLOAT8) AS avg_rating,
       COUNT(r.review_id) AS review_count,
       ARRAY(SELECT a.name FROM authors a JOIN book_authors ba ON ba.author_id = a.author_id WHERE ba.book_id = b.book_id ORDER BY a.name) AS author_names,
       ARRAY(SELECT g.name FROM genres g JOIN book_genres bg ON bg.genre_id = g.genre_id WHERE bg.book_id = b.book_id ORDER BY g.name) AS genre_names
FROM books b
JOIN reviews r ON r.book_id = b.book_id
WHERE NOT EXISTS (SELECT 1 FROM reviews r2 WHERE r2.book_id = b.book_id AND r2.user_id = $1::bigint)
GROUP BY b.book_id, b.title
ORDER BY AVG(r.rating::FLOAT8) DESC, COUNT(r.review_id) DESC, b.title ASC
LIMIT $2::bigint;
