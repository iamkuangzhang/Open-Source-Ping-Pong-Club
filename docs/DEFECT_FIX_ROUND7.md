# Defect Fix Report — Round 7

## 1. Scope

This round addresses three independently reproducible defects found on `main` at commit `2615081`. Each fix is confined to its own module, adds a regression test, and leaves the documented business rules unchanged.

| Issue | Module | Symptom | Resolution |
|---|---|---|---|
| #82 | Community | Leaving a non-existent or non-meetup post returned HTTP 200 | Validate the post before deleting participation |
| #83 | Competition | Table occupancy ignored whitespace variants of table numbers | Share one normalization path between scheduling and the table board |
| #84 | Membership | Malformed cached QR payload returned HTTP 500 on public verification | Treat malformed payloads as expired tokens |
| #86 | Auth | Corrupted cached refresh token returned HTTP 500 | Treat malformed cache entries as expired tokens |
| #87 | Frontend | Duplicate `visibility` declaration broke type checking | Keep the single precise union type |

## 2. Fix details

### 2.1 Leave endpoint validates the target post (#82)

`CommunityController.leavePlayPost` previously deleted rows from `meetup_participants` for any id, including marketplace posts and random UUIDs, and always returned success. The endpoint now loads the target row with `post_type='MEETUP' and status<>'DELETED'` under an exclusive lock inside a transaction and returns `404 PLAY_POST_NOT_FOUND` when the row is absent. The write is skipped on the failure path.

The join endpoint already validates its target; this change brings the leave endpoint to the same contract.

### 2.2 Shared table-number normalization (#83)

`MatchController.schedule` compared raw lowercased table numbers while `TableBoardService` grouped matches after removing all whitespace. As a result `1号台` and `1 号台` could both be booked at the same time while appearing as a single physical table on the referee board.

`TableBoardService.normalize` is now the single shared definition of table identity. The scheduling conflict query applies the equivalent rule in SQL with `regexp_replace(lower(table_number), '[[:space:]]+', '', 'g')`, so both paths collapse whitespace and case identically. A second booking is rejected with `409 MATCH_TABLE_TAKEN`.

### 2.3 Public QR verification tolerates corrupt cache values (#84)

`MemberQrService.verify` parsed the cached value with `UUID.fromString` before checking its shape. A corrupted entry therefore escaped as an unchecked exception and surfaced as `500 INTERNAL_ERROR` from an unauthenticated endpoint. Parsing is now guarded, and malformed or timestamp-less entries return `404 QR_TOKEN_EXPIRED` through a shared helper, matching the behaviour for expired tokens.

Member-status checks keep their original order, so a token belonging to a removed member still returns `QR_TOKEN_INVALID`.

### 2.4 Refresh endpoint tolerates corrupt cache values (#86)

`AuthService.refresh` had the same unchecked-parse pattern on the refresh-token cache value. A malformed entry surfaced as `500 INTERNAL_ERROR` from `POST /api/v1/auth/refresh`. Parsing is now guarded and a malformed entry returns `401 AUTH_TOKEN_EXPIRED`, matching a missing or already-rotated token. The cache entry is still deleted before validation, preserving single-use semantics.

### 2.5 Frontend `Post` type has one `visibility` declaration (#87)

`frontend/src/stores/app.ts` declared `visibility` twice on the `Post` type, once as `string` and once as `'PUBLIC' | 'MEMBERS_ONLY'`. This produced `TS2300` and `TS2717` errors and blocked `npx tsc --noEmit`. The broader duplicate was removed, leaving the precise union type that matches the API contract.

## 3. Automated tests

- `CommunityControllerTest`: leaving a valid meetup still releases the participant row; leaving a non-meetup post returns `404` without a delete.
- `MatchControllerTest`: the scheduling conflict check passes a whitespace-stripped, lowercased table number and rejects a conflicting booking.
- `TableBoardServiceTest`: normalization collapses spaces, tabs and newlines and ignores case.
- `MemberQrServiceTest`: malformed and timestamp-less cache values return `QR_TOKEN_EXPIRED`.
- `AuthServiceTest`: malformed and version-mismatched cached refresh values return `AUTH_TOKEN_EXPIRED` without a user lookup.
- `MarketImageControllerTest`: magic-byte sniffing accepts JPEG, PNG and WebP signatures and rejects short, mismatched and plain-text payloads.
- `ApiExceptionHandlerTest`: missing-route and oversized-upload mappings were added alongside the existing parameter and body mappings.

The frontend type fix is verified by `npx tsc --noEmit`, which now exits with status 0.

## 4. Verification summary

- Targeted backend unit suite: 144 tests, all passing, `BUILD SUCCESS`.
- Frontend type check: `npx tsc --noEmit` exits 0.
- Each defect fix is committed separately with a Conventional Commit message referencing its issue.
- Changes are proposed through a pull request against `main`; no direct push or self-merge was performed.
