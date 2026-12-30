-- name: InsertUser :exactlyone
-- The hash is computed in the database and never selected back into Kotlin.
-- Cost 12 here must match the cost AuthenticateUser hashes against when no
-- user matches, or the two paths take measurably different times.
-- params: username, email, password
INSERT INTO users (username, email, password_hash)
VALUES ($1::text, $2::text, CRYPT($3::text, GEN_SALT('bf', 12)))
RETURNING user_id, username, email, created_at;

-- name: AuthenticateUser :exactlyone
-- Always one row and always one CRYPT. When no user matches, the password is
-- hashed against a fresh salt of the same cost, so an unknown username takes
-- as long to reject as a wrong password and the timing does not reveal which
-- usernames exist. The user columns are NULL unless `authenticated`.
-- params: username, password
SELECT u.user_id, u.username, u.email, u.created_at,
       COALESCE(u.password_hash = CRYPT($2::text, COALESCE(u.password_hash, GEN_SALT('bf', 12))), FALSE) AS authenticated
FROM (VALUES (LOWER($1::text))) AS attempt (username)
LEFT JOIN users u ON LOWER(u.username) = attempt.username;

-- name: UserById :one
-- params: userId
-- key-param: userId = users.user_id
SELECT user_id, username, email, created_at
FROM users
WHERE user_id = $1::bigint;

-- name: UsernameExists :exactlyone
-- params: username
SELECT EXISTS (SELECT 1 FROM users WHERE LOWER(username) = LOWER($1::text));

-- name: EmailExists :exactlyone
-- params: email
SELECT EXISTS (SELECT 1 FROM users WHERE LOWER(email) = LOWER($1::text));
