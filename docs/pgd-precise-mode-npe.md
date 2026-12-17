# pgd: `precise` nullability threw NullPointerException on non-base-column results

**Status: fixed** in `../pg-describe`, `Nullability.kt`. Kept as the record of
what the bug was, how it hid, and what it cost. Found while porting the
SqlDelight book-review app (see [../PORTING.md](../PORTING.md)).

## The symptom

Under `nullability = "precise"`, any **result column that is not a plain base
column reference** — an aggregate, an `EXISTS`, a scalar subquery — crashed the
run with a bare `pgd: NullPointerException`, unless a `-- notnull:` or
`-- nullable:` override happened to name that column.

```sql
CREATE TABLE t (id bigint PRIMARY KEY);
```

```sql
-- name: Q :exactlyone
SELECT count(*) FROM t;
```

```console
$ JAVA_HOME=<jdk25> pgd check --dir db     # nullability = "precise"
Nullability: proving with libpg_query
Applied 1 migration(s) to pgd_check_41af34b244425ef5
pgd: NullPointerException
```

## The cause

```
java.lang.NullPointerException
    at kotlin.collections.CollectionsKt___CollectionsKt.contains(_Collections.kt:77)
    at io.pgdescribe.core.Nullability.resolve(Nullability.kt:55)
    at io.pgdescribe.core.QueryAnalyzer.analyzePrepared(QueryAnalyzer.kt:179)
```

`Nullability.resolve` asked the parse-tree facts about a column's base relation:

```kotlin
facts != null && column.baseTable?.lowercase() in facts.nullableRelations -> true
```

pgjdbc reports no base table for a column that is not a direct reference to a
stored column, so `baseTable` is null there. `JoinFacts.nullableRelations` is
built with `sortedSetOf<String>()` — a `TreeSet` — and **`TreeSet.contains(null)`
is specified to throw NullPointerException**, because it has to compare the
argument to decide where to look.

## Why it hid

Two independent reasons, both worth noting:

1. **The unit tests construct `JoinFacts` with `setOf(...)`.** That is a
   `LinkedHashSet`, whose `contains(null)` is a well-defined `false`. Only the
   real `ParseTree` path builds a `TreeSet`, so no test could reach the throw.
2. **On JDK 17 the code is unreachable.** `precise` needs libpg_query through
   the FFM API, so on a JVM below 22 `auto` degrades to `conservative` and
   `precise` reports PGD5002 instead of running. A green build on 17 says
   nothing about this path.

## The fix

A null base relation is not a lookup that should be attempted. A column with no
base relation passes through from no column at all, so the parse tree has
nothing to say about it and pgjdbc answers instead — reporting it nullable,
exactly as the conservative path does:

```kotlin
val baseTable = column.baseTable?.lowercase()
...
facts != null && baseTable != null && baseTable in facts.nullableRelations -> true
```

Regression tests added:

- `pgd-core` `NullabilityTest`: *a column with no base relation does not crash
  the parse tree lookup* — deliberately built with `sortedSetOf`, since `setOf`
  is what let this hide. Reverting the fix makes it throw at that line.
- `pgd-core` `NullabilityTest`: *an override still answers for a column with no
  base relation* — pins the masking behaviour.
- `pgd-native` `PreciseNullabilityTest`: *columns with no base relation are
  described, not crashed on* — `count(*)`, `EXISTS`, `avg(...)` and a scalar
  subquery, end to end against a real server with libpg_query loaded.
- `pgd-native` `PreciseNullabilityTest`: *an aggregate beside a provable column
  does not disturb it* — the aggregate is unprovable, but must not cost the
  column next to it the proof the parse tree can still make.

193 tests across the four pgd modules pass with the fix.

## What it was worth

The book-review app now runs `nullability = "precise"`, and **6 of its 15
hand-asserted `-- notnull:` column names became unnecessary** — `book_id` and
`title` in `BookSummaries`, `RecommendForUser` and `TopRatedBooks` are now
proved non-null rather than asserted, including through a CTE. The 9 that remain
are aggregates and `EXISTS` results, which genuinely cannot be proven this way.

## One thing left on the table — since built

`count(*)` is never NULL, and neither is `EXISTS`. Every remaining override in
this application is one of those two. Deciding nullability from the function
rather than from its base relation would remove them all — but that is a
feature, not this bug.

That feature now exists: `precise` mode proves never-NULL expressions
(`ExpressionNullability` in pgd-core), and the last nine overrides are gone.
See PORTING.md, "After the port".
