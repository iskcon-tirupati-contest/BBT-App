# P4 test failure — for Claude (do not deploy)

**Cursor ran:** `cd backend && npm test` on 2026-12-05.
**Result:** failed **during migrate**, before any node:test cases ran. No commit, no deploy, no Android build.

## Error
```
> node dist/migrate.js
column "created_at" does not exist
```

`test/run-local.sh` exits at migrate; the API never starts, so there is no API log tail.

## Cause
`backend/migrations/007_barcodes_razorpay.sql` lines 11–15 seed `book_barcodes` with:

```sql
SELECT upper(regexp_replace(isbn, '[^0-9A-Za-z]', '', 'g')) AS code, id, created_at
FROM books WHERE isbn IS NOT NULL
...
ORDER BY code, created_at
```

`books` has no `created_at` column (see `001_initial` / current schema). Postgres rejects the subquery.

## Suggested fix
Drop `created_at` from the seed subquery, e.g. `ORDER BY code, id`, or use a column that exists on `books`.

After fixing the migration, Cursor will re-run from step 1 of `CURSOR_P4.md`.
