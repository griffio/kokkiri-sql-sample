-- name: SaveReview :exactlyone
-- Creates the reader's review of a book, or replaces it. One statement, so a
-- double-submitted form cannot race a find-then-insert into the UNIQUE
-- (book_id, user_id) constraint; the touch_review trigger stamps updated_at on
-- the update path.
-- params: bookId, userId, rating, body?
-- key-param: bookId = reviews.book_id
-- key-param: userId = reviews.user_id
INSERT INTO reviews (book_id, user_id, rating, body)
VALUES ($1::bigint, $2::bigint, $3::numeric, $4::text)
ON CONFLICT (book_id, user_id) DO UPDATE
SET rating = EXCLUDED.rating, body = EXCLUDED.body
RETURNING review_id, book_id, user_id, rating, body, created_at, updated_at;

-- name: InsertReview :exactlyone
-- params: bookId, userId, rating, body?
-- key-param: bookId = reviews.book_id
-- key-param: userId = reviews.user_id
INSERT INTO reviews (book_id, user_id, rating, body)
VALUES ($1::bigint, $2::bigint, $3::numeric, $4::text)
RETURNING review_id, book_id, user_id, rating, body, created_at, updated_at;

-- name: UpdateReview :exactlyone
-- params: rating, body?, reviewId
-- key-param: reviewId = reviews.review_id
UPDATE reviews
SET rating = $1::numeric, body = $2::text
WHERE review_id = $3::bigint
RETURNING review_id, book_id, user_id, rating, body, created_at, updated_at;

-- name: DeleteReview :exec
-- params: reviewId
-- key-param: reviewId = reviews.review_id
DELETE FROM reviews
WHERE review_id = $1::bigint;

-- name: FindReview :one
-- params: bookId, userId
-- key-param: bookId = reviews.book_id
-- key-param: userId = reviews.user_id
SELECT review_id, book_id, user_id, rating, body, created_at, updated_at
FROM reviews
WHERE book_id = $1::bigint AND user_id = $2::bigint;

-- name: ReviewsForBook :many
-- params: bookId
-- key-param: bookId = reviews.book_id
SELECT r.review_id, r.book_id, r.user_id, u.username, r.rating, r.body, r.created_at, r.updated_at
FROM reviews r
JOIN users u ON u.user_id = r.user_id
WHERE r.book_id = $1::bigint
ORDER BY r.created_at DESC, r.review_id DESC;
